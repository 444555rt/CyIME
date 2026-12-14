package com.kingzcheung.xime.speech

import org.json.JSONObject

/** 用户只选场景（speech-arch-1214）；模型和处理阶段由 [SpeechPlanner] 按调度表定。 */
internal enum class SpeechScenario(val id: String) {
    DICTATION("dictation"), CONTINUOUS("continuous"), CAPTION("caption"), MEETING("meeting"), FILE("file"), TRANSLATE("translate")
}

internal enum class DeviceTier(val id: String) { PHONE("phone"), PC("pc") }

/**
 * 调度表 assets/speech/speech-policy.json（两端共用）：每个模型在每种语言上的实测错字率和速度先验、每种语言里每对模型
 * 逐处融合是否更好、各场景能等多久。数据换了方案跟着变，不改代码；语言也只是数据（日语千问比 SenseVoice 差，是表里
 * 日语那一栏的数，不是代码里的规则）。
 */
internal class SpeechPolicy(val models: Map<String, Model>, val pairs: Map<String, Map<String, Pair>>,
    val draftOrder: Map<String, List<String>>, val scenarios: Map<String, Scenario>) {
    class Model(val id: String, val streaming: Boolean, val cer: Map<String, Double>, val rtf: Map<String, Double>) {
        fun supports(language: String) = language in cer
    }
    class Pair(val fuse: Boolean, val cer: Double, val secondAlone: Double)
    class Scenario(val budgetSec: Double, val segmentSec: Double, val background: Boolean)

    fun pair(language: String, first: String, second: String): Pair? = pairs[language]?.get("$first>$second")

    companion object {
        const val ASSET = "speech/speech-policy.json"

        fun parse(json: String): SpeechPolicy {
            val o = JSONObject(json)
            val ms = o.getJSONObject("models")
            val models = ms.keys().asSequence().associateWith { id ->
                val m = ms.getJSONObject(id); val r = m.getJSONObject("rtf"); val c = m.getJSONObject("cer")
                Model(id, m.getString("kind") == "streaming", c.keys().asSequence().associateWith { c.getDouble(it) },
                    r.keys().asSequence().associateWith { r.getDouble(it) })
            }
            val ps = o.getJSONObject("pairs")
            val pairs = ps.keys().asSequence().associateWith { lang ->
                val l = ps.getJSONObject(lang)
                l.keys().asSequence().associateWith { k ->
                    l.getJSONObject(k).let { Pair(it.getBoolean("fuse"), it.getDouble("cer"), it.getDouble("secondAlone")) }
                }
            }
            val os = o.getJSONObject("draftOrder")
            val order = os.keys().asSequence().associateWith { lang -> os.getJSONArray(lang).let { a -> List(a.length()) { a.getString(it) } } }
            val ss = o.getJSONObject("scenarios")
            val scenarios = ss.keys().asSequence().associateWith { k ->
                ss.getJSONObject(k).let { Scenario(it.getDouble("budgetSec"), it.getDouble("segmentSec"), it.getBoolean("background")) }
            }
            return SpeechPolicy(models, pairs, order, scenarios)
        }

        @Volatile private var cached: SpeechPolicy? = null
        fun load(context: android.content.Context): SpeechPolicy = cached ?: synchronized(this) {
            cached ?: parse(context.assets.open(ASSET).bufferedReader().use { it.readText() }).also { cached = it }
        }
    }
}

/**
 * 一个场景这次怎么认：[draft] 边说边出字（null = 停顿后才出字），然后依次过 [steps]；每一步 [Step.fuse] = 与上一步的
 * 结果逐处融合（[EvidenceFusion]），否则直接用这一步的结果。[expectedCer] 是调度表里这条组合的实测字错率。
 */
internal data class SpeechPlan(val draft: String?, val steps: List<Step>, val expectedCer: Double) {
    data class Step(val model: String, val fuse: Boolean)
    val finalModel: String? get() = steps.lastOrNull()?.model ?: draft
    fun uses(model: String): Boolean = draft == model || steps.any { it.model == model }
}

internal object SpeechPlanner {
    /** 融合要用 SenseVoice 的每帧概率当声音证据。 */
    const val ACOUSTIC_SCORER = "sensevoice"

    /** 模型目录里的 id → 调度表和判定模型里的名字；调度表不认识的模型返回 null。 */
    fun policyId(catalogId: String?): String? = when (catalogId) {
        SpeechModelCatalog.PARAFORMER -> "paraformer"
        SpeechModelCatalog.ZIPFORMER -> "zipformer"
        SpeechModelCatalog.SENSEVOICE -> "sensevoice"
        SpeechModelCatalog.XASR -> "xasr"
        SpeechModelCatalog.QWEN3_ASR_06B -> "qwen3"
        SpeechModelCatalog.ZIPFORMER_JA -> "zipformer-ja-fp32"
        SpeechModelCatalog.ZIPFORMER_JA_INT8 -> "zipformer-ja-int8"
        else -> null
    }

