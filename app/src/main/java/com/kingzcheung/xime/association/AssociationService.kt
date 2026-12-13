package com.kingzcheung.xime.association

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object AssociationService {
    private const val TAG = "AssociationService"
    private const val CONTRACTIONS_FILE = "english_contractions.txt"
    private const val ENGLISH_LETTERS = "abcdefghijklmnopqrstuvwxyz"
    
    @Volatile private var trieEngine: TrieAssociationEngine? = null
    /** 英文补全用的缩写表（im → I'm）；读不到就不给缩写，补全照常。 */
    @Volatile private var contractions: com.kingzcheung.xime.glide.EnglishContractions? = null
    @Volatile private var isInitialized = false
    private val initializationMutex = Mutex()
    
    suspend fun initialize(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (isInitialized) {
            return@withContext true
        }
        
        initializationMutex.withLock {
            if (isInitialized) return@withLock true

            try {
                val engine = TrieAssociationEngine.getInstance()
                val trieInit = engine.initialize(context)
                if (trieInit) trieEngine = engine
                if (trieInit) contractions = runCatching {
                    context.assets.open(CONTRACTIONS_FILE).bufferedReader()
                        .useLines { com.kingzcheung.xime.glide.EnglishContractions(it.toList().asSequence()) }
                }.getOrNull()
                isInitialized = trieInit
                Log.i(TAG, "Association service initialized: trie=$trieInit")
                trieInit
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize association service", e)
                false
            }
        }
    }
    
    suspend fun getAssociations(
        context: Context,
        inputText: String,
        isAsciiMode: Boolean,
        topK: Int = 5
    ): List<String> = withContext(Dispatchers.Default) {
        if (inputText.isEmpty()) {
            return@withContext emptyList()
        }
        
        try {
            if (isAsciiMode) {
                getEnglishAssociations(context, inputText, topK)
            } else {
                getChineseAssociations(context, inputText, topK).map { it.text }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get associations", e)
            emptyList()
        }
    }
    
    internal suspend fun getEnglishKeyboardWords(
        context: Context, prefix: String, topK: Int, completeWords: Boolean = true, englishOptions: Boolean = true,
        previousWord: (suspend () -> String?)? = null,
    ): List<String> = withContext(Dispatchers.Default) {
        if (prefix.isEmpty()) emptyList() else getEnglishAssociations(context, prefix, topK, completeWords, englishOptions, previousWord)
    }

    /** 「拼错时给正确的词」开没开（12-14 起默认开，见 KeyboardInputPreferences.ENGLISH_TYPO_CORRECTION_DEFAULT）。 */
    internal fun typoCorrectionOn(context: Context): Boolean = englishOption(context,
        com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences.ENGLISH_TYPO_CORRECTION_KEY,
        com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences.ENGLISH_TYPO_CORRECTION_DEFAULT)

    /** 这块键盘上量到的键距；还没量到（没显示过键盘、测试里）用 QWERTY。 */
    internal fun keyDistance(): TypoCorrection.KeyDistance = TypoCorrection.KeyDistance { a, b ->
        com.kingzcheung.xime.keyboard.LiveLetterKeys.distance(a, b) ?: TypoCorrection.QWERTY.distance(a, b)
    }

    private val bigramsRequested = java.util.concurrent.atomic.AtomicBoolean(false)

    /** 英文双词表（滑行也用这一份）还没读时在后台读一次；这一次纠正先按词频排，读完后的下一个字母起按上文排。 */
    private fun englishContext(context: Context): TypoCorrection.Context? {
        val loaded = com.kingzcheung.xime.glide.GlideLexicon.loadedBigrams()
        if (loaded != null) return TypoCorrection.Context { previous, word -> loaded.cost(previous, word) }
        if (bigramsRequested.compareAndSet(false, true)) Thread({
            runCatching { com.kingzcheung.xime.glide.GlideLexicon.bigrams(context) }
                .onFailure { Log.w(TAG, "English bigrams could not load", it) }
        }, "cyime-en-bigrams").apply { isDaemon = true }.start()
        return null
    }

    private suspend fun getEnglishAssociations(
        context: Context,
        prefix: String,
        topK: Int,
        completeWords: Boolean = true,
        englishOptions: Boolean = true,
        previousWord: (suspend () -> String?)? = null,
    ): List<String> {
        // Load the English dictionary on its first request, shared by concurrent keystrokes.
        if (topK <= 0) return emptyList()
        val capitalI = englishOptions && prefix == "i" && englishOption(context,
            com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences.ENGLISH_CAPITAL_I_KEY)
        val correcting = englishOptions && typoCorrectionOn(context)
        // 打第一个字母时就在后台读双词表，等要纠正时多半已经读完，能按上文排。
        if (correcting) englishContext(context)
        val spell = correcting && prefix.length >= TypoCorrection.MIN_LENGTH && prefix.all { it in 'a'..'z' || it in 'A'..'Z' }
        if (!completeWords && !spell) return if (capitalI) listOf("I") else emptyList()
        // 打了撇号（what'、don'）：词表里没有撇号，补全从缩写表里找对得上的（what's、don't）。
        if (ApostropheCompletion.APOSTROPHE in prefix) {
            if (!initialize(context)) return emptyList()
            val table = contractions ?: return emptyList()
            return EnglishContractionCompletion.withApostrophe(prefix, table.forms(), topK)
        }
        val scored = if (initialize(context)) trieEngine?.predict(prefix, topK).orEmpty().map { it.text }
            else emptyList()
        val imported = withContext(Dispatchers.IO) {
            try {
                com.kingzcheung.xime.settings.CellDictionaryManager.store(context).englishCompletions(prefix, topK)
            } catch (e: java.io.IOException) {
                Log.w(TAG, "Cannot read imported English words", e)
                emptyList()
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Invalid imported dictionary state", e)
                emptyList()
            }
        }
        // 「拼错时给正确的词」（12-14 起默认开）：打的本身不是词时，给只差一处的常用词和拆开的连写词：
        // fime → fine、teh → the、thankyou → thank you、thr → the、ot → of（[TypoCorrection]），按这块键盘上的键距和前一个词排。
        // 还能补全时改正词和补全词放在一起按同一个分数排（thr：the 在 three 前面），不是二选一。
        val hasPrefix = scored.isNotEmpty() || imported.isNotEmpty()
        val bundled = if (!spell) scored else trieEngine?.let { engine ->
                val typed = prefix.lowercase()
                val lm = englishContext(context)
                val limit = minOf(topK, TypoCorrection.LIMIT)
                val keys = keyDistance()
                // 先不读前一个词试一次：大多数按键没有改正词，就不必去读光标前的字。
                val rough = TypoCorrection.scored(typed, ENGLISH_LETTERS, limit = limit, context = lm, splits = true, keys = keys,
                    rank = engine::rankOf)
                if (rough.isEmpty()) return@let scored
                val previous = if (lm == null) null else try { previousWord?.invoke() } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) { null }
                val fixes = if (previous == null) rough else TypoCorrection.scored(typed, ENGLISH_LETTERS, limit = limit,
                    previous = previous, context = lm, splits = true, keys = keys, rank = engine::rankOf)
                val before = TypoCorrection.contextKey(previous)
                val cased = fixes.map { (word, cost) -> WordLexicon.cased(word, prefix) to cost }
                if (!completeWords) return@let cased.map { it.first }
                TypoCorrection.merge(scored, cased, topK) { word ->
                    lm?.cost(before, word.lowercase())?.toDouble() ?: engine.rankOf(word.lowercase())?.let { TypoCorrection.rankCost(it.second) }
                }
            } ?: scored
        if (!completeWords && hasPrefix && bundled === scored) return emptyList()
        val words = if (imported.isEmpty() || !completeWords) bundled else
            (bundled.take(1) + imported + bundled.drop(1)).distinctBy { it.lowercase() }.take(topK)
        val table = contractions
        val completed = if (table == null || !completeWords) words else EnglishContractionCompletion.apply(prefix, words, topK) { word ->
            table.display(word).takeIf { it != word } ?: table.offer(word)
        }
        // 「单独的 i 改成 I」（默认关）：只打了一个小写 i 时 I 排第一，不再另给小写 i。
        return if (capitalI)
            (listOf("I") + completed).distinctBy { it.lowercase() }.take(topK)
        else completed
    }

    /** 英文补全的开关；读不到设置（测试里的空 Context）时当关。 */
    private fun englishOption(context: Context, key: String, default: Boolean = false): Boolean = runCatching {
        com.kingzcheung.xime.settings.SettingsPreferences.getPrefsPublic(context).getBoolean(key, default)
    }.getOrDefault(false)
    
    private suspend fun getChineseAssociations(
        context: Context,
        inputText: String,
        topK: Int
    ): List<AssociationCandidate> = withContext(Dispatchers.Default) {
        try {
            if (!AssociationManager.isInitialized()) {
                val initSuccess = withContext(Dispatchers.IO) {
                    AssociationManager.initialize(context)
                }
                if (!initSuccess) {
                    Log.e(TAG, "AssociationManager initialization failed")
                    return@withContext emptyList()
                }
            }
            
            val candidates = AssociationManager.predict(inputText, topK)
            
            candidates
        } catch (e: Exception) {
            Log.e(TAG, "Chinese associations failed", e)
            emptyList()
        }
    }
    
    fun isInitialized(): Boolean = isInitialized
    
    fun isTrieInitialized(): Boolean = trieEngine?.isInitialized() ?: false
    
    fun release() {
        trieEngine?.release()
        trieEngine = null
        contractions = null
        isInitialized = false
    }
}
