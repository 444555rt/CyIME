package com.kingzcheung.xime.ui.keyboard

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.keyboard.QuickActionLayout
import com.kingzcheung.xime.keyboard.ToolbarButton
import com.kingzcheung.xime.settings.SettingsPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class OneHandedKeyboardTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before fun clean() {
        SettingsPreferences.getPrefsPublic(app).edit().clear().commit()
    }

    @Test fun narrowPhoneRightDockedShowsLeftSideControls() {
        val state = resolveOneHandedSideState(
            hostWidthDp = 412f,
            cardLeftDp = 82f,
            cardRightDp = 412f,
        )
        assertEquals(OneHandedEmptySideMode.SIDE_CONTROLS, state.mode)
        assertEquals(OneHandedSide.RIGHT, state.dockedSide)
        assertEquals(0f, state.railLeftDp, 0.01f)
        assertEquals(82f, state.railWidthDp, 0.01f)
    }

    @Test fun narrowPhoneLeftDockedShowsRightSideControls() {
        val state = resolveOneHandedSideState(
            hostWidthDp = 412f,
            cardLeftDp = 0f,
            cardRightDp = 330f,
        )
        assertEquals(OneHandedEmptySideMode.SIDE_CONTROLS, state.mode)
        assertEquals(OneHandedSide.LEFT, state.dockedSide)
        assertEquals(330f, state.railLeftDp, 0.01f)
        assertEquals(82f, state.railWidthDp, 0.01f)
    }

    @Test fun centeredOrFullWidthKeyboardHasNoSideControls() {
        val centered = resolveOneHandedSideState(hostWidthDp = 412f, cardLeftDp = 41f, cardRightDp = 371f)
        assertEquals(OneHandedEmptySideMode.NONE, centered.mode)
        assertNull(centered.dockedSide)

        val full = resolveOneHandedSideState(hostWidthDp = 412f, cardLeftDp = 0f, cardRightDp = 412f)
        assertEquals(OneHandedEmptySideMode.NONE, full.mode)
        assertNull(full.dockedSide)
    }

    @Test fun wideTabletDockedKeyboardLeavesEmptySideForHostPassthrough() {
        val state = resolveOneHandedSideState(
            hostWidthDp = 1280f,
            cardLeftDp = 800f,
            cardRightDp = 1280f,
        )
        assertEquals(OneHandedEmptySideMode.HOST_PASSTHROUGH, state.mode)
        assertEquals(OneHandedSide.RIGHT, state.dockedSide)
    }

    @Test fun unfoldedFoldableWithVerticalHingeStaysWithinOneHalfPanel() {
        val fold = KeyboardFold(
            left = 396f,
            top = 0f,
            right = 404f,
            bottom = 400f,
            windowWidth = 800f,
            windowHeight = 400f,
            vertical = true,
            halfOpened = false,
        )
        val target = computeOneHandedTarget(
            availableWidthDp = 800,
            preferredSide = OneHandedSide.RIGHT,
            fold = fold,
        )
        assertNotNull(target)
        assertEquals(OneHandedSide.RIGHT, target!!.dockedSide)
        assertEquals(OneHandedEmptySideMode.HOST_PASSTHROUGH, target.mode)
        assertTrue(target.widthDp <= 396)
    }

    @Test fun ultraNarrowWindowFallsBackToFullWidth() {
        val target = computeOneHandedTarget(availableWidthDp = 280, preferredSide = OneHandedSide.RIGHT)
        assertNull(target)
    }

    @Test fun mirroredOffsetSwitchesSidesSymmetrically() {
        val (leftOff, leftSide) = mirroredOneHandedOffsetX(availableWidthDp = 412, cardWidthDp = 330, currentOffsetX = 41)
        assertEquals(-41, leftOff)
        assertEquals(OneHandedSide.LEFT, leftSide)

        val (rightOff, rightSide) = mirroredOneHandedOffsetX(availableWidthDp = 412, cardWidthDp = 330, currentOffsetX = -41)
        assertEquals(41, rightOff)
        assertEquals(OneHandedSide.RIGHT, rightSide)
    }

    /** 12-12：菜单「单手模式」加回，默认紧跟悬浮；12-11 版拿掉过的已保存菜单再放回一次。 */
    @Test fun oneHandedMenuEntryIsBackAfterFloatingAndRestoredIntoSavedMenus() {
        assertEquals(ToolbarButton.ONE_HANDED, ToolbarButton.fromId("one_handed"))
        assertTrue(ToolbarButton.ONE_HANDED in ToolbarButton.TOGGLES)
        val defaultMenu = QuickActionLayout.defaultMenu(emptyList())
        assertEquals(defaultMenu.indexOf("floating") + 1, defaultMenu.indexOf("one_handed"))

        SettingsPreferences.setQuickActions(app, QuickActionLayout(listOf("voice"), listOf("settings", "floating", "sound", "arrange")))
        val menu = SettingsPreferences.getMenuButtons(app)
        assertEquals(menu.indexOf("floating") + 1, menu.indexOf("one_handed"))
        // 用户再拿掉就不再放回。
        SettingsPreferences.setQuickActions(app, QuickActionLayout(listOf("voice"), menu - "one_handed"))
        assertFalse("one_handed" in SettingsPreferences.getMenuButtons(app))
    }

    /** 12-12：单手模式回到上次调好的宽度；放不下（转屏、窗口变窄）时交给默认宽度。 */
    @Test fun rememberedOneHandedWidthIsReusedWhenItStillFits() {
        val right = rememberedOneHandedTarget(availableWidthDp = 412, rememberedWidthDp = 300, side = OneHandedSide.RIGHT)
        assertNotNull(right)
        assertEquals(300, right!!.widthDp)
        assertEquals(56, right.offsetXDp)
        assertEquals(OneHandedEmptySideMode.SIDE_CONTROLS, right.mode)

        val left = rememberedOneHandedTarget(412, 300, OneHandedSide.LEFT)
        assertEquals(-56, left!!.offsetXDp)
        assertEquals(OneHandedSide.LEFT, left.dockedSide)

        assertNull("没调过", rememberedOneHandedTarget(412, 0, OneHandedSide.RIGHT))
        assertNull("另一侧放不下侧栏", rememberedOneHandedTarget(412, 400, OneHandedSide.RIGHT))
        assertNull("比最小键宽还窄", rememberedOneHandedTarget(412, 80, OneHandedSide.RIGHT))
    }

    @Test fun lastOneHandedWidthIsStoredPerOrientation() {
        assertEquals(0, SettingsPreferences.getLastOneHandedWidthDp(app, landscape = false))
        SettingsPreferences.setLastOneHandedWidthDp(app, landscape = false, widthDp = 310)
        SettingsPreferences.setLastOneHandedWidthDp(app, landscape = true, widthDp = 520)
        assertEquals(310, SettingsPreferences.getLastOneHandedWidthDp(app, landscape = false))
        assertEquals(520, SettingsPreferences.getLastOneHandedWidthDp(app, landscape = true))
    }

    @Test fun fixedMoveSnapsNarrowKeyboardToLeftAndRightEdges() {
        val bounds = ResizeRect(0f, 0f, 412f, 600f)
        val initial = ResizeRect(41f, 200f, 371f, 490f)

        val moveLeft = FixedKeyboardMoveGesture(initial, bounds, 12f)
        val leftSnapped = moveLeft.move(-32f)
        assertEquals(0f, leftSnapped.left, 0.001f)
        assertEquals(330f, leftSnapped.right, 0.001f)

        val moveRight = FixedKeyboardMoveGesture(initial, bounds, 12f)
        val rightSnapped = moveRight.move(32f)
        assertEquals(412f, rightSnapped.right, 0.001f)
        assertEquals(82f, rightSnapped.left, 0.001f)
    }

    /** 12-13 他「单手按钮加上吧」：调节面板「单手」按钮和菜单同一个宽度、同一侧；再点回整宽；高度、底边不动。 */
    @Test fun resizePanelOneHandedButtonDocksAndRestores() {
        val d = 2f
        val full = ResizeRect(0f, 500f, 824f, 1100f)
        assertFalse(isOneHandedResizeRect(full, 824f, d, fold = null))

        val docked = oneHandedResizeToggleRect(full, 824f, d, rememberedWidthDp = 300, side = OneHandedSide.RIGHT, fold = null)!!
        assertEquals(600f, docked.width, 0.5f)
        assertEquals(824f, docked.right, 0.5f)
        assertEquals(full.top, docked.top, 0f)
        assertEquals(full.bottom, docked.bottom, 0f)
        assertTrue(isOneHandedResizeRect(docked, 824f, d, fold = null))

        val back = oneHandedResizeToggleRect(docked, 824f, d, 300, OneHandedSide.RIGHT, fold = null)!!
        assertEquals(full, back)

        // 没调过单手宽度：用默认单手宽度，贴左边。
        val byDefault = oneHandedResizeToggleRect(full, 824f, d, 0, OneHandedSide.LEFT, fold = null)!!
        assertEquals(0f, byDefault.left, 0.5f)
        assertTrue(byDefault.width < 824f)
        assertTrue(isOneHandedResizeRect(byDefault, 824f, d, fold = null))
    }
}
