package com.kingzcheung.xime.settings

import com.kingzcheung.xime.association.TypoCorrection
import com.kingzcheung.xime.association.WordLexicon
import com.kingzcheung.xime.ui.keyboard.CandidateBarState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 所有语言 × 候选栏所有功能跑一遍（12-14 他：「中文有的英文没有…一个一个排查」）。和 [LayoutFeatureMatrixTest] 是一对：
 * 那张按键盘布局，这张按语言和候选来路。
 *
 * 会失败的情况，以及该怎么办：
 * - 一条例外再没有语言用得上 → 删掉那条（多半是做完了）。
 * - 表变了 → 看 build/language-feature-matrix.txt，确认每个 ✗ 都有真实原因，再抄到 src/test/resources/language-feature-matrix.txt。
 * - 表上是 ✓ 但跑不出来：▾ 不出、打错改不对 → 修代码，不许改表。
 * - 加了带词表的新语言，tools/wordlists 里没有它的词表 → 补上，纠错按同一套原则自动有。
 */
class LanguageFeatureMatrixTest {
    private val rows = LanguageTraits.all()

    private fun file(path: String): File = listOf(File(path), File("../$path"), File("app/$path")).first { it.isFile }

    @Test fun everyExceptionStillApplies() {
        val unused = LanguageFeatures.exceptions.filter { e -> rows.none { e.applies(it) } }
        assertTrue("没有语言用得上的例外，删掉：${unused.map { "${it.feature} ${it.languages}" }}", unused.isEmpty())
    }

    @Test fun everyRefusalHasAReason() {
        for (row in rows) for (feature in LanguageFeature.entries) {
            val decision = LanguageFeatures.decide(feature, row)
            assertTrue("${row.label} ${feature.title} 不开却没写原因", decision.supported || !decision.reason.isNullOrBlank())
        }
    }

    @Test fun tableMatchesTheCheckedInCopy() {
        val table = LanguageFeatures.table(rows)
        File("build").mkdirs()
        File("build/language-feature-matrix.txt").writeText(table)
        assertEquals("功能表变了：看 build/language-feature-matrix.txt，确认后抄到 src/test/resources/language-feature-matrix.txt",
            file("src/test/resources/language-feature-matrix.txt").readText(), table)
    }

    /** 表上说有 ▾ 的，每种来路的候选栏真的出 ▾。 */
    @Test fun expandShowsForEveryLanguage() {
        for (row in rows.filter { LanguageFeatures.decide(LanguageFeature.CANDIDATE_EXPAND, it).supported }) {
            val state = when (row.route) {
                // 直接上屏：打的词排第一个，后面是补全词，都在联想那一行（KeyboardView showsTypedEnglishWord）。
                CandidateRoute.DIRECT -> CandidateBarState.from(candidates = emptyList(), candidateComments = emptyList(),
                    inputText = "", isComposing = false, associationCandidates = listOf("hel", "hello", "help"),
                    isShowingRecentClipboard = false, hasNextPage = false)
                CandidateRoute.ENGINE -> CandidateBarState.from(candidates = listOf("你好", "拟好"), candidateComments = emptyList(),
                    inputText = "nihao", isComposing = true, associationCandidates = emptyList(),
                    isShowingRecentClipboard = false, hasNextPage = false)
            }
            assertTrue("${row.label}：候选不止一个却没有 ▾（$state）", CandidateBarState.showsExpand(state))
        }
    }

    /**
     * 表上说有纠错的直接上屏语言，用它自己的词表真的改得对：常用词里两个字母打反（和键盘排列无关，每种语言都能出题），
     * 改对的词要在前两个里。按键距的部分在 TypoCorrectionTest 里单独卡（m 和 n 比 f 和 t 近）。
     */
    @Test fun typoCorrectionWorksForEveryLanguageWithAWordList() {
        for (row in rows.filter { it.route == CandidateRoute.DIRECT &&
            LanguageFeatures.decide(LanguageFeature.TYPO_BY_KEY_DISTANCE, it).supported }) {
            val correct: (String) -> List<String>
            val words: List<String>
            if (row.language == InputLanguage.ENGLISH) {
                words = file("src/main/assets/english.txt").readLines().map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                val rank = HashMap<String, Int>()
                words.forEachIndexed { i, w -> rank.putIfAbsent(w, i) }
                val sorted = rank.keys.sorted()
                correct = { typed ->
                    val p = sorted.binarySearch(typed).let { if (it < 0) -it - 1 else it }
                    val completes = p < sorted.size && sorted[p].startsWith(typed)
                    TypoCorrection.corrections(typed, "abcdefghijklmnopqrstuvwxyz", completes, splits = true) { w -> rank[w]?.let { w to it } }
                }
            } else {
                val list = file("tools/wordlists/cyime-words-${row.language.id}-v1.txt")
                words = list.readLines().map { it.trim() }.filter { it.isNotEmpty() }
                val lexicon = WordLexicon(words)
                correct = { typed -> if (lexicon.complete(typed, 1).isNotEmpty()) emptyList() else lexicon.correct(typed, 2, TypoCorrection.QWERTY) }
            }
            val probes = probes(words)
            assertTrue("${row.label}：出不了题（词表太小？）", probes.size >= 50)
            // 去重音比：越南语一个去声调写法对应好几个词（nhung → những、nhưng），选哪个声调是词频的事，和纠错无关。
            val fixed = probes.count { (typed, word) -> correct(typed).any { WordLexicon.fold(it) == WordLexicon.fold(word) } }
            assertTrue("${row.label}：两个字母打反只改对 $fixed/${probes.size}", fixed * 100 >= probes.size * 80)
        }
    }

    /** 前 3000 个常用词里 5–9 个字母、全是字母的，把中间两个不同的字母对调；对调后本身是词或还能补全的不算题。 */
    private fun probes(words: List<String>): List<Pair<String, String>> {
        val known = words.mapTo(HashSet()) { WordLexicon.fold(it) }
        val prefixes = HashSet<String>()
        for (w in known) for (i in 1..w.length) prefixes += w.substring(0, i)
        return words.asSequence().take(3000).filter { it.length in 5..9 && it.all(Char::isLetter) && it == it.lowercase() }
            .mapNotNull { word ->
                val i = word.length / 2
                if (word[i - 1] == word[i]) return@mapNotNull null
                val typed = word.substring(0, i - 1) + word[i] + word[i - 1] + word.substring(i + 1)
                if (WordLexicon.fold(typed) in prefixes) null else typed to word
            }.take(200).toList()
    }
}
