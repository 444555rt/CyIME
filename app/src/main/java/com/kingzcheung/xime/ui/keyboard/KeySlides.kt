package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.settings.InputLanguage
import com.kingzcheung.xime.settings.InputProfile
import com.kingzcheung.xime.settings.LayoutTraits
import com.kingzcheung.xime.settings.TapCode

/**
 * 键上滑动按键盘选，不冲突的可以同时开（他 12-17：「五选一的目的就是防止冲突，但不冲突的也误伤了。
 * 把所有排列组合、所有冲突都列出来，不冲突的都可以自由选择」）。
 *
 * 每个功能占的手势和时机（冲突就是同一个时机抢同一种手势，见 [SlideKeyboard.compatible]）：
 * - 角标：上下滑，任何时候。
 * - 光标：左右横扫（[keyboardSwipeHorizontal]，过 [KEYBOARD_SWIPE_CURSOR_START_DP]），任何时候。
 * - 笔画：任意方向短划，只在打拼音时（KeyboardView 的 strokeSlideOn，外层先接走）；和角标一起开时长按另给上下两格（KeyButton 的 strokeKeepsCorners）。
 * - 手写：任意形状，只在没打拼音时起笔（[KeyboardInk.canStart]）。
 * - 滑行：一笔划过几个键，任何时候。
 * - 选字母：合并键左右短滑出左右字母；九键上下左右拂出字母。都是打字本身，任何时候。
 * 能同时开的只有：角标+光标、角标+笔画、光标+笔画、笔画+手写、合并键的角标+选字母；其余都冲突。
 *
 * 12-13 他「不同语言、不同键盘被一起锁住是纯纯的 bug」：仍是每类键盘各一组选择，键盘之间互不影响。
 * 键盘按「键上长什么」分（[SlideKeyboard.of]，从 [LayoutTraits] 推，不看布局名字）：新建布局自动归到其中一类。
 * 注音、假名九键、笔画键盘、手写板、数字和符号页不在这里：它们没有这个选择，滑行、笔画筛选、键盘手写永远不会出现在上面。
 *
 * 存法：每类键盘一个字符串（[SlideKeyboard.prefKey]），几样用「+」连（CORNER+CURSOR），全关写 OFF；
 * 只开一样时和 1.16.12 写的一样。[SETS_KEY] 记「已经是能多选的存法」：没有它而 key_slide_* 有值的是 1.16.12 存的，
 * 读的时候按 [upgradeSingle] 换算一次（1.16.12 把「整键盘光标」「笔画」当成占满所有方向，角标被挪去长按，见 README 12-17）。
 * 旧开关（glide_typing_v2、glide_typing_chinese、t9_glide_typing、t9_flick_letters、fourteen_letter_swipe、stroke_assist_slide、
 * keyboard_handwriting、cursor_gesture_mode=KEYBOARD）只用来升级和恢复旧备份：save() 只删不写。
 * 程序里改键上滑动只走 [withKeySlide] / [toggleKeySlide] / [KeySlides.toggle]。
 *
 * 角标只记在这里（他 12-18 选「改成写进角标卡」）：「角标与长按」三选一的「长按」= 四个键盘都不勾角标，
 * 「上下滑输入符号」关 = 四个键盘都不勾角标、键上也不画角标。symbol_input_mode=LONG_PRESS 留作「长按」的记号：
 * 只决定没勾角标、上下滑又空着的键盘用哪种长按（[forSlideKeyboard]）；有它时四个键盘都不勾角标（[settleCorners]）。
 * 读到旧存的 LONG_PRESS（1.16.13 以前、恢复的旧备份）按「四个键盘都去掉角标」换算一次，升级后照样长按出上角标、下滑出下角标。
 * 选「滑动」时某个键盘选了「关」（或别的、没勾角标）照旧：滑动不出角标，长按弹出两格（和 1.16.12 一样）。
 */
/** [short]：设置页图例卡下面的名字。 */
enum class KeySlide(val label: String, val short: String) {
    /**
     * 上下滑出键上的上下角标。不勾 = 这个键盘长按弹出上下两格；三选一选了「长按」（四个键盘都不勾，12-18）时，
     * 上下滑没给别的功能的键盘照原来「长按」打：长按出上角标、下滑出下角标。
     */
    CORNER("角标", "角标"),
    /** 合并键：左右滑出左右字母；九键：上下左右滑出字母（原「拂动」）。 */
    KEY_LETTERS("滑出键上的字", "选字母"),
    GLIDE("滑行", "滑行"),
    /** 打拼音时在键上划横竖撇点折筛字；没在打字时不接手。 */
    STROKE("笔画筛选", "笔画"),
    HANDWRITING("键盘手写", "手写"),
    /** 在键盘上左右横扫移光标（原「键盘面板滑动光标」），按住 Shift 滑是选中。 */
    CURSOR("移动光标", "光标"),
    /** 全都不开（设置页「关」那张卡；存成 OFF）。不会出现在一个键盘的那组选择里。 */
    OFF("关", "关");

