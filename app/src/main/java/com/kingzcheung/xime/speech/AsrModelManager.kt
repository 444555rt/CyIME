package com.kingzcheung.xime.speech

import android.content.Context
import com.kingzcheung.xime.model.ModelCategory
import com.kingzcheung.xime.model.ModelManager
import com.kingzcheung.xime.model.ModelStorage
import com.kingzcheung.xime.settings.InputLanguage
import java.io.File

/**
 * ASR 模型管理与选择。
 *
 * 使用官方 sherpa-onnx；保留原市场 Zipformer，补充 ASRInput 模型和双模型选择。
 * 模型清单与描述来自「扩展商店」远程索引（[ModelManager]，category=asr），
 * 新语音模型也有本地固定索引；索引离线时保留 Zipformer 兼容入口。
 */
class AsrModelManager(private val context: Context) {

    companion object {
        /** 内置默认 ASR 模型（远程索引加载前/失败时的兜底）。 */
        val DEFAULT_MODEL = AsrModelInfo(
            id = "zipformer-zh-int8",
            name = "Zipformer · 中文",
            description = "Zipformer 架构，适合实时语音识别，int8 量化",
            language = "zh",
            size = "132.63MB",
            downloadUrl = "https://www.modelscope.cn/models/bikeand/asr/resolve/master/sherpa-onnx-streaming-zipformer-zh-int8-2025-06-30.tar.bz2",
            modelType = "transducer",
            files = listOf("encoder.int8.onnx", "decoder.onnx", "joiner.int8.onnx", "tokens.txt"),
            encoderFile = "encoder.int8.onnx",
            decoderFile = "decoder.onnx",
            joinerFile = "joiner.int8.onnx"
        )

        /** 把索引里的 ModelInfo 转换为 ASR 专用模型信息。 */
        private fun toAsrModelInfo(info: com.kingzcheung.xime.model.ModelInfo): AsrModelInfo {
            val version = info.resolvedVersion()
            val fileNames = info.files.map { it.name }
            val japanese = SpeechModelCatalog.isJapaneseZipformer(info.id)
            val japaneseSuffix = if (info.id == SpeechModelCatalog.ZIPFORMER_JA_INT8) ".int8.onnx" else ".onnx"
            return AsrModelInfo(
                id = info.id,
                name = SpeechModelSelection.displayName(info.id) ?: info.name,
                description = info.description,
                language = when (info.id) {
                    SpeechModelCatalog.ZIPFORMER_JA, SpeechModelCatalog.ZIPFORMER_JA_INT8 -> "ja"
                    SpeechModelCatalog.SENSEVOICE, SpeechModelCatalog.QWEN3_ASR_06B -> "auto"
                    SpeechModelCatalog.PARAFORMER -> "zh-en"
                    else -> "zh"
                },
                size = version?.size ?: info.size,
                downloadUrl = info.archiveUrl ?: "",
                modelType = when (info.id) {
                    SpeechModelCatalog.ZIPFORMER_JA, SpeechModelCatalog.ZIPFORMER_JA_INT8 -> "offline-transducer"
                    SpeechModelCatalog.PARAFORMER -> "paraformer"
                    SpeechModelCatalog.SENSEVOICE -> "sensevoice"
                    SpeechModelCatalog.QWEN3_ASR_06B -> "qwen3-asr"
                    else -> "transducer"
                },
                files = fileNames,
                encoderFile = if (japanese) "encoder-epoch-99-avg-1$japaneseSuffix" else "encoder.int8.onnx",
                decoderFile = if (japanese) "decoder-epoch-99-avg-1$japaneseSuffix" else if (info.id == SpeechModelCatalog.PARAFORMER) "decoder.int8.onnx" else "decoder.onnx",
                joinerFile = if (japanese) "joiner-epoch-99-avg-1$japaneseSuffix" else "joiner.int8.onnx"
            )
        }
    }

