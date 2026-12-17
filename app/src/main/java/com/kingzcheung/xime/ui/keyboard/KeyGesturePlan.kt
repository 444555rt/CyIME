package com.kingzcheung.xime.ui.keyboard

import com.kingzcheung.xime.keyboard.GestureAction
import com.kingzcheung.xime.settings.FourteenKeySymbols
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.settings.QwertySwipeSymbols

/**
 * 一个键按下、上滑、下滑、长按各出什么（他 12-18：看任意一个设置页就能准确预测）。
 *
 * 键盘执行和设置页的图都从这里来：
 * - [keySwipeRoute] 是 KeyButton 定「上下滑归谁、角标用哪种方式」的那一步，键盘和这里调同一个函数；
 * - [planKeyGestures] 在它上面按键上的角标、气泡、拂动字母算出四个结果，设置页每张卡照它画四行。
 * KeyGesturePlanGateTest 在真键盘上逐个组合按、滑、长按，和这里算的一一比对，对不上就不过。
 *
 * 方向（读代码容易读反，12-18 平板实测为准）：键面右上是上方角标、左下是下方角标；没开「反转上下滑方向」时
 * 下滑出上方角标、上滑出下方角标（[withSymbolSwipeDirection] 在没反转时对调）。26 键 w 上方是 2、下方是 @，
 * 所以下滑出 2、上滑出 @。设置页的示例键一律取真键的角标（[keyGestureSample]），不再用编出来的「a / @ / 1」。
 */
sealed interface KeyOutcome {
    /** 什么都不出。 */
    data object None : KeyOutcome
    /** 上屏这个字（按满长按时立刻上屏也是它）。 */
    data class Commit(val text: String) : KeyOutcome
    /** 长按弹出一排，[default] 是不挪手松开出的那一个。 */
    data class Popup(val items: List<String>, val default: String) : KeyOutcome
    /** 这一下交给别的功能（滑行、手写、笔画、滑到哪个键就按哪个键）。 */
    data class Feature(val name: String) : KeyOutcome
}

/** 设置页一行写的字：没有写「无」（滑到别的键松手按那个键也是「无」，这个方向没绑角标），弹一排写「弹出 X Y」。 */
fun KeyOutcome.label(): String = when (this) {
    KeyOutcome.None -> "无"
    is KeyOutcome.Feature -> if (name == SLIDE_TAP) "无" else name
    is KeyOutcome.Commit -> text
    is KeyOutcome.Popup -> "弹出 " + items.joinToString(" ")
}

data class KeyGesturePlan(
    val tap: KeyOutcome,
    val up: KeyOutcome,
    val down: KeyOutcome,
    val longPress: KeyOutcome,
    /** 左右滑（合并键选字母、九键拂动）；没有时 null，设置页不画这一行。 */
    val left: KeyOutcome? = null,
    val right: KeyOutcome? = null,
    /** 键面上画着的上方、下方角标（不画时 null）。 */
    val drawnUpper: String? = null,
    val drawnLower: String? = null,
)

/**
 * 设置页拿来举例的那个真键。[upper]/[lower] 是上屏的字（和键面上画的一样），[bubble] 是这个键的字母气泡
 * （开「滑动＋字母气泡」或滑行时长按弹的那一排，第一个是默认），[flick] 是九键拂动左、上、右、下四个方向的字母。
 */
data class KeyGestureSample(
    val label: String,
    val tap: String,
    val upper: String?,
    val lower: String?,
    val bubble: List<String> = emptyList(),
    val bubbleDefault: String? = null,
    val flick: List<String?> = emptyList(),
    val pair: Pair<String, String>? = null,
)

/**
 * KeyButton 定上下滑归谁的那一步（键盘和设置页同用）。
 * [letterGlide]：26 键字母滑行或键盘手写接管拖动；[t9Glide]：九键滑行；[flick]：九键拂动；[strokeOn]：这个键盘开着笔画；
 * [cornersOnLongPress]：键盘上用的那份里这个键盘的角标挪去长按（[forSlideKeyboard]）。
 */
internal data class KeySwipeRoute(
    /** 上下滑不归角标（滑行、手写、拂动、没勾角标）。 */
    val nonCornerSlide: Boolean,
    /** 角标实际用的方式：上下滑被占时一律长按。 */
    val mode: SymbolInputMode,
    /** 角标 + 笔画：上下滑照旧出角标，长按另给上下两格。 */
    val strokeKeepsCorners: Boolean,
    /** 笔画接管拖动（没勾角标的键盘开着笔画）。 */
    val strokeSlideOwnsDrag: Boolean,
)