    companion object {
        fun fromName(name: String?): KeySlide? = entries.firstOrNull { it.name == name }
    }
}

/** 一个键盘开着的那组：OFF 不在里面，空 = 关。按 [KeySlide] 的先后存。 */
typealias SlideSet = Set<KeySlide>

/** 存成字符串：CORNER+CURSOR；空写 OFF。 */
fun SlideSet.encode(): String = if (isEmpty()) KeySlide.OFF.name
    else KeySlide.entries.filter { it in this }.joinToString("+") { it.name }

/** 读存着的字符串；认不出（别的版本写的乱值）返回 null。 */
fun decodeSlideSet(raw: String?): SlideSet? {
    if (raw.isNullOrBlank()) return null
    val parts = raw.split('+').map { KeySlide.fromName(it.trim()) ?: return null }
    return parts.filter { it != KeySlide.OFF }.toSet()
}

enum class SlideKeyboard(val title: String, val prefKey: String, val options: List<KeySlide>) {
    CHINESE_LETTERS("中文 26 键（及自建单字母）", "key_slide_chinese_letters",
        listOf(KeySlide.CORNER, KeySlide.CURSOR, KeySlide.STROKE, KeySlide.HANDWRITING, KeySlide.GLIDE, KeySlide.OFF)),
    MERGED("14 键、17/18 键（合并键）", "key_slide_merged",
        listOf(KeySlide.CORNER, KeySlide.KEY_LETTERS, KeySlide.CURSOR, KeySlide.STROKE, KeySlide.HANDWRITING, KeySlide.OFF)),
    T9("中文九键", "key_slide_t9",
        listOf(KeySlide.CORNER, KeySlide.CURSOR, KeySlide.STROKE, KeySlide.KEY_LETTERS, KeySlide.GLIDE, KeySlide.OFF)),
    OTHER_LETTERS("英文及其他语言", "key_slide_other_letters",
        listOf(KeySlide.CORNER, KeySlide.CURSOR, KeySlide.GLIDE, KeySlide.OFF));

    /** 这个键盘上能选的功能（不含「关」）。 */
    val features: List<KeySlide> get() = options.filter { it != KeySlide.OFF }

    /**
     * 两样能不能在这个键盘上同时开（他 12-17 要的冲突表，README key-slide-coexist-1217 第五节）。
     * 不冲突：角标+光标（上下 / 左右）、笔画+手写（打拼音时 / 没打拼音时）、合并键角标+选字母（上下 / 左右）；
     * 角标+笔画、光标+笔画只在打拼音时重叠，那时归笔画（1.16.11 角标+笔画就是这样）。其余都冲突。
     */
    fun compatible(a: KeySlide, b: KeySlide): Boolean {
        if (a == b) return true
        val pair = setOf(a, b)
        return pair in ALWAYS_COMPATIBLE || this == MERGED && pair == setOf(KeySlide.CORNER, KeySlide.KEY_LETTERS)
    }

    /** [current] 里和 [slide] 冲突的那几样（设置页卡片下面写「和谁冲突」，开它时关掉这几样）。 */
    fun conflicts(current: SlideSet, slide: KeySlide): List<KeySlide> =
        if (slide == KeySlide.OFF) current.toList() else features.filter { it in current && !compatible(it, slide) }

    /** 一组选择里每两样都不冲突、都是这个键盘有的。 */
    fun legal(set: SlideSet): Boolean = set.all { it in features } && set.all { a -> set.all { b -> compatible(a, b) } }

    /**
     * 某样关掉后这个键盘一样都不剩时回到哪：角标（合并键是角标+选字母）；[cornerOn] 为 false（「上下滑输入符号」关着，
     * 或三选一是「长按」）时合并键只留选字母、其余是关。
     */
    fun fallback(cornerOn: Boolean): SlideSet = when {
        this == MERGED -> if (cornerOn) setOf(KeySlide.CORNER, KeySlide.KEY_LETTERS) else setOf(KeySlide.KEY_LETTERS)
        cornerOn -> setOf(KeySlide.CORNER)
        else -> emptySet()
    }

