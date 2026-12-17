package com.kingzcheung.xime.ui.keyboard

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import com.kingzcheung.xime.viewmodel.KeyboardViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.annotation.Config

/**
 * 门禁（他 12-18「看任意一个设置页就能准确预测按下、上滑、下滑、长按分别出什么」）：
 * 设置页四行字都从 [planKeyGestures] 来；这里在真键盘上（同 KeyboardView 那样先 [forSlideKeyboard]）把同一个键实际挂的手势
 * 拿出来（[LocalKeyActionsProbe]）逐个触发，和 [planKeyGestures] 算的比：每个键盘 × 能选的每一组键上滑动 × 角标方式 ×
 * 反转 × 总开关。上下滑交给滑行、手写、笔画的，键上不挂（外层接走），这里算「不出字」。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h800dp-xhdpi")
class KeyGesturePlanGateTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val typed = mutableListOf<String>()
    private val probed = mutableMapOf<String, KeyGestureActions>()
    private var prefs by mutableStateOf(KeyboardInputPreferences())
    private var schema by mutableStateOf("rime_ice")
    private var ascii by mutableStateOf(false)
    /** 键盘手写开着时 KeyboardView 给字母键挂的笔（测试里笔迹不用，只要它在：字母键才算被手写接管）。 */
    private var ink by mutableStateOf<KeyboardInk?>(null)
    private val pen by lazy { KeyboardInk(HandwritingInputSession(kotlinx.coroutines.MainScope(), { 500L }, { emptyList() }, {}, {}, {}), canStart = { true }, inkColor = Color.Black) }

    private fun app() = ApplicationProvider.getApplicationContext<Application>().also { app ->
        KeysConfigHelper.loadConfig(app)
        com.kingzcheung.xime.ui.theme.KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
    }

    @After fun reset() {
        KeysConfigHelper.setActiveKeyboardSchema("")
    }

    private fun showLetters() {
        val vm = KeyboardViewModel(app())
        rule.setContent {
            CompositionLocalProvider(LocalKeyboardExplicitWidth provides true, LocalKeyboardInputPreferences provides prefs,
                LocalKeyActionsProbe provides { key, actions -> probed[key] = actions }, LocalKeyboardInk provides ink) {
                MaterialTheme {
                    Box(Modifier.requiredSize(400.dp, 260.dp)) {
                        KeyboardLayout({ typed += it }, vm, KeyboardCallbacks(onKeyPress = { _, _ -> }, onCandidateSelect = {},
                            onCommitText = { typed += it },
                            glide = GlideCallbacks(onGlideWord = { _, _ -> }, onGlideCode = { _, _, _ -> })),
                            KeyboardUiState(currentSchemaId = schema), ascii, Modifier.requiredSize(400.dp, 260.dp))
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun showNine() {
        app()
        val controller = mock<T9InputController> { on { leftPanelState } doReturn T9InputController.LeftPanelState.IDLE }
        val callbacks = KeyboardCallbacks(onKeyPress = { _, _ -> }, onCandidateSelect = {},
            onCommitText = { typed += it }, inputAdmissionTicket = { 1L })
        rule.setContent {
            CompositionLocalProvider(LocalKeyboardInputPreferences provides prefs,
                LocalKeyActionsProbe provides { key, actions -> probed[key] = actions }) {
                Column(Modifier.width(380.dp)) {
                    T9KeyboardLayout({ typed += it }, callbacks, KeyboardUiState(currentSchemaId = "t9_pinyin"),
                        controller, Color.DarkGray, Color.White, Color.Gray, modifier = Modifier.height(250.dp))
                }
            }
        }
        rule.waitForIdle()
    }

    /** 存着的一份（设置页那份）：照设置页改法写好再交给键盘。 */
    private fun stored(keyboard: SlideKeyboard, set: SlideSet, mode: SymbolInputMode, bubble: Boolean, reverse: Boolean,
        corners: Boolean): KeyboardInputPreferences = KeyboardInputPreferences(
            keySlides = KeySlides().set(keyboard, set), symbolInputMode = mode, letterLongPressMenu = bubble,
            reverseSymbolSwipe = reverse, cornerSymbolInput = corners).withLegacyFromSlides()

    /** 键盘这一刻挂着的手势触发一遍，换成和 [KeyGesturePlan] 一样的写法。 */
    private fun observe(actions: KeyGestureActions): Triple<KeyOutcome, KeyOutcome, KeyOutcome> {
        fun fire(block: () -> Unit): KeyOutcome {
            typed.clear()
            rule.runOnIdle(block)
            return typed.singleOrNull()?.let { KeyOutcome.Commit(it) } ?: KeyOutcome.None
        }
        fun swipe(handler: ((String) -> Unit)?, text: String?): KeyOutcome = when {
            handler != null -> fire { handler(text.orEmpty()) }
            actions.slideOver != null -> KeyOutcome.Feature(SLIDE_TAP)
            else -> KeyOutcome.None
        }
        val longPress = when {
            actions.longPressItems.isNotEmpty() -> KeyOutcome.Popup(actions.longPressItems,
                actions.longPressCenterItems.firstOrNull() ?: actions.longPressItems.first())
            actions.onLongPress != null -> fire { actions.onLongPress!!.invoke() }
            else -> KeyOutcome.None
        }
        return Triple(swipe(actions.onUp, actions.upText), swipe(actions.onDown, actions.downText), longPress)
    }

    /** 交给外层功能（滑行、手写、笔画）的，键上不挂：算「不出字」。弹出的一排比内容不比先后。 */
    private fun KeyOutcome.normal(): Any = when (this) {
        is KeyOutcome.Feature -> if (name == SLIDE_TAP) this else KeyOutcome.None
        is KeyOutcome.Popup -> items.toSet()
        else -> this
    }

    private fun legalSets(keyboard: SlideKeyboard): List<SlideSet> {
        val singles = keyboard.features.map { setOf(it) }
        val pairs = keyboard.features.flatMap { a -> keyboard.features.map { b -> setOf(a, b) } }
            .filter { it.size == 2 && keyboard.legal(it) }.distinct()
        return listOf(emptySet<KeySlide>()) + singles + pairs
    }

    /** 键面上实际画着的上方（比中线高）、下方（比中线低）角标，同 CornerHintGestureTest。 */
    private fun drawnCorners(tag: String, key: String): Pair<String?, String?> {
        val center = rule.onNodeWithTag(tag, true).fetchSemanticsNode().boundsInRoot.center.y
        val texts = rule.onAllNodes(hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNodes()
            .mapNotNull { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
                    ?.takeIf { it.isNotEmpty() && !it.equals(key, ignoreCase = true) }?.let { it to node.boundsInRoot.center.y }
            }
        return texts.firstOrNull { it.second < center }?.first to texts.firstOrNull { it.second > center }?.first
    }

    private fun check(keyboard: SlideKeyboard, probeKey: String, showRender: (KeyboardInputPreferences) -> Unit): Int {
        var cases = 0
        val failures = mutableListOf<String>()
        for (set in legalSets(keyboard)) for (mode in SymbolInputMode.entries) for (bubble in listOf(false, true))
            for (reverse in listOf(false, true)) for (corners in listOf(true, false)) {
                if (mode == SymbolInputMode.LONG_PRESS && bubble) continue
                val stored = stored(keyboard, set, mode, bubble, reverse, corners)
                probed.clear()
                rule.runOnIdle { ink = if (KeySlide.HANDWRITING in set) pen else null }
                showRender(stored.forSlideKeyboard(keyboard))
                val actions = probed.entries.firstOrNull { it.key.equals(probeKey, ignoreCase = true) }?.value
                    ?: error("$probeKey 没挂上手势：${probed.keys}")
                val plan = stored.planKeyGestures(keyboard, keyGestureSample(keyboard))
                val (up, down, long) = observe(actions)
                val case = "${keyboard.title} ${set.joinToString("+") { it.short }.ifEmpty { "关" }} $mode 气泡$bubble 反转$reverse 总开关$corners"
                if (plan.up.normal() != up.normal()) failures += "$case 上滑：页面 ${plan.up.label()}，键盘 ${up.label()}"
                if (plan.down.normal() != down.normal()) failures += "$case 下滑：页面 ${plan.down.label()}，键盘 ${down.label()}"
                if (plan.longPress.normal() != long.normal()) failures += "$case 长按：页面 ${plan.longPress.label()}，键盘 ${long.label()}"
                // 预览键上画的角标位置和真键一样：上方角标在上半（右上），下方角标在下半（左下）。
                if (keyboard != SlideKeyboard.T9) {
                    val drawn = drawnCorners("qwerty-key:$probeKey", probeKey)
                    if (drawn != (plan.drawnUpper to plan.drawnLower))
                        failures += "$case 键面：页面 上${plan.drawnUpper} 下${plan.drawnLower}，键盘 上${drawn.first} 下${drawn.second}"
                }
                cases++
            }
        assertTrue("页面和键盘对不上（${failures.size} 处）：\n" + failures.joinToString("\n"), failures.isEmpty())
        return cases
    }

    @Test fun chineseLettersPagesMatchTheKeyboard() {
        showLetters()
        val cases = check(SlideKeyboard.CHINESE_LETTERS, "w") { p ->
            KeysConfigHelper.setActiveKeyboardSchema("rime_ice")
            rule.runOnIdle { schema = "rime_ice"; ascii = false; prefs = p }
            rule.waitForIdle()
        }
        assertTrue(cases > 50)
    }

    @Test fun englishLettersPagesMatchTheKeyboard() {
        showLetters()
        check(SlideKeyboard.OTHER_LETTERS, "w") { p ->
            KeysConfigHelper.setActiveKeyboardSchema("rime_ice")
            rule.runOnIdle { schema = "rime_ice"; ascii = true; prefs = p }
            rule.waitForIdle()
        }
    }

    @Test fun mergedKeysPagesMatchTheKeyboard() {
        showLetters()
        check(SlideKeyboard.MERGED, "qw") { p ->
            KeysConfigHelper.setActiveKeyboardSchema("pinyin_14jian")
            rule.runOnIdle { schema = "pinyin_14jian"; ascii = false; prefs = p }
            rule.waitForIdle()
        }
    }

    @Test fun nineKeyPagesMatchTheKeyboard() {
        showNine()
        check(SlideKeyboard.T9, "ABC") { p ->
            rule.runOnIdle { prefs = p }
            rule.waitForIdle()
        }
    }
}