internal fun keySwipeRoute(
    letterGlide: Boolean,
    t9Glide: Boolean,
    flick: Boolean,
    strokeOn: Boolean,
    cornersOnLongPress: Boolean,
    isTypingKey: Boolean,
    symbolInputMode: SymbolInputMode,
): KeySwipeRoute {
    val strokeKeepsCorners = strokeOn && !cornersOnLongPress
    val strokeSlideOwnsDrag = strokeOn && cornersOnLongPress
    val nonCornerSlide = letterGlide || t9Glide || flick || strokeSlideOwnsDrag || cornersOnLongPress && isTypingKey
    val mode = if (nonCornerSlide && !t9Glide) SymbolInputMode.LONG_PRESS else symbolInputMode
    return KeySwipeRoute(nonCornerSlide, mode, strokeKeepsCorners, strokeSlideOwnsDrag)
}

/** [feature] 名字：设置页「上滑 → 滑行」这一类写什么。 */
private fun SlideSet.verticalFeature(keyboard: SlideKeyboard, composing: Boolean): String? = when {
    KeySlide.GLIDE in this -> KeySlide.GLIDE.label
    KeySlide.HANDWRITING in this && !composing -> KeySlide.HANDWRITING.label
    keyboard == SlideKeyboard.T9 && KeySlide.KEY_LETTERS in this -> null
    else -> null
}

/**
 * 存着的设置（设置页那份）下，[keyboard] 上的 [key] 四个手势各出什么。[composing]：正在打拼音（笔画只在这时接手）。
 * 和 KeyButton 同一套判断（[keySwipeRoute] → 角标方式 → 方向对调），只看普通打字键：自定义按键动作、外语变音键、
 * 空格两侧的标点不在这里。
 */