    /**
     * 这个键盘开着这一组时，各种手势做什么（设置页卡片下面那块总结，一行一件事）。
     * [cornerOn]：「上下滑输入符号」开着；关着时不输入角标，键上也不画。
     */
    fun describe(set: SlideSet, cornerOn: Boolean = true, longPress: Boolean = false): List<String> {
        // 没勾角标：三选一选了「长按」、上下滑又没给别的功能时和原来选「长按」一样（长按出上角标、下滑出下角标，
        // [forSlideKeyboard]）；其余长按弹出上下两格，「关」照旧滑动不做事。
        val oldLongPress = longPress && set.all { compatible(it, KeySlide.CORNER) }
        val noCorner = when {
            !cornerOn -> "「上下滑输入符号」关着，不输入角标"
            oldLongPress -> "长按出上角标，滑动出下角标"
            else -> "角标长按输入"
        }
        if (set.isEmpty()) return if (cornerOn && oldLongPress) listOf(noCorner)
            else listOf("键上滑动不做事，滑到哪个键松手就按哪个键", noCorner)
        val lines = mutableListOf<String>()
        val nineFlick = this == T9 && KeySlide.KEY_LETTERS in set
        when {
            KeySlide.GLIDE in set -> lines += when (this) {
                T9 -> "一笔划过几个数字键出词，长按出数字"
                OTHER_LETTERS -> "一笔划过字母出英文单词"
                else -> "一笔划过字母出词"
            }
            KeySlide.HANDWRITING in set -> lines += "没打拼音时在键上写字出字，点按照常打字母"
            nineFlick -> lines += "上下左右滑出键上的字母，长按出数字"
        }
        if (KeySlide.CORNER in set) lines += "上下滑出角标"
        if (this == MERGED && KeySlide.KEY_LETTERS in set) lines += "左右滑出左右两个字母"
        if (KeySlide.CURSOR in set) lines += "左右横扫移光标，按住 Shift 横扫是选中"
        if (KeySlide.STROKE in set) lines += "打拼音时在键上划横竖撇点折筛字" +
            (if (KeySlide.CORNER in set) "，这时角标长按" else "")
        if (KeySlide.CORNER !in set) lines += noCorner
        return lines
    }

    companion object {
        private val ALWAYS_COMPATIBLE = setOf(
            setOf(KeySlide.CORNER, KeySlide.CURSOR),
            setOf(KeySlide.CORNER, KeySlide.STROKE),
            setOf(KeySlide.CURSOR, KeySlide.STROKE),
            setOf(KeySlide.STROKE, KeySlide.HANDWRITING),
        )

        /**
         * 屏幕上这一刻显示的是哪类键盘：只有字母主键盘和九键算；数字、符号页、笔画键盘、注音、假名、手写板返回 null。
         * [mainLetterPage] 是不是字母/九键主键盘页（不是数字页、符号页）。
         */
        fun of(profile: InputProfile, asciiMode: Boolean, mainLetterPage: Boolean): SlideKeyboard? =
            of(profile.language, asciiMode, mainLetterPage, LayoutTraits.of(profile.layout))

        fun of(language: InputLanguage, asciiMode: Boolean, mainLetterPage: Boolean, traits: LayoutTraits): SlideKeyboard? {
            if (!mainLetterPage) return null
            if (asciiMode || language != InputLanguage.CHINESE) {
                return if (traits.letterKeys || asciiMode) OTHER_LETTERS else null
            }
            return when {
                traits.tap == TapCode.DIGIT -> T9
                traits.mergedKeys -> MERGED
                traits.letterKeys -> CHINESE_LETTERS
                else -> null
            }
        }
    }
}