    data class AsrModelInfo(
        val id: String,
        val name: String,
        val description: String = "",
        val language: String,
        val size: String,
        val downloadUrl: String,
        val modelType: String = "transducer",
        val files: List<String>,
        val encoderFile: String = "",
        val decoderFile: String = "",
        val joinerFile: String = ""
    )

    /** ASR 分类的模型清单（索引优先，索引未加载时用内置默认）。 */
    fun getAsrModels(): List<AsrModelInfo> {
        val fromIndex = ModelManager.getModelsByCategory(ModelCategory.ASR)
            .map { toAsrModelInfo(it) }
        // The speech catalog is for recognizers only; a speaker (voiceprint) entry must never become a fake ASR model.
        return (fromIndex + SpeechModelCatalog.models.filter { it.category == ModelCategory.ASR }.map(::toAsrModelInfo) + DEFAULT_MODEL)
            .distinctBy { it.id }.sortedBy { SpeechModelSelection.primaryIds.indexOf(it.id).let { order -> if (order < 0) Int.MAX_VALUE else order } }
    }

    fun isModelReady(): Boolean = try { selection().ready } catch (_: Exception) { false }

    data class Selection(
        val mode: String,
        val first: AsrModelInfo?, val firstDir: File?, val secondDir: File?,
        val recognitionLanguage: String = "auto",
        /** 整句定稿用的 X-ASR 目录；为 null 时整句定稿用 SenseVoice。 */
        val finalizerDir: File? = null,
    ) {
        val ready: Boolean get() = (first == null || firstDir != null && first.files.isNotEmpty() && first.files.all { File(firstDir, it).let { f -> f.isFile && f.length() > 0 } }) &&
            (secondDir == null || listOf("model.int8.onnx", "tokens.txt").all { File(secondDir, it).let { f -> f.isFile && f.length() > 0 } })
        val key: String get() = listOfNotNull(firstDir, secondDir, finalizerDir).joinToString(prefix = "$mode:$recognitionLanguage:") { dir ->
            dir.absolutePath + ":" + dir.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }
                .joinToString { "${it.name}:${it.length()}:${it.lastModified()}" }
        }
    }

    fun selection(mode: String = getSelectedModelId(), language: InputLanguage? = null): Selection {
        if (language != null) require(SpeechLanguages.supports(mode, language)) {
            SpeechStartProblems.languageUnsupported(language.displayName)
        }
        // SenseVoice's automatic language detection turns short, phone-quality Mandarin into Japanese
        // (2026-10-18: up to 23% of 0.5 s telephone-band clips with "auto", none with "zh"). Chinese and
        // an unspecified language always decode as Chinese, in every build. Detection stays only when the
        // voice language is explicitly Japanese or English (one shared engine for both, as before).
        val languageId = when (language) {
            InputLanguage.JAPANESE, InputLanguage.ENGLISH -> "auto"
            // 韩语只走 SenseVoice（#453），按韩语解，不自动判断语言、不当中文。
            InputLanguage.KOREAN -> "ko"
            else -> "zh"
        }
        fun dir(id: String): File {
            ModelStorage.migrateLegacyForModel(context, id)
            return ModelStorage.getModelDir(context, id)
        }
        val firstId = when (mode) {
            SpeechModelCatalog.TWO_PASS -> SpeechModelCatalog.PARAFORMER
            SpeechModelCatalog.ZIPFORMER_TWO_PASS -> SpeechModelCatalog.ZIPFORMER
            else -> null
        }
        if (firstId != null) return Selection(mode,
            getAsrModels().first { it.id == firstId }, dir(firstId), dir(SpeechModelCatalog.SENSEVOICE), languageId)
        val info = getAsrModels().firstOrNull { it.id == mode } ?: error("不支持的语音模型：$mode")
        return if (info.modelType == "sensevoice") Selection(mode, null, null, dir(mode), languageId)
        else Selection(mode, info, dir(mode), null, languageId)
    }

    /** X-ASR for 整句定稿, when chosen ([finalizer]) and fully downloaded; when it applies is [SpeechModelSelection.xasrFinalizes]. */
    fun wholeSentenceFinalizer(selection: Selection, finalizer: String): Selection {
        if (finalizer != SpeechModelCatalog.XASR) return selection
        if (!SpeechModelSelection.xasrFinalizes(selection.mode, selection.recognitionLanguage == "zh", wholeSentenceOn = true)) return selection
        return if (isXasrReady()) selection.copy(finalizerDir = ModelStorage.getModelDir(context, SpeechModelCatalog.XASR)) else selection
    }

    /** Every X-ASR file is on disk; the settings page shows the same check the :asr service uses. */
    fun isXasrReady(): Boolean {
        val info = getAsrModels().firstOrNull { it.id == SpeechModelCatalog.XASR } ?: return false
        val dir = ModelStorage.getModelDir(context, SpeechModelCatalog.XASR)
        return info.files.isNotEmpty() && info.files.all { File(dir, it).let { f -> f.isFile && f.length() > 0 } }
    }

    /** Qwen3-ASR 0.6B INT8 长录音深度精修模型是否已完整就绪。 */
    fun isQwen3Ready(): Boolean {
        val info = getAsrModels().firstOrNull { it.id == SpeechModelCatalog.QWEN3_ASR_06B } ?: return false
        val dir = ModelStorage.getModelDir(context, SpeechModelCatalog.QWEN3_ASR_06B)
        return info.files.isNotEmpty() && info.files.all { File(dir, it).let { f -> f.isFile && f.length() > 0 } }
    }

    fun qwen3Dir(): File? = if (isQwen3Ready()) ModelStorage.getModelDir(context, SpeechModelCatalog.QWEN3_ASR_06B) else null

    fun senseVoiceDir(): File? {
        ModelStorage.migrateLegacyForModel(context, SpeechModelCatalog.SENSEVOICE)
        val dir = ModelStorage.getModelDir(context, SpeechModelCatalog.SENSEVOICE)
        return dir.takeIf { listOf("model.int8.onnx", "tokens.txt").all { name -> File(it, name).let { f -> f.isFile && f.length() > 0 } } }
    }

    fun paraformerDir(): File? {
        ModelStorage.migrateLegacyForModel(context, SpeechModelCatalog.PARAFORMER)
        val dir = ModelStorage.getModelDir(context, SpeechModelCatalog.PARAFORMER)
        return dir.takeIf { listOf("encoder.int8.onnx", "decoder.int8.onnx", "tokens.txt").all { name -> File(it, name).let { f -> f.isFile && f.length() > 0 } } }
    }

    /** Called on the speech worker: model file checks/migration never enter the key path. */
    fun selectionForLanguage(language: InputLanguage): Selection {
        val mode = getSelectedModelId(language)
        val chosen = selection(mode, language)
        if (chosen.ready) return chosen
        if (language == InputLanguage.JAPANESE) {
            // 语言页手选的模型不可用时不偷偷换模型，也别让已下载另一版的用户再去下载。
            val installed = SpeechLanguages.japaneseModels.firstOrNull { it != mode && selection(it, language).ready }
            if (installed != null) error("选中的日语模型未下载完整，可切换到已安装的${SpeechModelSelection.displayName(installed)}。${SpeechStartProblems.OPEN_SETTINGS}")
        }
        error(SpeechStartProblems.modelMissing(language.displayName))
    }

    private val preferences get() = context.getSharedPreferences("asr_model", Context.MODE_PRIVATE)

    /** Persist the complete selection as one value, also passed explicitly to the :asr process. */
    fun getSelectedModelId(): String {
        val initial = com.kingzcheung.xime.model.DeviceDefaults.voiceModel(context)
        return preferences.getString("selected_model", initial) ?: initial
    }

    /**
     * 调度器给听写定的方案（speech-arch-1214）：用户不选模型，按已下载的模型和调度表里的实测效果定。中文、日语接了
     * （日语那一栏是短句听写的实测，FLEURS + Common Voice）；调度表没有这种语言的组合、或一个能用的模型都没有时
     * 返回 null，照旧用下面的语言默认。
     */
    internal fun plannedDictation(language: InputLanguage): SpeechPlan? = when (language) {
        InputLanguage.CHINESE -> planned(SpeechScenario.DICTATION, "zh")
        InputLanguage.JAPANESE -> planned(SpeechScenario.DICTATION, "ja")
        else -> null
    }

    /** 本机已下载完整的模型（调度表里的名字）。 */
    private fun plannedInstalled(): Set<String> = buildSet {
        for (id in listOf(SpeechModelCatalog.PARAFORMER, SpeechModelCatalog.ZIPFORMER, SpeechModelCatalog.SENSEVOICE,
                SpeechModelCatalog.ZIPFORMER_JA_INT8, SpeechModelCatalog.ZIPFORMER_JA))
            if (runCatching { selection(id).ready }.getOrDefault(false)) SpeechPlanner.policyId(id)?.let(::add)
        if (runCatching { isXasrReady() }.getOrDefault(false)) add("xasr")
        if (runCatching { isQwen3Ready() }.getOrDefault(false)) add("qwen3")
    }

    private fun planned(scenario: SpeechScenario, language: String): SpeechPlan? = runCatching {
        SpeechPlanner.plan(SpeechPolicy.load(context), scenario, language, DeviceTier.PHONE, plannedInstalled())
    }.getOrNull()

    /** 这一场景、这种语言，调度表选不选 [model] 再认一遍；表里没有这种语言（没测过）时不选，留初稿。 */
    internal fun refinesWith(model: String, scenario: SpeechScenario, language: String): Boolean = planned(scenario, language)?.uses(model) == true

    /**
     * 字幕要不要再用千问精修（代替原来的「字幕二次校正」开关，speech-arch-1214）：按字幕语言查调度表，
     * 这台手机算得过来、这种语言实测千问更好才用。平板实测千问每秒语音要 1.1 秒计算（zipformer-caption-1215），
     * 跟不上连续说话，所以手机上现在都不用；日语实测千问不如 SenseVoice。表里没有的语言不用（原来默认关）。
     */
    fun captionRefinerDir(languageId: String): File? =
        if (planned(SpeechScenario.CAPTION, SpeechPlanner.spoken(languageId))?.uses("qwen3") == true) qwen3Dir() else null

    /**
     * [plannedDictation] 落到现有的模型组合上：流式首遍 + SenseVoice（逐处融合）、或只用 SenseVoice。日语：表里选的
     * 日语 Zipformer（原版 / 轻量），只下了 SenseVoice 就用它；日语 Zipformer 之后再过整句模型的组合这版没有，只用初稿。
     */
    fun plannedMode(language: InputLanguage): String? {
        val plan = plannedDictation(language) ?: return null
        val sense = runCatching { selection(SpeechModelCatalog.SENSEVOICE).ready }.getOrDefault(false)
        return when (plan.draft) {
            "paraformer" -> if (sense) SpeechModelCatalog.TWO_PASS else SpeechModelCatalog.PARAFORMER
            "zipformer" -> if (sense) SpeechModelCatalog.ZIPFORMER_TWO_PASS else SpeechModelCatalog.ZIPFORMER
            "zipformer-ja-fp32" -> SpeechModelCatalog.ZIPFORMER_JA
            "zipformer-ja-int8" -> SpeechModelCatalog.ZIPFORMER_JA_INT8
            null -> if (sense) SpeechModelCatalog.SENSEVOICE else null
            else -> null   // 调度表里有、这个版本还没接的流式模型（流式 X-ASR）：照旧
        }
    }

    /** 整句定稿用哪个模型：调度器的最后一步是 X-ASR 就用它，否则 SenseVoice。 */
    fun plannedFinalizer(): String =
        if (plannedDictation(InputLanguage.CHINESE)?.finalModel == "xasr") SpeechModelCatalog.XASR else SpeechModelCatalog.SENSEVOICE

    /** Language choices are independent. Legacy global choices remain a read-only migration fallback. */
    fun getSelectedModelId(language: InputLanguage): String {
        require(language in InputLanguage.speech) {
            if (language == InputLanguage.UNSPECIFIED) "当前方案未标注语言，请在「已安装的方案」里给它选语言" else "暂时没有${language.displayName}语音识别"
        }
        plannedMode(language)?.let { return it }
        preferences.getString("selected_model_${language.id}", null)?.let { stored ->
            val mode = SpeechModelSelection.withoutRetiredCorrector(stored)
            if (mode != stored) {
                preferences.edit().putString("selected_model_${language.id}", mode).apply()
                SpeechModelSelection.retiredCorrectors.forEach { ModelStorage.getModelDir(context, it).deleteRecursively() }
            }
            return mode
        }
        val legacy = getSelectedModelId()
        if (language == InputLanguage.JAPANESE) {
            // 走到这里 = 调度表没给出方案（一个日语能用的模型都没下载）：提示下载轻量版（下载默认，体积小）。
            val saved = legacy.takeIf { preferences.contains("selected_model") && SpeechLanguages.supports(it, language) }
            return (listOfNotNull(saved) + SpeechLanguages.japaneseModels).distinct()
                .firstOrNull { selection(it, language).ready }
                ?: saved ?: SpeechModelCatalog.ZIPFORMER_JA_INT8
        }
        if (SpeechLanguages.supports(legacy, language)) return withDefaultCorrection(legacy, language)
        return runCatching { SpeechLanguages.select(language, legacy) { selection(it, language).ready } }.getOrElse {
            when (language) {
                InputLanguage.ENGLISH -> SpeechModelCatalog.PARAFORMER
                in InputLanguage.senseVoiceOnly -> SpeechModelCatalog.SENSEVOICE
                else -> com.kingzcheung.xime.model.DeviceDefaults.voiceModel(context)
            }
        }
    }

    /**
     * Unchosen Chinese/English default: Paraformer alone misrecognizes about one character in
     * five (2026-10-07 FLEURS, 18% CER); once SenseVoice is downloaded, correct each pause with it.
     * The 完整版 without Paraformer starts on SenseVoice alone; once Paraformer is downloaded it gets the
     * same streaming preview + SenseVoice. Any explicit per-language or legacy choice, including correction off, is kept.
     */
    private fun withDefaultCorrection(mode: String, language: InputLanguage): String =
        if ((mode == SpeechModelCatalog.PARAFORMER ||
                mode == SpeechModelCatalog.SENSEVOICE && SpeechLanguages.supports(SpeechModelCatalog.TWO_PASS, language)) &&
            !preferences.contains("selected_model") &&
            runCatching { selection(SpeechModelCatalog.TWO_PASS).ready }.getOrDefault(false)) SpeechModelCatalog.TWO_PASS
        else mode

    fun setModel(modelId: String, language: InputLanguage) {
        require(SpeechLanguages.supports(modelId, language)) { "所选模型不支持${language.displayName}语音" }
        preferences.edit().putString("selected_model_${language.id}", modelId).apply()
    }

    fun setFirstPassModel(modelId: String, language: InputLanguage) =
        setModel(SpeechModelSelection.selectPrimary(getSelectedModelId(language), modelId), language)

    fun setRefinementEnabled(enabled: Boolean, language: InputLanguage) =
        setModel(SpeechModelSelection.withCorrection(getSelectedModelId(language), enabled), language)

    fun getFirstPassModelId(): String = SpeechModelSelection.primary(getSelectedModelId())

    fun isRefinementEnabled(): Boolean = SpeechModelSelection.hasCorrection(getSelectedModelId())

    fun setFirstPassModel(modelId: String) {
        setModel(SpeechModelSelection.selectPrimary(getSelectedModelId(), modelId))
    }

    fun setRefinementEnabled(enabled: Boolean) {
        setModel(SpeechModelSelection.withCorrection(getSelectedModelId(), enabled))
    }

    fun setModel(modelId: String) {
        preferences.edit().putString("selected_model", modelId).apply()
    }
}
