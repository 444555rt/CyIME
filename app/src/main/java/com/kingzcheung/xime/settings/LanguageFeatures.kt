package com.kingzcheung.xime.settings

/**
 * 候选栏的功能按语言开不开，只在这里定（12-14 他：「中文有的英文没有…你是觉得英文布局跟中文布局不一样吗」）。
 * [LayoutFeatures] 管「哪种键盘布局」，这里管另一维「哪种语言、候选从哪来」；两张表一起才是全部。
 *
 * 规矩（和布局那张一样）：
 * 1. 候选栏功能默认对所有语言都开，中文有的英文、法德西意俄越马来、日语、韩语都要有。
 * 2. 功能要语言有什么数据，写在 [LanguageFeature.needs]（词表、前后词表），从语言实际带的数据推出来（[LanguageTraits.of]），
 *    不按语言名字开关：以后加的语言有词表就自动有纠错、有前后词表就自动有下一词。
 * 3. 真做不了或还没做的，在 [LanguageFeatures.exceptions] 写一条：哪个功能、哪种语言、为什么、是不是待办。
 * 4. LanguageFeatureMatrixTest 把所有语言 × 所有功能跑一遍：没理由的「不开」、用不上的例外会失败；
 *    「开」的格子还要真的跑得出来（展开有 ▾、纠错改得对），光登记不算。
 *
 * 2026-12-14 之前英文直接输入单独关掉了 ▾、纠错不看键距、下一词默认关，就是因为没有这一维，只按布局查了。
 */
enum class LanguageFeature(val title: String, val needs: Set<LanguageNeed>) {
    /** 候选不止一个就有 ▾，点开看全部（中文一直有；英文 12-14 前单独关了）。 */
    CANDIDATE_EXPAND("候选栏 ▾ 展开", emptySet()),
    /** 打错了给改对的词：按这块键盘上两个键的实际距离算按偏（见 association/TypoCorrection.kt 的原则）。 */
    TYPO_BY_KEY_DISTANCE("打错按键距给改对的词", setOf(LanguageNeed.WORD_LIST)),
    /** 前一个词参与候选排序（中文长句模型；英文前后词表）。 */
    CONTEXT_RANK("按前一个词排候选", setOf(LanguageNeed.CONTEXT_TABLE)),
    /** 上屏以后给下一个词（中文上屏联想；英文下一词）。 */
    NEXT_WORD("上屏后给下一个词", setOf(LanguageNeed.CONTEXT_TABLE)),
    /** 记住常选的词，下次排前面。 */
    LEARN_PICKS("记住常选的词", emptySet()),
    /** 候选里带表情（最多一个、最早第三）。 */
    CANDIDATE_EMOJI("候选里的表情", emptySet()),
}

/** 功能对语言数据的要求。[text] 是缺这项时给人看的原因。 */
enum class LanguageNeed(val text: String, val met: (LanguageTraits) -> Boolean) {
    WORD_LIST("这种语言没有词表（只打出字母，没有可以改成的词）", { it.route == CandidateRoute.ENGINE || it.wordList }),
    CONTEXT_TABLE("这种语言没有前后词表（不知道哪个词常跟在哪个词后面）", { it.route == CandidateRoute.ENGINE || it.contextTable }),
}

/** 候选从哪来。 */
enum class CandidateRoute(val title: String) {
    /** 引擎组字、选词上屏：中文各方案、日语、英文单词方案。 */
    ENGINE("引擎组字"),
    /** 字母直接上屏、上面给补全词：英文、西德法意俄越马来、韩语。 */
    DIRECT("直接上屏 + 补全"),
}

/** 一种语言（一种打法）在候选栏上有什么，全从它带的数据推出来。 */
data class LanguageTraits(
    val language: InputLanguage,
    val route: CandidateRoute,
    /** 有补全词表（英文随包；其他语言商店下载包）。 */
    val wordList: Boolean,
    /** 有前后词表（现在只有英文：english_bigrams.txt，滑行和下一词共用）。 */
    val contextTable: Boolean,
) {
    val label: String get() = "${language.displayName}·${route.title}"

    companion object {
        /** 英文随包带补全词表和前后词表；别的直接上屏语言看 [LetterLanguage.wordsModel]。 */
        fun of(language: InputLanguage, route: CandidateRoute): LanguageTraits = when (route) {
            CandidateRoute.ENGINE -> LanguageTraits(language, route, wordList = true, contextTable = true)
            CandidateRoute.DIRECT -> {
                val english = language == InputLanguage.ENGLISH
                LanguageTraits(language, route, wordList = english || LetterLanguage.of(language)?.wordsModel != null,
                    contextTable = english)
            }
        }

        /** 每种语言实际有的打法：直接上屏的语言走 DIRECT；中文、日语走引擎；英文还有「单词」方案走引擎。 */
        fun all(languages: List<InputLanguage> = InputLanguage.entries.filter { it != InputLanguage.UNSPECIFIED }):
            List<LanguageTraits> = languages.flatMap { language ->
                buildList {
                    if (language.typesLettersDirectly) add(of(language, CandidateRoute.DIRECT))
                    if (!language.typesLettersDirectly || language == InputLanguage.ENGLISH) add(of(language, CandidateRoute.ENGINE))
                }
            }
    }
}