/** 四类键盘各自开着的那一组。 */
data class KeySlides(
    val chineseLetters: SlideSet = setOf(KeySlide.CORNER),
    val merged: SlideSet = setOf(KeySlide.CORNER, KeySlide.KEY_LETTERS),
    val t9: SlideSet = setOf(KeySlide.CORNER),
    val otherLetters: SlideSet = setOf(KeySlide.CORNER),
) {
    operator fun get(keyboard: SlideKeyboard): SlideSet = when (keyboard) {
        SlideKeyboard.CHINESE_LETTERS -> chineseLetters
        SlideKeyboard.MERGED -> merged
        SlideKeyboard.T9 -> t9
        SlideKeyboard.OTHER_LETTERS -> otherLetters
    }

    /** 整组换掉（只收这个键盘有的、互不冲突的；不合法的不收）。 */
    fun set(keyboard: SlideKeyboard, slides: SlideSet): KeySlides {
        val clean = slides - KeySlide.OFF
        if (!keyboard.legal(clean)) return this
        return when (keyboard) {
            SlideKeyboard.CHINESE_LETTERS -> copy(chineseLetters = clean)
            SlideKeyboard.MERGED -> copy(merged = clean)
            SlideKeyboard.T9 -> copy(t9 = clean)
            SlideKeyboard.OTHER_LETTERS -> copy(otherLetters = clean)
        }
    }

    /** 开一样：和它冲突的那几样关掉（[SlideKeyboard.conflicts]）；OFF = 全关。这个键盘没有的不收。只改这个键盘。 */
    fun with(keyboard: SlideKeyboard, slide: KeySlide): KeySlides {
        if (slide !in keyboard.options) return this
        if (slide == KeySlide.OFF) return set(keyboard, emptySet())
        val current = this[keyboard]
        return set(keyboard, current - keyboard.conflicts(current, slide).toSet() + slide)
    }

    /** 关一样（可以关到一样不剩 = 关）。 */
    fun without(keyboard: SlideKeyboard, slide: KeySlide): KeySlides = set(keyboard, this[keyboard] - slide)

    /** 设置页点一张卡：开着就关，关着就开（冲突的跟着关）。 */
    fun toggle(keyboard: SlideKeyboard, slide: KeySlide): KeySlides =
        if (slide != KeySlide.OFF && slide in this[keyboard]) without(keyboard, slide) else with(keyboard, slide)

    fun any(slide: KeySlide): Boolean = SlideKeyboard.entries.any { slide in this[it] }

    /** 四个键盘都去掉角标（三选一选「长按」、关「上下滑输入符号」）：合并键的 {角标, 选字母} 变成 {选字母}，只有角标的变成关。 */
    fun withoutCorner(): KeySlides = SlideKeyboard.entries.fold(this) { acc, kb -> acc.set(kb, acc[kb] - KeySlide.CORNER) }

    /**
     * 能加的键盘都加回角标（从「长按」换回「滑动」、打开「上下滑输入符号」）：只加在和已开的都不冲突的键盘上，
     * 开着滑行、手写、九键拂动的键盘不动，不为了加角标关掉别的（12-18）。
     */
    fun withCornerWhereFree(): KeySlides = SlideKeyboard.entries.fold(this) { acc, kb ->
        val current = acc[kb]
        if (KeySlide.CORNER in current || KeySlide.CORNER !in kb.features ||
            current.any { !kb.compatible(it, KeySlide.CORNER) }) acc
        else acc.set(kb, current + KeySlide.CORNER)
    }

    /** 按这些选择算出来的旧开关（设置页读「任一键盘开着」、和存储里的旧键比对时用）。 */
    fun legacy(): LegacySlideFlags = LegacySlideFlags(
        englishGlide = KeySlide.GLIDE in otherLetters,
        chineseGlide = KeySlide.GLIDE in chineseLetters,
        t9Glide = KeySlide.GLIDE in t9,
        t9Flick = KeySlide.KEY_LETTERS in t9,
        mergedLetters = KeySlide.KEY_LETTERS in merged,
        stroke = any(KeySlide.STROKE),
        handwriting = any(KeySlide.HANDWRITING),
        cursor = any(KeySlide.CURSOR),
    )

    companion object {
        /** 记「key_slide_* 已经是能多选的存法」（12-17）。没有它时 key_slide_* 里的是 1.16.12 的单选，读时换算一次。 */
        const val SETS_KEY = "key_slide_sets"

        /**
         * 只开一样的写法（1.16.12 的单选，测试和旧备份用）：合并键的「选字母」在 1.16.12 带着上下滑角标，这里照样带上；
         * 「关」是空。
         */
        fun single(
            chineseLetters: KeySlide = KeySlide.CORNER,
            merged: KeySlide = KeySlide.KEY_LETTERS,
            t9: KeySlide = KeySlide.CORNER,
            otherLetters: KeySlide = KeySlide.CORNER,
        ): KeySlides = KeySlides(
            chineseLetters = setOf(chineseLetters) - KeySlide.OFF,
            merged = if (merged == KeySlide.KEY_LETTERS) setOf(KeySlide.CORNER, KeySlide.KEY_LETTERS) else setOf(merged) - KeySlide.OFF,
            t9 = setOf(t9) - KeySlide.OFF,
            otherLetters = setOf(otherLetters) - KeySlide.OFF,
        )

        /**
         * 1.16.12 存的单选换成能多选的（只做一次，见 [SETS_KEY]）：1.16.12 把整键盘光标、笔画当成占满所有方向，
         * 选了它们的键盘角标被挪去长按；这些人几乎都是从 1.16.11 迁过来的，1.16.11 上角标照样上下滑出（群友 12-17 反馈）。
         * 所以「上下滑输入符号」开着时，光标、笔画都加回角标；合并键「选字母」本来就带角标，照写出来。其余原样。
         */
        fun upgradeSingle(keyboard: SlideKeyboard, stored: KeySlide, cornerOn: Boolean): SlideSet = when (stored) {
            KeySlide.OFF -> emptySet()
            KeySlide.KEY_LETTERS -> if (keyboard == SlideKeyboard.MERGED) setOf(KeySlide.CORNER, KeySlide.KEY_LETTERS) else setOf(stored)
            KeySlide.CURSOR, KeySlide.STROKE -> if (cornerOn) setOf(KeySlide.CORNER, stored) else setOf(stored)
            else -> setOf(stored)
        }

        /**
         * 没存过（1.16.11 及以前升上来）：每个键盘取 1.16.11 在它上面实际起作用的那几样，升级后手感不变。
         * 1.16.11：整个键盘移光标开着时滑行、手写、拂动、左右选字母、笔画都让位，但角标照样上下滑出（光标只认横向）；
         * 笔画只在打拼音时接手，平时角标照样上下滑出；手写只在没打拼音时起笔，和笔画能一起开。
         */
        fun migrate(flags: LegacySlideFlags, cornerOn: Boolean): KeySlides {
            val corner = if (cornerOn) setOf(KeySlide.CORNER) else emptySet()
            val cursor = corner + KeySlide.CURSOR
            val stroke = corner + KeySlide.STROKE
            return KeySlides(
                chineseLetters = when {
                    flags.cursor -> cursor
                    flags.chineseGlide -> setOf(KeySlide.GLIDE)
                    flags.handwriting -> if (flags.stroke) setOf(KeySlide.HANDWRITING, KeySlide.STROKE) else setOf(KeySlide.HANDWRITING)
                    flags.stroke -> stroke
                    else -> corner
                },
                merged = when {
                    flags.cursor -> cursor
                    flags.mergedLetters -> corner + KeySlide.KEY_LETTERS
                    flags.stroke -> stroke
                    else -> corner
                },
                t9 = when {
                    flags.cursor -> cursor
                    flags.t9Glide -> setOf(KeySlide.GLIDE)
                    flags.t9Flick -> setOf(KeySlide.KEY_LETTERS)
                    flags.stroke -> stroke
                    else -> corner
                },
                otherLetters = when {
                    flags.cursor -> cursor
                    flags.englishGlide -> setOf(KeySlide.GLIDE)
                    else -> corner
                },
            )
        }

        /**
         * 存着的选择和旧键对不上：说明有地方只改了旧键（旧版本、恢复的旧备份）。新打开的那个说了算，只改它能管到的键盘：
         * 新关掉的从正在用它的键盘里拿掉（一样不剩就回 [SlideKeyboard.fallback]）；新打开的加进能用它的键盘（冲突的跟着关）。
         */
        fun reconcile(stored: KeySlides, flags: LegacySlideFlags, cornerOn: Boolean): KeySlides {
            val written = stored.legacy()
            if (written == flags) return stored
            var next = stored
            fun turnedOn(now: Boolean, before: Boolean) = now && !before
            fun turnedOff(now: Boolean, before: Boolean) = !now && before
            fun drop(kb: SlideKeyboard, slide: KeySlide) {
                if (slide !in next[kb]) return
                val left = next[kb] - slide
                next = next.set(kb, if (left.isEmpty()) kb.fallback(cornerOn) else left)
            }
            if (turnedOff(flags.chineseGlide, written.chineseGlide)) drop(SlideKeyboard.CHINESE_LETTERS, KeySlide.GLIDE)
            if (turnedOff(flags.t9Glide, written.t9Glide)) drop(SlideKeyboard.T9, KeySlide.GLIDE)
            if (turnedOff(flags.englishGlide, written.englishGlide)) drop(SlideKeyboard.OTHER_LETTERS, KeySlide.GLIDE)
            if (turnedOff(flags.mergedLetters, written.mergedLetters)) drop(SlideKeyboard.MERGED, KeySlide.KEY_LETTERS)
            if (turnedOff(flags.t9Flick, written.t9Flick)) drop(SlideKeyboard.T9, KeySlide.KEY_LETTERS)
            if (turnedOff(flags.stroke, written.stroke)) SlideKeyboard.entries.forEach { drop(it, KeySlide.STROKE) }
            if (turnedOff(flags.handwriting, written.handwriting)) SlideKeyboard.entries.forEach { drop(it, KeySlide.HANDWRITING) }
            if (turnedOff(flags.cursor, written.cursor)) SlideKeyboard.entries.forEach { drop(it, KeySlide.CURSOR) }
            if (turnedOn(flags.chineseGlide, written.chineseGlide)) next = next.with(SlideKeyboard.CHINESE_LETTERS, KeySlide.GLIDE)
            if (turnedOn(flags.englishGlide, written.englishGlide)) next = next.with(SlideKeyboard.OTHER_LETTERS, KeySlide.GLIDE)
            if (turnedOn(flags.t9Glide, written.t9Glide)) next = next.with(SlideKeyboard.T9, KeySlide.GLIDE)
            if (turnedOn(flags.t9Flick, written.t9Flick)) next = next.with(SlideKeyboard.T9, KeySlide.KEY_LETTERS)
            if (turnedOn(flags.mergedLetters, written.mergedLetters)) next = next.with(SlideKeyboard.MERGED, KeySlide.KEY_LETTERS)
            if (turnedOn(flags.handwriting, written.handwriting)) {
                next = next.with(SlideKeyboard.CHINESE_LETTERS, KeySlide.HANDWRITING).with(SlideKeyboard.MERGED, KeySlide.HANDWRITING)
            }
            if (turnedOn(flags.stroke, written.stroke)) {
                listOf(SlideKeyboard.CHINESE_LETTERS, SlideKeyboard.MERGED, SlideKeyboard.T9).forEach { next = next.with(it, KeySlide.STROKE) }
            }
            if (turnedOn(flags.cursor, written.cursor)) SlideKeyboard.entries.forEach { next = next.with(it, KeySlide.CURSOR) }
            return next
        }
    }
}