fun KeyboardInputPreferences.planKeyGestures(
    keyboard: SlideKeyboard,
    key: KeyGestureSample,
    composing: Boolean = false,
): KeyGesturePlan {
    val kp = forSlideKeyboard(keyboard)
    val slides = keySlides[keyboard]
    val english = keyboard == SlideKeyboard.OTHER_LETTERS
    val t9 = keyboard == SlideKeyboard.T9
    val singleLetter = !t9 && key.pair == null
    // KeyboardLayout 的 LocalLetterGlide：这个键盘开着滑行或键盘手写（字母键都打开长按气泡）；单个字母键的拖动才归它。
    val localLetterGlide = !t9 && (english && kp.glideTyping || keyboard == SlideKeyboard.CHINESE_LETTERS && kp.chineseGlideTyping ||
        !english && kp.keyboardHandwriting)
    val letterGlide = singleLetter && localLetterGlide
    val t9Glide = t9 && kp.t9GlideTyping
    val flick = t9 && kp.t9FlickLettersActive && key.flick.isNotEmpty()
    val mergedLetters = keyboard == SlideKeyboard.MERGED && kp.fourteenLetterSwipeActive && key.pair != null
    val strokeOn = kp.strokeAssistSlideActive && !english && !mergedLetters
    val route = keySwipeRoute(letterGlide, t9Glide, flick, strokeOn, kp.cornersOnLongPress, true, kp.symbolInputMode)
    val corners = kp.cornerSymbolInput
    val upper = key.upper?.takeIf { it.isNotBlank() }
    val lower = key.lower?.takeIf { it.isNotBlank() }
    val tap = KeyOutcome.Commit(key.tap)
    val pairLeft = if (mergedLetters) key.pair?.first?.let { KeyOutcome.Commit(it) } else null
    val pairRight = if (mergedLetters) key.pair?.second?.let { KeyOutcome.Commit(it) } else null
    // 打拼音时笔画在外层先接走所有方向的短划（KeyboardView 的 strokeSlideOn），角标只剩长按。
    val strokeTakes = composing && strokeOn
    val feature = slides.verticalFeature(keyboard, composing)
    // 字母气泡：开「滑动＋字母气泡」或这个键盘开着滑行（26 键滑行时 LocalLetterGlide 也打开气泡；九键滑行另有一排）。
    val bubbleShown = key.bubble.isNotEmpty() && (kp.letterLongPressMenu || localLetterGlide || t9Glide)
    val bubble = if (bubbleShown) key.bubble else emptyList()
    val bubbleDefault = key.bubbleDefault ?: bubble.firstOrNull()
    // 「无」不吞按键（KeyButton 的 slideTaps，12-18）：没有动作的上下方向滑出键松手按手指下的键。
    // 合并键开着左右选字母时整个键走自由方向（freeDirection），不走「滑到哪个键」。
    val slideTaps = !flick && !mergedLetters && !localLetterGlide && !kp.t9GlideTyping &&
        (kp.vacantSlideTaps || !corners && !route.nonCornerSlide && kp.cursorGesture != CursorGestureMode.KEYBOARD)
    fun KeyOutcome.orSlideTap(): KeyOutcome = if (slideTaps && this == KeyOutcome.None) KeyOutcome.Feature(SLIDE_TAP) else this
    fun KeyGesturePlan.withSlideTaps(): KeyGesturePlan = copy(up = up.orSlideTap(), down = down.orSlideTap())

    if (flick) {
        val (left, up, right, down) = (key.flick + List(4) { null }).take(4)
        val menu = listOfNotNull(upper, lower?.takeIf { it != upper })
        // 只有数字一个时：「长按输入」按满立刻出，否则弹一格松手出（KeyButton 的 flickLongPressNow）。
        val longPress = when {
            menu.isEmpty() -> KeyOutcome.None
            menu.size == 1 && kp.symbolInputMode == SymbolInputMode.LONG_PRESS -> KeyOutcome.Commit(menu.single())
            else -> KeyOutcome.Popup(menu, menu.first())
        }
        // 拂动的方向固定对应字母，不跟「反转上下滑方向」走。
        return KeyGesturePlan(tap,
            up = up?.let { KeyOutcome.Commit(it) } ?: KeyOutcome.None,
            down = down?.let { KeyOutcome.Commit(it) } ?: KeyOutcome.None,
            longPress = longPress,
            left = left?.let { KeyOutcome.Commit(it) }, right = right?.let { KeyOutcome.Commit(it) },
            drawnUpper = upper, drawnLower = lower)
    }

    if (route.nonCornerSlide) {
        val swipe = when {
            strokeTakes -> KeyOutcome.Feature(KeySlide.STROKE.label)
            feature != null -> KeyOutcome.Feature(feature)
            else -> KeyOutcome.None
        }
        val menuCorners = if (corners) listOfNotNull(upper, lower?.takeIf { it != upper }) else emptyList()
        val longPress = when {
            t9Glide && bubble.isNotEmpty() -> {
                val items = (bubble + menuCorners).distinct()
                KeyOutcome.Popup(items, bubbleDefault ?: items.first())
            }
            menuCorners.isNotEmpty() -> {
                val items = (menuCorners + bubble).distinct()
                if (items.size == 1) KeyOutcome.Commit(items.single()) else KeyOutcome.Popup(items, menuCorners.first())
            }
            bubble.isNotEmpty() -> KeyOutcome.Popup(bubble, bubbleDefault ?: bubble.first())
            else -> KeyOutcome.None
        }
        return KeyGesturePlan(tap, swipe, swipe, longPress, pairLeft, pairRight,
            drawnUpper = upper.takeIf { corners }, drawnLower = lower.takeIf { corners }).withSlideTaps()
    }

    if (!corners) {
        // 「输入角标」关着：上下滑、长按都不出角标；滑到哪个键松手就按哪个键（KeyButton 的 slideTaps）。
        // 合并键开着左右选字母时键上有左右手势，不走「滑到哪个键」。
        val longPress = if (bubble.isNotEmpty()) KeyOutcome.Popup(bubble, bubbleDefault ?: bubble.first()) else KeyOutcome.None
        return KeyGesturePlan(tap, KeyOutcome.None, KeyOutcome.None, longPress, pairLeft, pairRight).withSlideTaps()
    }

    // 上下滑归角标：上方角标走「下滑」那一格（没反转时），下方角标走「上滑」那一格。
    val longPressInput = route.mode == SymbolInputMode.LONG_PRESS
    var topSlot: KeyOutcome = upper?.let { KeyOutcome.Commit(it) } ?: KeyOutcome.None
    val bottomSlot: KeyOutcome = lower?.let { KeyOutcome.Commit(it) } ?: KeyOutcome.None
    var longPress: KeyOutcome = KeyOutcome.None
    if (longPressInput && upper != null) {
        longPress = KeyOutcome.Commit(upper)
        topSlot = KeyOutcome.None
    } else if (!longPressInput && bubble.isNotEmpty()) {
        longPress = KeyOutcome.Popup((bubble + listOfNotNull(upper, lower)).distinct(), bubbleDefault ?: bubble.first())
    } else if (bubble.isNotEmpty()) {
        longPress = KeyOutcome.Popup(bubble, bubbleDefault ?: bubble.first())
    }
    if (route.strokeKeepsCorners && longPress == KeyOutcome.None) {
        val items = listOfNotNull(upper, lower?.takeIf { it != upper })
        longPress = when (items.size) {
            0 -> KeyOutcome.None
            1 -> KeyOutcome.Commit(items.single())
            else -> KeyOutcome.Popup(items, items.first())
        }
    }
    val up = if (strokeTakes) KeyOutcome.Feature(KeySlide.STROKE.label) else if (reverseSymbolSwipe) topSlot else bottomSlot
    val down = if (strokeTakes) KeyOutcome.Feature(KeySlide.STROKE.label) else if (reverseSymbolSwipe) bottomSlot else topSlot
    return KeyGesturePlan(tap, up, down, longPress, pairLeft, pairRight, drawnUpper = upper, drawnLower = lower).withSlideTaps()
}

