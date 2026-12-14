package com.kingzcheung.xime.ui.keyboard

import android.content.Context
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 输入法自己的键盘窗口是受信任的，但它开出来的子窗口（Compose Popup、模糊垫底窗）不是。
 * 这种窗口「不接触摸、整窗又不透明」地压在别的应用上，点在那块的触摸会被系统丢掉，三星还弹
 * 「CyIME 未针对最新版本的 Android 进行优化。屏幕触摸可能会延迟或无法识别」（12-14）。
 *
 * 规矩：每个用 FLAG_NOT_TOUCHABLE 的文件都要登记在 [allowed] 里写清为什么不会压着应用；
 * 拼音气泡每个 Popup 藏起来时都要把整窗透明度设成 0（[PreeditWindowAlpha]）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TouchOcclusionGuardTest {
    private val root = File("src/main/java")

    private val allowed = mapOf(
        "com/kingzcheung/xime/ui/keyboard/CandidateBar.kt" to
            "拼音气泡藏起来时不接触摸，同时整窗透明度设 0（PreeditWindowAlpha），系统当它不存在",
        "com/kingzcheung/xime/ui/keyboard/SwipeBubbleOverlay.kt" to
            "滑动/长按/拂动气泡只在手指按着键时出现，手指在键盘上，不会同时点应用",
        "com/kingzcheung/xime/service/ImeGlassBlurWindow.kt" to
            "模糊垫底窗只铺在键盘卡片、气泡、菜单底下（上面是接触摸的窗口），藏起来时透明度 0",
    )

    @Test
    fun everyNotTouchableWindowIsRegistered() {
        val users = root.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .filter { file -> file.readLines().any { "FLAG_NOT_TOUCHABLE" in it.substringBefore("//") } }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .toSet()
        val unregistered = users - allowed.keys
        assertTrue("这些文件开了不接触摸的窗口，先确认它不会不透明地压在别的应用上，再登记到 allowed 写明原因：\n" +
            unregistered.joinToString("\n"), unregistered.isEmpty())
    }

    @Test
    fun everyPreeditPopupClearsWindowAlphaWhenHidden() {
        val source = File(root, "com/kingzcheung/xime/ui/keyboard/CandidateBar.kt").readText()
        val popups = Regex("""Popup\([^\n]*preeditPopupProperties\(hidden""").findAll(source).count()
        val alphaCalls = Regex("""^\s*PreeditWindowAlpha\(hidden\)""", RegexOption.MULTILINE).findAll(source).count()
        assertTrue("没找到拼音气泡 Popup，检查本测试的匹配", popups > 0)
        assertEquals("每个拼音气泡 Popup 里第一行都要 PreeditWindowAlpha(hidden)", popups, alphaCalls)
    }

    @Test
    fun hiddenWindowAlphaReachesTheWindowParams() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val view = View(context)
        wm.addView(view, WindowManager.LayoutParams(
            WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE))
        try {
            applyPopupWindowAlpha(view, 0f)
            assertEquals(0f, (view.layoutParams as WindowManager.LayoutParams).alpha)
            applyPopupWindowAlpha(view, 1f)
            assertEquals(1f, (view.layoutParams as WindowManager.LayoutParams).alpha)
        } finally {
            wm.removeView(view)
        }
    }
}