/** 旧开关里和键上滑动有关的那几个（「任一键盘开着」的意思）。 */
data class LegacySlideFlags(
    val englishGlide: Boolean,
    val chineseGlide: Boolean,
    val t9Glide: Boolean,
    val t9Flick: Boolean,
    val mergedLetters: Boolean,
    val stroke: Boolean,
    val handwriting: Boolean,
    val cursor: Boolean,
)

internal val KeyboardInputPreferences.legacySlideFlags: LegacySlideFlags get() = LegacySlideFlags(
    englishGlide = glideTyping,
    chineseGlide = chineseGlideTyping,
    t9Glide = t9GlideTyping,
    t9Flick = t9FlickLetters,
    mergedLetters = fourteenLetterSwipe,
    stroke = strokeAssistSlide,
    handwriting = keyboardHandwriting,
    cursor = cursorGesture == CursorGestureMode.KEYBOARD,
)

/**
 * 角标卡和「角标与长按」对齐（他 12-18：只剩一份设置）：「上下滑输入符号」关着，或 [KeyboardInputPreferences.symbolInputMode]
 * 是 LONG_PRESS（三选一选了「长按」、旧版本或旧备份存的），四个键盘都去掉角标。symbolInputMode 不照角标卡改：
 * 选「滑动」时把角标卡都取消，三选一还是滑动，没勾的键盘照 1.16.12 长按弹出两格、「关」的滑动不做事（12-18 协调：手感不变）。
 * 所以要加角标的地方（勾角标卡、换回滑动、打开总开关）先把 symbolInputMode 写成 SWIPE_UP 再调这里，否则会被当成「长按」去掉。
 */
