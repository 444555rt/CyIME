package com.kingzcheung.xime.ui.render

import android.app.Application
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.service.CandidateState
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.ui.keyboard.AppFonts
import com.kingzcheung.xime.ui.keyboard.KeyboardCallbacks
import com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences
import com.kingzcheung.xime.ui.keyboard.KeyboardView
import com.kingzcheung.xime.ui.keyboard.SlideKeyboard
import com.kingzcheung.xime.ui.keyboard.KeySlide
import com.kingzcheung.xime.ui.keyboard.withLegacyFromSlides
import com.kingzcheung.xime.ui.keyboard.forSlideKeyboard
import com.kingzcheung.xime.ui.keyboard.CornerInputChoice
import com.kingzcheung.xime.ui.keyboard.SymbolInputMode
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import com.kingzcheung.xime.viewmodel.KeyboardViewModel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 打一个词的第一个字母、上屏换成联想：候选栏会变，字母键画出来不变，不能跟着重组。
 *
 * 12-15 平板 20261622：键上滑动选「笔画筛选」时，每个键都读「在不在组词」，这两下各把 26 个字母键重组两遍
 * （约 4900 个界面函数，普通字母 383 个），上屏那一帧经常超过 33 ms。这里把每种布局 × 每种键上滑动都走一遍，
 * 数真正重跑了几次按键，不按某个开关写。
 * 12-18 起「角标与长按」的「长按」写进角标卡：没勾角标、上下滑又空着的键盘走原来「长按」的路（symbolInputMode=LONG_PRESS），
 * 每个键盘另加一例「三选一选了长按」（四个键盘都不勾角标），并数一数这条路真的走到了。
 */
@OptIn(InternalComposeTracingApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rCN-w900dp-h1400dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeysStayPutWhenComposingStartsTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @After fun stopTracing() = Composer.setTracer(null)

    @Test fun lettersDoNotRecomposeWhenAWordStartsOrCommits() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        KeysConfigHelper.loadConfig(app); KeyboardThemes.initFromConfig(app); AppFonts.initialize(app)
        val cases = listOf("rime_ice" to SlideKeyboard.CHINESE_LETTERS, "pinyin_14jian" to SlideKeyboard.MERGED, "t9_pinyin" to SlideKeyboard.T9)
            // 每个键盘能开的每一种组合都过一遍（含角标+光标+笔画一起开、一样不开），再加一例「长按」（四个键盘都不勾角标）。
            .flatMap { (schema, keyboard) -> combos(keyboard).map { Case(schema, keyboard, it, false) } +
                Case(schema, keyboard, keyboard.fallback(true), true) }
        val viewModel = spy(KeyboardViewModel(app))
        val callbacks = KeyboardCallbacks(onKeyPress = { _, _ -> }, onCandidateSelect = {}, onAssociationSelect = {})
        doReturn(mock<T9InputController>()).whenever(viewModel).bindT9Controller(callbacks)
        val associations = CandidateState(associationCandidates = listOf("的", "了", "吗", "一下", "什么", "可以"))
        val snapshot = mutableStateOf(associations)
        val case = mutableIntStateOf(-1)
        rule.setContent {
            val at = case.intValue
            if (at >= 0) key(at) {
                KeyboardView(viewModel, KeyboardUiState(currentSchemaId = cases[at].schema, isDarkTheme = true), callbacks,
                    modifier = Modifier.width(600.dp).height(280.dp), candidateState = snapshot, inputSessionManagedByHost = true)
            }
        }
        var keys = 0
        Composer.setTracer(object : CompositionTracer {
            override fun isTraceInProgress() = true
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                if (KEY.containsMatchIn(info)) keys++
            }
            override fun traceEventEnd() = Unit
        })
        fun composing(code: String, words: List<String>, revision: Long) = CandidateState(candidates = words,
            candidateComments = words.map { "" }, inputText = code, preeditText = code, isComposing = true, engineRevision = revision)
        val offenders = mutableListOf<String>()
        var oldLongPressRoutes = 0
        // 每例都从同一份起点改：「长按」那例存下的四个键盘都不勾角标，不能带到下一例（否则下一例勾的角标又被当成「长按」去掉）。
        val start = KeyboardInputPreferences.read(app)
        cases.forEachIndexed { i, (schema, keyboard, slide, longPress) ->
            val prefs = start.copy(keySlides = start.keySlides.set(keyboard, slide))
                .let { if (longPress) CornerInputChoice.LONG_PRESS.applyTo(it) else it.withLegacyFromSlides() }
            prefs.save(app)
            val view = prefs.forSlideKeyboard(keyboard)
            if (view.symbolInputMode == SymbolInputMode.LONG_PRESS && !view.cornersOnLongPress) oldLongPressRoutes++
            snapshot.value = associations.copy(engineRevision = 100L * i)
            keys = 0; case.intValue = i; rule.waitForIdle()
            val shown = keys
            assertTrue("$schema 没数到按键：$shown", shown >= 10)
            fun step(next: CandidateState): Int { keys = 0; snapshot.value = next; rule.waitForIdle(); return keys }
            // 先走一轮，笔画表这类第一次打字才读的东西读完再数。
            step(composing("n", listOf("你", "那"), 100L * i + 1)); step(associations.copy(engineRevision = 100L * i + 2))
            val first = step(composing("n", listOf("你", "那", "呢"), 100L * i + 3))
            val commit = step(associations.copy(associationCandidates = listOf("是", "有", "我"), engineRevision = 100L * i + 4))
            if (first > 0 || commit > 0) offenders += "$schema ${slide.joinToString("+") { it.short }.ifEmpty { "关" }}" +
                (if (longPress) "（长按）" else "") + "：词首重组 $first 次按键，上屏 $commit 次"
        }
        assertTrue("没走到原来「长按」那条路：$oldLongPressRoutes", oldLongPressRoutes >= 3)
        assertTrue("字母键跟着组词开始、结束重组：\n" + offenders.joinToString("\n"), offenders.isEmpty())
    }

    private data class Case(val schema: String, val keyboard: SlideKeyboard, val slide: Set<KeySlide>, val longPress: Boolean)

    private companion object {
        fun combos(keyboard: SlideKeyboard): List<Set<KeySlide>> =
            keyboard.features.fold(listOf(emptySet<KeySlide>())) { acc, s -> acc + acc.map { it + s } }.filter(keyboard::legal)
        val KEY = Regex("""ui\.keyboard\.\w*KeyButton \(""")
    }
}
