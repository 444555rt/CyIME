package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.ui.keyboard.*
import com.kingzcheung.xime.ui.settings.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 「键上滑动」「角标与长按」两页的卡（他 12-18）：每张卡画真键（26 键 w：上方 2 在右上、下方 @ 在左下），四行字和
 * [planKeyGestures] 算的一样。设 CYIME_RENDER_OUT 时把两页存成图，供交付前看图核对。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h2200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyGesturePagesRenderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String) {
        val out = System.getenv("CYIME_RENDER_OUT") ?: return
        val root = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        rule.runOnIdle { root.draw(android.graphics.Canvas(bitmap)) }
        File(out).mkdirs()
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun texts(tag: String): List<String> = rule.onAllNodes(hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
        .fetchSemanticsNodes().mapNotNull { node ->
            node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") { it.text }
        }

    @Test fun bothPagesDrawTheRealKeyAndThePlannedLines() {
        KeysConfigHelper.loadConfig(rule.activity)
        AppFonts.initialize(rule.activity)
        val prefs = KeyboardInputPreferences()
        prefs.save(rule.activity)
        var page by mutableStateOf(0)
        rule.setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (page == 0) KeySlideModeToggles(prefs) {}
                        else InputExperienceSettings(setOf(InputExperiencePart.SYMBOLS), "角标与长按")
                    }
                }
            }
        }
        rule.onNodeWithTag("key-slide-row-chinese_letters").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
        val sample = keyGestureSample(SlideKeyboard.CHINESE_LETTERS)
        assertEquals("w", sample.label)
        val plan = prefs.planKeyGestures(SlideKeyboard.CHINESE_LETTERS, sample)
        val corner = texts("key-slide-plan-chinese_letters:CORNER")
        // 键面：w、上方、下方，然后四行「按下 w」「↑上滑 下方」「↓下滑 上方」「长按 无」。
        assertEquals(listOf("w", sample.upper, sample.lower, "按下", "w", "↑上滑", plan.up.label(), "↓下滑", plan.down.label(),
            "长按", plan.longPress.label()), corner.take(11))
        assertEquals(sample.lower, plan.up.label())
        assertEquals(sample.upper, plan.down.label())
        shot("key-slide-page")
        rule.runOnIdle { page = 1 }
        rule.waitForIdle()
        rule.onNodeWithTag("key-gesture-plan-table").assertExists()
        shot("corner-page")
    }
}