internal fun KeyboardInputPreferences.settleCorners(): KeyboardInputPreferences {
    val slides = if (!cornerSymbolInput || symbolInputMode == SymbolInputMode.LONG_PRESS) keySlides.withoutCorner() else keySlides
    return if (slides == keySlides) this else copy(keySlides = slides)
}

/** 有没有键盘照上下滑输入角标（总开关开着、三选一不是「长按」）：某样关掉一样不剩时回不回角标（[SlideKeyboard.fallback]）。 */
internal val KeyboardInputPreferences.cornerSlidesOn: Boolean
    get() = cornerSymbolInput && symbolInputMode != SymbolInputMode.LONG_PRESS

/** 把旧开关写成和 [KeyboardInputPreferences.keySlides] 一致（存盘、设置页读「任一键盘开着」时用）；角标先按 [settleCorners] 对齐。 */
internal fun KeyboardInputPreferences.withLegacyFromSlides(): KeyboardInputPreferences {
    val settled = settleCorners()
    if (settled !== this) return settled.withLegacyFromSlides()
    val l = keySlides.legacy()
    // 长按空格移光标（cursorGesture=SPACE）和某个键盘开「移动光标」（KEYBOARD）共用一个枚举：转成 KEYBOARD 时把空格那一项记在
    // spaceHold 里，没开移动光标的键盘照旧长按空格移光标（[forSlideKeyboard] 的 keepCursorSpace）。
    val hold = if (l.cursor && cursorGesture == CursorGestureMode.SPACE) SpaceHoldAction.CURSOR else spaceHold
    return copy(
        spaceHold = hold,
        glideTyping = l.englishGlide,
        chineseGlideTyping = l.chineseGlide,
        t9GlideTyping = l.t9Glide,
        t9FlickLetters = l.t9Flick,
        fourteenLetterSwipe = l.mergedLetters,
        strokeAssistSlide = l.stroke,
        keyboardHandwriting = l.handwriting,
        cursorGesture = when {
            l.cursor -> CursorGestureMode.KEYBOARD
            cursorGesture == CursorGestureMode.KEYBOARD -> if (hold == SpaceHoldAction.CURSOR) CursorGestureMode.SPACE else CursorGestureMode.NONE
            else -> cursorGesture
        },
        keySlideMode = null,
    )
}

