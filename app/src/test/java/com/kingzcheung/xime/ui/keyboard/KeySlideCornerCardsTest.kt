package com.kingzcheung.xime.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 12-18 他问新「按键与手势」页和原来的「角标与长按」是不是重复，选了「改成写进角标卡」：只剩一份设置。
 * 「角标与长按」三选一的「长按」= 四个键盘都不勾角标；「上下滑输入符号」关 = 四个键盘都不勾角标、键上不画。
 * 守的是：三选一和角标卡说的永远一样；从长按换回滑动只在不冲突的键盘上加回角标、不关别的；总开关关一次再开回到原样。
 * 「长按」是 symbolInputMode=LONG_PRESS 这个记号（有它时四个键盘都不勾角标）：选滑动时某个键盘选「关」或别的、没勾角标，
 * 照 1.16.12 长按弹出两格、「关」的滑动不做事；只有选了「长按」，没勾角标的键盘才长按出上角标、下滑出下角标（12-18 协调：手感不变）。
 */
class KeySlideCornerCardsTest {
    private val C = KeySlide.CORNER; private val L = KeySlide.KEY_LETTERS; private val G = KeySlide.GLIDE
    private val S = KeySlide.STROKE; private val H = KeySlide.HANDWRITING; private val U = KeySlide.CURSOR

    private fun prefs(chinese: SlideSet, merged: SlideSet, t9: SlideSet, other: SlideSet, bubble: Boolean = false) =
        KeyboardInputPreferences(cursorGesture = CursorGestureMode.SPACE, letterLongPressMenu = bubble,
            keySlides = KeySlides(chinese, merged, t9, other)).withLegacyFromSlides()

    private val defaults = prefs(setOf(C), setOf(C, L), setOf(C), setOf(C))

    @Test fun `long press unticks the corner card on all four keyboards and the choice reads it back`() {
        val longPress = CornerInputChoice.LONG_PRESS.applyTo(defaults)
        assertEquals(KeySlides(emptySet(), setOf(L), emptySet(), emptySet()), longPress.keySlides)
        assertEquals(CornerInputChoice.LONG_PRESS, CornerInputChoice.of(longPress))
        assertEquals(SymbolInputMode.LONG_PRESS, longPress.symbolInputMode)
        // 手感和原来选「长按」一样（他 12-15：旧用户迁移后手感不变）：每个键盘走 LONG_PRESS 的路，长按出上角标、下滑出下角标，
        // 不是弹两格的 cornersOnLongPress。
        for (kb in SlideKeyboard.entries) {
            val view = longPress.forSlideKeyboard(kb)
            assertFalse("$kb", view.cornersOnLongPress)
            assertEquals("$kb", SymbolInputMode.LONG_PRESS, view.symbolInputMode)
            assertFalse("$kb", view.cornerSwipeActive)
        }
    }