data class LanguageException(
    val feature: LanguageFeature,
    /** 给人看的：哪些语言、哪种打法。 */
    val languages: String,
    val kind: LayoutExceptionKind,
    val reason: String,
    val applies: (LanguageTraits) -> Boolean,
)

object LanguageFeatures {
    /**
     * 所有例外都在这里。「还没做」的同时进待办，做完就删掉这条；样例里再没有语言用得上的例外，测试会失败。
     */
    val exceptions: List<LanguageException> = listOf(
        LanguageException(LanguageFeature.TYPO_BY_KEY_DISTANCE, "中文（全拼、双拼、14 键、九键）", LayoutExceptionKind.NOT_YET,
            "引擎按实测键距挑邻键，但每个邻键扣分一样（ln0.01）；按距离扣分 12-13 用粗模型试过更差（71.4→71.1），" +
                "要用英文这套高斯落点模型重测，好了再换；14 键、九键的邻键还是写死的表") { t ->
            t.route == CandidateRoute.ENGINE && t.language == InputLanguage.CHINESE
        },
        LanguageException(LanguageFeature.TYPO_BY_KEY_DISTANCE, "日语、英文单词方案", LayoutExceptionKind.NOT_YET,
            "引擎方案里没配按键纠错（日语 azooKey、英文单词方案都没有）") { t ->
            t.route == CandidateRoute.ENGINE && t.language != InputLanguage.CHINESE
        },
        LanguageException(LanguageFeature.CONTEXT_RANK, "英文直接输入", LayoutExceptionKind.NOT_YET,
            "前一个词只用在纠错上；补全词还只按词频排，要把前后词表接到补全排序（要量延迟）") { t ->
            t.route == CandidateRoute.DIRECT && t.contextTable
        },
        LanguageException(LanguageFeature.CONTEXT_RANK, "日语、英文单词方案", LayoutExceptionKind.NOT_YET,
            "上屏前文只接了中文的长句模型") { t -> t.route == CandidateRoute.ENGINE && t.language != InputLanguage.CHINESE },
        LanguageException(LanguageFeature.NEXT_WORD, "日语、英文单词方案", LayoutExceptionKind.NOT_YET,
            "上屏联想只查中文词表") { t -> t.route == CandidateRoute.ENGINE && t.language != InputLanguage.CHINESE },
        LanguageException(LanguageFeature.LEARN_PICKS, "所有直接上屏的语言（英文、西德法意俄越马来、韩语）", LayoutExceptionKind.NOT_YET,
            "补全词不记用户选过哪个，排序只看词表词频") { t -> t.route == CandidateRoute.DIRECT },
        LanguageException(LanguageFeature.CANDIDATE_EMOJI, "日语、英文单词方案", LayoutExceptionKind.NOT_YET,
            "表情候选只接在中文方案（拼音、双拼、注音、自定义编码）后面，日语和英文单词方案没接") { t ->
            t.route == CandidateRoute.ENGINE && t.language != InputLanguage.CHINESE
        },
        LanguageException(LanguageFeature.CANDIDATE_EMOJI, "所有直接上屏的语言", LayoutExceptionKind.NOT_YET,
            "表情候选接在引擎方案后面，直接上屏不经过引擎；要给英文等配词→表情表") { t -> t.route == CandidateRoute.DIRECT },
    )

    fun decide(feature: LanguageFeature, traits: LanguageTraits): LayoutDecision {
        exceptions.firstOrNull { it.feature == feature && it.applies(traits) }?.let {
            return LayoutDecision(false, "${it.kind.label}：${it.reason}", schemeApplies = true)
        }
        feature.needs.firstOrNull { !it.met(traits) }?.let { return LayoutDecision(false, it.text, schemeApplies = true) }
        return LayoutDecision(true, null, schemeApplies = true)
    }

    /** 给人看的总表：每种语言每个功能开没开、为什么。 */
    fun table(rows: List<LanguageTraits> = LanguageTraits.all()): String = buildString {
        for (row in rows) {
            appendLine("## ${row.label}")
            for (feature in LanguageFeature.entries) {
                val d = decide(feature, row)
                appendLine("- ${if (d.supported) "✓" else "✗"} ${feature.title}${d.reason?.let { "：$it" } ?: ""}")
            }
        }
    }
}