/** 设置页、新手页：给某类键盘开一样（冲突的跟着关；OFF = 全关），旧开关跟着写好。 */
fun KeyboardInputPreferences.withKeySlide(keyboard: SlideKeyboard, slide: KeySlide): KeyboardInputPreferences =
    withSlides(keySlides.with(keyboard, slide))

/** 设置页点一张图例卡：开着就关、关着就开（[KeySlides.toggle]）。勾上角标 = 这个键盘角标改回上下滑，三选一跟着变（12-18）。 */
fun KeyboardInputPreferences.toggleKeySlideCard(keyboard: SlideKeyboard, slide: KeySlide): KeyboardInputPreferences =
    withSlides(keySlides.toggle(keyboard, slide))

/** 换成 [next]：比原来多勾了角标就不再是「长按」（[settleCorners] 不会把它去掉）；「上下滑输入符号」关着时勾不上。 */
private fun KeyboardInputPreferences.withSlides(next: KeySlides): KeyboardInputPreferences {
    val cornerAdded = SlideKeyboard.entries.any { KeySlide.CORNER in next[it] && KeySlide.CORNER !in keySlides[it] }
    return copy(keySlides = next, symbolInputMode = if (cornerAdded) SymbolInputMode.SWIPE_UP else symbolInputMode)
        .withLegacyFromSlides()
}

/**
 * 「角标与长按」三选一（12-18 起写进角标卡）：[longPress] = 四个键盘都去掉角标；换回滑动 = 能加的键盘都加回角标
 * （[KeySlides.withCornerWhereFree]），已经有键盘勾着角标时不动角标卡。「上下滑输入符号」关着时只记方式，不加角标。
 */
fun KeyboardInputPreferences.withCornerLongPress(longPress: Boolean): KeyboardInputPreferences = when {
    longPress -> copy(symbolInputMode = SymbolInputMode.LONG_PRESS).withLegacyFromSlides()
    // 本来就是滑动（含角标卡都取消了的）：不动角标卡，「关」的键盘不被加回角标。
    !cornerSymbolInput || symbolInputMode != SymbolInputMode.LONG_PRESS || keySlides.any(KeySlide.CORNER) ->
        copy(symbolInputMode = SymbolInputMode.SWIPE_UP).withLegacyFromSlides()
    else -> copy(keySlides = keySlides.withCornerWhereFree(), symbolInputMode = SymbolInputMode.SWIPE_UP).withLegacyFromSlides()
}

/** 「上下滑输入符号」总开关：关 = 四个键盘都去掉角标（键上照旧不画）；开 = 能加的键盘都加回角标，方式回到滑动。 */
fun KeyboardInputPreferences.withCornerSymbolInput(on: Boolean): KeyboardInputPreferences = when {
    on == cornerSymbolInput -> this
    on -> copy(cornerSymbolInput = true, keySlides = keySlides.withCornerWhereFree(), symbolInputMode = SymbolInputMode.SWIPE_UP)
        .withLegacyFromSlides()
    else -> copy(cornerSymbolInput = false).withLegacyFromSlides()
}

/**
 * 别处的单项开关（「九键拂动」「中文滑行」「笔画筛选」「键盘面板滑动光标」……）：开 = 这个键盘加上它（冲突的关掉）；
 * 关 = 从这个键盘拿掉，一样不剩时回 [SlideKeyboard.fallback]。只改 [keyboard] 这一类。
 */