    @Test fun `ticking one keyboard's corner card turns the choice back to swipe for that keyboard only`() {
        val longPress = CornerInputChoice.LONG_PRESS.applyTo(defaults)
        // 他的例子反过来：只让 26 键上滑出角标，14 键照样长按。
        val only26 = longPress.toggleKeySlideCard(SlideKeyboard.CHINESE_LETTERS, C)
        assertEquals(KeySlides(setOf(C), setOf(L), emptySet(), emptySet()), only26.keySlides)
        assertEquals(CornerInputChoice.SWIPE, CornerInputChoice.of(only26))
        assertEquals(SymbolInputMode.SWIPE_UP, only26.symbolInputMode)
        assertFalse(only26.forSlideKeyboard(SlideKeyboard.CHINESE_LETTERS).cornersOnLongPress)
        assertEquals(SymbolInputMode.SWIPE_UP, only26.forSlideKeyboard(SlideKeyboard.CHINESE_LETTERS).symbolInputMode)
        assertTrue(only26.forSlideKeyboard(SlideKeyboard.CHINESE_LETTERS).cornerSwipeActive)
        // 已经不是「长按」：14 键没勾角标，照 1.16.12 长按弹出两格。
        assertTrue(only26.forSlideKeyboard(SlideKeyboard.MERGED).cornersOnLongPress)
        assertFalse(only26.forSlideKeyboard(SlideKeyboard.MERGED).cornerSwipeActive)
        // 气泡开着时是「滑动＋字母气泡」。
        assertEquals(CornerInputChoice.SWIPE_BUBBLE, CornerInputChoice.of(only26.copy(letterLongPressMenu = true)))
        // 再把它取消：一个键盘都没勾，三选一还是滑动（卡片照实不勾），每个键盘长按弹出两格；要「长按」得在三选一里选。
        val back = only26.toggleKeySlideCard(SlideKeyboard.CHINESE_LETTERS, C)
        assertEquals(CornerInputChoice.SWIPE, CornerInputChoice.of(back))
        assertTrue(SlideKeyboard.entries.all { back.forSlideKeyboard(it).cornersOnLongPress })
        // 「关」卡也一样：四个键盘都点「关」还是滑动，滑动不做事、长按弹出两格。
        val allOff = SlideKeyboard.entries.fold(defaults) { acc, kb -> acc.toggleKeySlideCard(kb, KeySlide.OFF) }
        assertEquals(CornerInputChoice.SWIPE, CornerInputChoice.of(allOff))
        assertTrue(SlideKeyboard.entries.all { allOff.forSlideKeyboard(it).cornersOnLongPress })
        // 在三选一里点「滑动」（已经选着）不会把「关」的键盘加回角标。
        assertEquals(allOff.keySlides, CornerInputChoice.SWIPE.applyTo(allOff).keySlides)
    }

    /**
     * 没勾角标的键盘怎么打角标（KeyButton 读的就是这两项：cornersOnLongPress → 弹两格；symbolInputMode=LONG_PRESS 且
     * 不是 cornersOnLongPress → keyCornerRoutes 的 CORNER + longPressInput：长按出上角标、下滑出下角标）。
     * 上下滑空着（只开光标、笔画、合并键选字母，或「关」）走原来「长按」的路；上下滑给了滑行、手写、九键拂动的弹两格。
     */
    @Test fun `unticked corner card keeps the old long press feel unless swipes belong to something else`() {
        val p = CornerInputChoice.LONG_PRESS.applyTo(prefs(chinese = setOf(C, U), merged = setOf(C, L), t9 = setOf(C, S), other = setOf(C)))
        assertEquals(KeySlides(setOf(U), setOf(L), setOf(S), emptySet()), p.keySlides)
        for (kb in SlideKeyboard.entries) {
            val view = p.forSlideKeyboard(kb)
            assertFalse("$kb 上下滑空着，不弹两格", view.cornersOnLongPress)
            assertEquals("$kb 长按出上角标、下滑出下角标", SymbolInputMode.LONG_PRESS, view.symbolInputMode)
        }
        // 光标、笔画照样开着。
        assertEquals(CursorGestureMode.KEYBOARD, p.forSlideKeyboard(SlideKeyboard.CHINESE_LETTERS).cursorGesture)
        assertTrue(p.forSlideKeyboard(SlideKeyboard.T9).strokeAssistSlide)
        assertTrue(p.forSlideKeyboard(SlideKeyboard.MERGED).fourteenLetterSwipe)

        val busy = CornerInputChoice.LONG_PRESS.applyTo(prefs(chinese = setOf(G), merged = setOf(S, H), t9 = setOf(L), other = setOf(G)))
        for (kb in SlideKeyboard.entries) assertTrue("$kb 上下滑归别的功能，长按弹两格", busy.forSlideKeyboard(kb).cornersOnLongPress)

        // 选滑动时：勾着角标的键盘照滑动；没勾的（上下滑空着也一样）照 1.16.12 长按弹出两格。
        val mixed = prefs(chinese = setOf(C), merged = setOf(L), t9 = setOf(G), other = setOf(U))
        assertEquals(CornerInputChoice.SWIPE, CornerInputChoice.of(mixed))
        assertEquals(SymbolInputMode.SWIPE_UP, mixed.forSlideKeyboard(SlideKeyboard.CHINESE_LETTERS).symbolInputMode)
        assertFalse(mixed.forSlideKeyboard(SlideKeyboard.CHINESE_LETTERS).cornersOnLongPress)
        assertTrue(mixed.forSlideKeyboard(SlideKeyboard.OTHER_LETTERS).cornersOnLongPress)
        assertTrue(mixed.forSlideKeyboard(SlideKeyboard.MERGED).cornersOnLongPress)
        assertTrue(mixed.forSlideKeyboard(SlideKeyboard.T9).cornersOnLongPress)
        // 数字、符号页（null）照存着的方式。
        assertEquals(SymbolInputMode.SWIPE_UP, mixed.forSlideKeyboard(null).symbolInputMode)
        // 「上下滑输入符号」关着时不换算：键上照旧不出角标，滑到哪个键按哪个键（KeySlidesTest.upgradeWithCornersOffKeepsSlideToAnotherKey）。
        val off = mixed.withCornerSymbolInput(false)
        assertEquals(off.symbolInputMode, off.forSlideKeyboard(SlideKeyboard.OTHER_LETTERS).symbolInputMode)
        assertFalse(off.forSlideKeyboard(SlideKeyboard.OTHER_LETTERS).cornersOnLongPress)
    }