    /** 调度用哪种语言：认出来的语言优先，否则用设置里的语言；「中英自动」没认出时按中文。 */
    fun spoken(setting: String, detected: String? = null): String =
        if (!detected.isNullOrEmpty()) detected else if (setting == "auto" || setting.isEmpty()) "zh" else setting

    /**
     * 初稿说的是哪种语言：按一段（录音转文字一个约 20 秒的窗口）的文字判断，免得夹着一声 "Yeah." 单独算成英文、
     * 中文里一个「の」算成日语。看不出（空、只有标点）返回 ""。与 Windows SpeechPlanner.LanguageOf 同一算法。
     */
    fun languageOf(drafts: List<String>): String {
        var kana = 0; var hangul = 0; var han = 0; var latinWords = 0; var word = false
        for (c in drafts.joinToString(" ")) {
            val latin = c in 'A'..'Z' || c in 'a'..'z'
            if (latin && !word) latinWords++
            word = latin
            when (c) {
                in '\u3041'..'\u309F', in '\u30A1'..'\u30FA' -> kana++
                in '\uAC00'..'\uD7A3' -> hangul++
                in '\u3400'..'\u9FFF' -> han++
            }
        }
        val all = kana + hangul + han + latinWords
        return when {
            all == 0 -> ""
            kana * 5 >= all && kana >= 2 -> "ja"
            hangul * 2 >= all -> "ko"
            latinWords > han + kana + hangul -> "en"
            else -> "zh"
        }
    }

    /**
     * [installed]：本机已下载完整的模型 id（调度表里的名字）；[rtf]：本机实测每秒音频的计算秒数，没测过返回 null 用先验。
     * 调度表没有这种语言的组合时返回 null，调用方照旧用现有的语言默认模型。
     */
    fun plan(policy: SpeechPolicy, scenario: SpeechScenario, language: String, tier: DeviceTier, installed: Set<String>,
        rtf: (String) -> Double? = { null }): SpeechPlan? {
        val sc = policy.scenarios[scenario.id] ?: return null
        fun usable(id: String) = id in installed && policy.models[id]?.supports(language) == true
        fun speed(id: String) = rtf(id) ?: policy.models.getValue(id).rtf[tier.id] ?: Double.MAX_VALUE
        fun fits(id: String): Boolean {
            val r = speed(id)
            if (sc.background && sc.budgetSec >= 0) return r < 1.0   // 后台改：只要跟得上录音
            return sc.budgetSec < 0 || r * sc.segmentSec <= sc.budgetSec
        }
        val draft = policy.draftOrder[language]?.firstOrNull(::usable)
        val refiners = policy.models.values.filter { !it.streaming && usable(it.id) && fits(it.id) }.map { it.id }
        if (draft == null && refiners.isEmpty()) return null
        val canFuse = usable(ACOUSTIC_SCORER)
        fun cer(id: String) = policy.models.getValue(id).cer.getValue(language)
        /** 前一个结果 [prev] 之后接 [next]：(字错率, 是否融合)；表里没有这一对就直接用 [next]。 */
        fun step(prev: String, next: String): kotlin.Pair<Double, Boolean> {
            val p = policy.pair(language, prev, next) ?: return cer(next) to false
            return if (p.fuse && canFuse) p.cer to true else p.secondAlone to false
        }
        val options = ArrayList<SpeechPlan>()
        if (draft != null) options.add(SpeechPlan(draft, emptyList(), cer(draft)))
        for (r1 in refiners) {
            val (c1, f1) = if (draft != null) step(draft, r1) else cer(r1) to false
            options.add(SpeechPlan(draft, listOf(SpeechPlan.Step(r1, f1)), c1))
            // 两步：第一步直接用 r1 的结果（不与初稿融合），第二步的实测（r1>r2 这一对）才成立。
            for (r2 in refiners) {
                if (r2 == r1) continue
                val p = policy.pair(language, r1, r2) ?: continue
                val (c2, f2) = if (p.fuse && canFuse) p.cer to true else p.secondAlone to false
                options.add(SpeechPlan(draft, listOf(SpeechPlan.Step(r1, false), SpeechPlan.Step(r2, f2)), c2))
            }
        }
        // 字错率最低；相同时步骤少的、再相同时算得快的。
        return options.minWithOrNull(compareBy<SpeechPlan> { Math.round(it.expectedCer * 100) }
            .thenBy { it.steps.size }.thenBy { p -> p.steps.sumOf { speed(it.model) } })
    }
}