/** 这个方向没有动作、滑出键松手按手指下的键（设置页写「无」）。 */
const val SLIDE_TAP = "按松手处的键"

/**
 * 设置页举例用的真键（他 12-18：26 键 w、九键 2、14 键 qw）。角标取键盘现在用的那一套（含自定义）；
 * 读不到（配置还没载入）时用预设。
 */
fun keyGestureSample(keyboard: SlideKeyboard): KeyGestureSample = when (keyboard) {
    SlideKeyboard.CHINESE_LETTERS, SlideKeyboard.OTHER_LETTERS -> {
        val ascii = keyboard == SlideKeyboard.OTHER_LETTERS
        val gesture = runCatching { KeysConfigHelper.getKeyGesture("w", ascii) }.getOrNull()
        val upper = runCatching { symbolInputValue(KeysConfigHelper.getSwipeUpCommitValue("w", ascii),
            KeysConfigHelper.getSwipeUpAction("w", ascii)) }.getOrNull()
            ?: QwertySwipeSymbols.up(ascii)["w"]
        val lower = gesture?.swipeDown?.let { symbolInputValue(it.value.ifEmpty { it.label }, it.action) }
            ?: QwertySwipeSymbols.down(ascii)["w"]
        val bubble = gesture?.longPress?.values?.map { it.label }?.filter { it.isNotEmpty() }.orEmpty()
            .ifEmpty { listOf("w", "W") }
        KeyGestureSample("w", "w", upper, lower, bubble, bubbleDefault = "w")
    }
    SlideKeyboard.MERGED -> {
        val gesture = runCatching { KeysConfigHelper.getKeyGesture("qw", false) }.getOrNull()
            ?.takeIf { it.swipeUp != null || it.swipeDown != null }
        val upper = gesture?.swipeUp?.let { symbolInputValue(it.value.ifEmpty { it.label }, it.action) } ?: FourteenKeySymbols.up["qw"]
        val lower = gesture?.swipeDown?.let { symbolInputValue(it.value.ifEmpty { it.label }, it.action) } ?: FourteenKeySymbols.down["qw"]
        KeyGestureSample("qw", "q", upper, lower, listOf("q", "w", "Q", "W"), bubbleDefault = "q", pair = "q" to "w")
    }
    SlideKeyboard.T9 -> {
        val gesture = runCatching { KeysConfigHelper.getT9KeyGesture("2") }.getOrNull()
        val upper = gesture?.swipeUp?.let { symbolInputValue(it.value.ifEmpty { it.label }, it.action ?: GestureAction.COMMIT) } ?: "2"
        val lower = gesture?.swipeDown?.let { symbolInputValue(it.value.ifEmpty { it.label }, it.action) }
        KeyGestureSample("ABC", "2", upper, lower, t9LongPressMenu(listOf("a", "b", "c"), "2"), bubbleDefault = "2",
            flick = listOf("A", "B", "C", null))
    }
}

/** 门禁测试用：每个打字键把最后挂上的手势报出来（键名、手势）。平时为 null。 */
internal val LocalKeyActionsProbe = androidx.compose.runtime.staticCompositionLocalOf<((String, KeyGestureActions) -> Unit)?> { null }