    /** 某个键盘选「关」：选滑动时滑动不做事、长按弹出两格；选长按时长按出上角标、下滑出下角标。卡片两种都照实写「关」。 */
    @Test fun `off keyboard keeps its feel under swipe and follows the old long press under long press`() {
        val swipe = prefs(chinese = setOf(C), merged = setOf(C, L), t9 = emptySet(), other = setOf(C))
        assertEquals(CornerInputChoice.SWIPE, CornerInputChoice.of(swipe))
        val offSwipe = swipe.forSlideKeyboard(SlideKeyboard.T9)
        assertTrue("滑动：「关」长按弹两格", offSwipe.cornersOnLongPress)
        assertFalse(offSwipe.cornerSwipeActive)
        assertEquals(listOf("键上滑动不做事，滑到哪个键松手就按哪个键", "角标长按输入"), SlideKeyboard.T9.describe(emptySet()))

        val longPress = CornerInputChoice.LONG_PRESS.applyTo(swipe)
        assertEquals(emptySet<KeySlide>(), longPress.keySlides.t9)
        val offHold = longPress.forSlideKeyboard(SlideKeyboard.T9)
        assertFalse("长按：「关」长按出上角标、下滑出下角标", offHold.cornersOnLongPress)
        assertEquals(SymbolInputMode.LONG_PRESS, offHold.symbolInputMode)
        assertEquals(listOf("长按出上角标，滑动出下角标"), SlideKeyboard.T9.describe(emptySet(), longPress = true))
        // 换回滑动：「关」的键盘也加回角标（「长按」时分不出它原来是不是「关」，按不冲突就加回）。
        assertEquals(setOf(C), CornerInputChoice.SWIPE.applyTo(longPress).keySlides.t9)
    }