fun KeyboardInputPreferences.toggleKeySlide(keyboard: SlideKeyboard, slide: KeySlide, on: Boolean): KeyboardInputPreferences {
    if (on) return withKeySlide(keyboard, slide)
    val current = keySlides[keyboard]
    if (slide !in current) return this
    val left = current - slide
    return copy(keySlides = keySlides.set(keyboard, if (left.isEmpty()) keyboard.fallback(cornerSlidesOn) else left))
        .withLegacyFromSlides()
}

/**
 * 键盘上用的那一份：只留 [keyboard] 这类键盘开着的那几样，其余滑动开关全关。没开角标的键盘角标改为长按弹出
 * （[KeyboardInputPreferences.cornersOnLongPress]）；开着角标又开着笔画时，打拼音那一笔由外层笔画手势先接走，
 * 平时照样上下滑出角标，长按另给上下两格（KeyButton 的 strokeKeepsCorners，不读在不在组词）；开着角标又开着光标时上下滑归角标、左右横扫归光标（KeyboardView 的
 * keyboardSwipeCursor 只认横向）。null（数字、符号页、注音、假名……）时所有键上滑动功能都关，角标照存着的方式。
 * 按键代码只读这一份，所以换键盘自动换规则，键盘之间不会互相锁。
 */
fun KeyboardInputPreferences.forSlideKeyboard(keyboard: SlideKeyboard?): KeyboardInputPreferences {
    val slides = keyboard?.let { keySlides[it] }
    fun on(slide: KeySlide) = slides != null && slide in slides
    val keepCursorSpace = if (cursorGesture == CursorGestureMode.KEYBOARD)
        (if (spaceHold == SpaceHoldAction.CURSOR) CursorGestureMode.SPACE else CursorGestureMode.NONE) else cursorGesture
    // 全关而角标也关着（「上下滑输入符号」关的老用户）：没有角标要挪去长按。当成长按会把打字键算作滑动被接管
    // （KeyButton 的 nonCornerSlide）：「滑到哪个键就按哪个键」（他 11-14）没了，给字母设的上下滑动作（撤销、复制）
    // 也被收进长按，和 1.16.11 不一样（12-15 设置页线程查出，ceb9c64 起）。
    // 12-18 起角标方式写进角标卡（settleCorners）。没勾角标、但上下滑也没给别的功能（只开着光标、笔画、合并键选字母，或「关」）：
    // - 三选一选了「长按」（symbolInputMode=LONG_PRESS，四个键盘都不勾角标）：照原来 LONG_PRESS 的路走，长按出上角标、下滑出下角标
    //   （他 12-15「旧用户迁移后手感不变」）；symbolInputMode 本来就是 LONG_PRESS，不用改；
    // - 「上下滑输入符号」关着：照关之前那样当作角标还在，打字键不因为关了总开关就被算作「滑动被接管」；
    // - 选的是滑动：照 1.16.12 改长按弹出两格，「关」的滑动不做事。
    // 开着滑行、手写、九键拂动这些占上下滑的键盘照旧 cornersOnLongPress：长按弹出上下两格。
    val verticalFree = keyboard != null && slides != null && slides.all { keyboard.compatible(it, KeySlide.CORNER) }
    val holdCorners = verticalFree && (!cornerSymbolInput || symbolInputMode == SymbolInputMode.LONG_PRESS)
    val cornerOwns = slides == null || KeySlide.CORNER in slides || holdCorners
    return copy(
        glideTyping = on(KeySlide.GLIDE) && keyboard == SlideKeyboard.OTHER_LETTERS,
        chineseGlideTyping = on(KeySlide.GLIDE) && keyboard == SlideKeyboard.CHINESE_LETTERS,
        t9GlideTyping = on(KeySlide.GLIDE) && keyboard == SlideKeyboard.T9,
        t9FlickLetters = on(KeySlide.KEY_LETTERS) && keyboard == SlideKeyboard.T9,
        fourteenLetterSwipe = on(KeySlide.KEY_LETTERS) && keyboard == SlideKeyboard.MERGED,
        strokeAssistSlide = on(KeySlide.STROKE),
        keyboardHandwriting = on(KeySlide.HANDWRITING),
        cursorGesture = if (on(KeySlide.CURSOR)) CursorGestureMode.KEYBOARD else keepCursorSpace,
        cornersOnLongPress = !cornerOwns,
        keySlideMode = null,
    )
}
