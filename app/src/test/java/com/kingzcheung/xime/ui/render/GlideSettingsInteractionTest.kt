package com.kingzcheung.xime.ui.render

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.ui.keyboard.AppFonts
import com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences
import com.kingzcheung.xime.ui.keyboard.LocalKeyboardInputPreferences
import com.kingzcheung.xime.ui.keyboard.NumberKeyboardLayout
import com.kingzcheung.xime.ui.settings.KeySlideModeToggles
import com.kingzcheung.xime.ui.settings.LayoutInputSettingsContent
import com.kingzcheung.xime.ui.settings.LayoutInputCategory
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.ui.theme.XimeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rCN-w500dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlideSettingsInteractionTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun setup() {
        AppFonts.initialize(rule.activity.application)
        KeyboardThemes.initFromConfig(rule.activity)
    }

    private fun capture(name: String) {
        val out = System.getenv("CYIME_RENDER_OUT") ?: return
        rule.runOnIdle {
            val root = rule.activity.window.decorView
            val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(image))
            File(out, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }
    }

    @Test fun gesturesOfferNoSecondGlideSwitch() {
        setup()
        rule.setContent { MaterialTheme { KeySlideModeToggles(KeyboardInputPreferences()) {} } }
        for (title in listOf("中文字母键盘滑动", "合并键键盘滑动", "九键滑动", "英文及其他语言键盘滑动")) rule.onNodeWithText(title).assertExists()
        rule.onAllNodesWithText("滑行输入").assertCountEquals(0)
        capture("gesture-switches")
    }

    @Test fun glidePageContainsTheThreeLayoutSwitches() {
        setup()
        rule.setContent {
            XimeTheme(darkTheme = false, themeId = "soft_blue") {
                LayoutInputSettingsContent(LayoutInputCategory.Glide, onBack = {})
            }
        }
        for (title in listOf("英文滑行", "中文滑行", "九键滑行")) rule.onNodeWithText(title).assertExists()
        capture("glide-settings")
    }

    @Test fun glideNumberPadDotHoldsForOneColonWithFixedSwipeDisabled() {
        setup()
        val keys = mutableListOf<String>()
        rule.setContent {
            CompositionLocalProvider(LocalKeyboardInputPreferences provides
                KeyboardInputPreferences(chineseGlideTyping = true, bottomPunctuationSwipeUp = false)) {
                Box(Modifier.requiredSize(360.dp, 240.dp)) {
                    NumberKeyboardLayout({ keys.add(it) }, Color.White, Color.Black, Color.Gray)
                }
            }
        }
        val dot = rule.onNodeWithTag("number-dot-key", useUnmergedTree = true)
        dot.performTouchInput { longClick(durationMillis = 850) }
        dot.performTouchInput { down(center); up() }
        assertEquals(listOf(":", "."), keys)
    }
}