    @Test fun `switching from long press back to swipe only adds corners where nothing conflicts`() {
        val mixed = prefs(chinese = setOf(S, H), merged = setOf(C, L), t9 = setOf(L), other = setOf(C, U))
        val longPress = CornerInputChoice.LONG_PRESS.applyTo(mixed)
        assertEquals(KeySlides(setOf(S, H), setOf(L), setOf(L), setOf(U)), longPress.keySlides)
        for (swipe in listOf(CornerInputChoice.SWIPE, CornerInputChoice.SWIPE_BUBBLE)) {
            val back = swipe.applyTo(longPress)
            // 26 键手写和角标冲突、九键拂动和角标冲突：不动，也不为了角标把手写、拂动关掉。
            assertEquals(KeySlides(setOf(S, H), setOf(C, L), setOf(L), setOf(C, U)), back.keySlides)
            assertEquals(swipe, CornerInputChoice.of(back))
        }
        // 空着的键盘（「关」）加回角标；开着滑行的不动。
        val glide = CornerInputChoice.LONG_PRESS.applyTo(prefs(setOf(G), setOf(C, L), setOf(C), setOf(C, U)))
        assertEquals(KeySlides(setOf(G), setOf(C, L), setOf(C), setOf(C, U)), CornerInputChoice.SWIPE.applyTo(glide).keySlides)
        // 已经有键盘勾着角标时，两种滑动之间换只改气泡，不动角标卡。
        val partly = prefs(setOf(C), setOf(L), setOf(C), setOf(C))
        assertEquals(partly.keySlides, CornerInputChoice.SWIPE_BUBBLE.applyTo(partly).keySlides)
    }

    @Test fun `corner symbol switch off unticks every corner card and on puts them back`() {
        val start = prefs(chinese = setOf(C, S), merged = setOf(C, L), t9 = setOf(G), other = setOf(C))
        val off = start.withCornerSymbolInput(false)
        assertFalse(off.cornerSymbolInput)
        assertEquals(KeySlides(setOf(S), setOf(L), setOf(G), emptySet()), off.keySlides)
        assertTrue(SlideKeyboard.entries.none { off.forSlideKeyboard(it).cornerSwipeActive })
        // 关着时打字键照关之前那样：本来能和角标一起开的笔画、合并键选字母不算「滑动被接管」。
        assertFalse(off.forSlideKeyboard(SlideKeyboard.CHINESE_LETTERS).cornersOnLongPress)
        assertFalse(off.forSlideKeyboard(SlideKeyboard.MERGED).cornersOnLongPress)
        // 关着时角标卡勾不上（设置页那张卡也点不动）。
        assertEquals(off.keySlides, off.toggleKeySlideCard(SlideKeyboard.OTHER_LETTERS, C).keySlides)
        val on = off.withCornerSymbolInput(true)
        assertTrue(on.cornerSymbolInput)
        assertEquals(start.keySlides, on.keySlides)
        assertEquals(CornerInputChoice.SWIPE, CornerInputChoice.of(on))
        assertEquals(SymbolInputMode.SWIPE_UP, on.symbolInputMode)
        // 从「长按」关掉再打开：按「打开 = 不冲突的键盘加回角标」回到滑动。
        val fromLongPress = CornerInputChoice.LONG_PRESS.applyTo(start).withCornerSymbolInput(false).withCornerSymbolInput(true)
        assertEquals(start.keySlides, fromLongPress.keySlides)
    }

    @Test fun `old stored long press is converted once and stays put`() {
        val old = KeyboardInputPreferences(symbolInputMode = SymbolInputMode.LONG_PRESS).withLegacyFromSlides()
        assertEquals(KeySlides(emptySet(), setOf(L), emptySet(), emptySet()), old.keySlides)
        assertEquals(old, old.withLegacyFromSlides())
        assertEquals(old, old.settleCorners())
        // 别处改滑动（关掉滑行回落）也不会把角标加回来：「长按」时回落成关。
        val glide = old.withKeySlide(SlideKeyboard.CHINESE_LETTERS, G).toggleKeySlide(SlideKeyboard.CHINESE_LETTERS, G, false)
        assertEquals(emptySet<KeySlide>(), glide.keySlides.chineseLetters)
        assertEquals(CornerInputChoice.LONG_PRESS, CornerInputChoice.of(glide))
    }
}
