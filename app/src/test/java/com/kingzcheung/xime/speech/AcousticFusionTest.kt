package com.kingzcheung.xime.speech

import kotlin.math.exp
import kotlin.math.ln
import org.junit.Assert.assertEquals
import org.junit.Test

class AcousticFusionTest {
    // token：0 空白，1 我，2 们，3 门，4 在，5 再，6 说，7 啊，8 ok
    private val vocab = mapOf('我' to 1, '们' to 2, '门' to 3, '在' to 4, '再' to 5, '说' to 6, '啊' to 7)
    private fun encode(text: String): IntArray? {
        val out = ArrayList<Int>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == ' ') { i++; continue }
            if (c in 'a'..'z') { var j = i; while (j < text.length && text[j] in 'a'..'z') j++; if (text.substring(i, j) != "ok") return null; out.add(8); i = j; continue }
            out.add(vocab[c] ?: return null); i++
        }
        return out.toIntArray()
    }

    private fun frame(vararg p: Pair<Int, Float>) = CtcHotwordSearch.Frame(
        p.map { it.first }.toIntArray(), p.map { it.second }.toFloatArray(), p.firstOrNull { it.first == 0 }?.second ?: -20f)
    private val blank = frame(0 to -0.01f, 1 to -6f)
    private fun sure(id: Int) = frame(id to -0.01f, 0 to -6f)

    /** 「我 X 说」，X 处第二遍 [second] 和首遍 [first] 的 ln P。 */
    private fun frames(second: Int, secondLogp: Float, first: Int, firstLogp: Float) = listOf(
        sure(1), blank, frame(second to secondLogp, first to firstLogp, 0 to -8f), blank, sure(6), blank)

    @Test fun ctcScorer_sumsAllAlignments() {
        val fs = listOf(frame(1 to ln(0.6f), 0 to ln(0.4f)), frame(1 to ln(0.3f), 0 to ln(0.7f)))
        // 「1」在 2 帧上：1-1、1-空、空-1。
        val expected = ln(0.6 * 0.3 + 0.6 * 0.7 + 0.4 * 0.3)
        assertEquals(expected, CtcScorer(fs, 0).logLikelihood(intArrayOf(1)), 1e-5)
        assertEquals(ln(0.4 * 0.7), CtcScorer(fs, 0).logLikelihood(IntArray(0)), 1e-5)
    }

    @Test fun ctcScorer_tokensOutsideTopK_takeTheLastKeptValue() {
        val fs = listOf(frame(1 to -0.1f, 2 to -3f, 0 to -5f))
        assertEquals(-5.0, CtcScorer(fs, 0).logLikelihood(intArrayOf(7)), 1e-6)
    }

    @Test fun unclearChange_keepsWhatTheUserSaw() {
        // 第二遍「再」只比首遍「在」可能 e^0.3 倍：留首遍。
        val d = AcousticFusion.fuse("我在说", "我再说", frames(5, -0.6f, 4, -0.9f), ::encode)
        assertEquals("我在说", d.text); assertEquals(1, d.keptFirst)
    }

    @Test fun clearChange_takesTheSecondPass() {
        val d = AcousticFusion.fuse("我在说", "我再说", frames(5, -0.05f, 4, -5f), ::encode)
        assertEquals("我再说", d.text); assertEquals(0, d.keptFirst)
    }

    @Test fun secondPassAddsACharacter_trusted() {
        // 首遍漏字，第二遍补出来：一律信第二遍。
        val fs = listOf(sure(1), blank, sure(2), blank, sure(6), blank)
        assertEquals("我们说", AcousticFusion.fuse("我说", "我们说", fs, ::encode).text)
    }

    @Test fun unclearDeletion_putsTheCharacterBack() {
        // 第二遍把「啊」删了，但这几帧「啊」与空白差不多：放回去。
        val fs = listOf(sure(1), blank, frame(0 to -0.5f, 7 to -0.9f), blank, sure(6), blank)
        assertEquals("我啊说", AcousticFusion.fuse("我啊说", "我说", fs, ::encode).text)
    }

    @Test fun clearDeletion_staysDeleted() {
        val fs = listOf(sure(1), blank, frame(0 to -0.01f, 7 to -6f), blank, sure(6), blank)
        assertEquals("我说", AcousticFusion.fuse("我啊说", "我说", fs, ::encode).text)
    }

    @Test fun longRewrites_andEnglish_followTheSecondPass() {
        // 三个字的改写、带英文的地方不裁决。
        val fs = listOf(sure(1), blank, frame(5 to -0.6f, 4 to -0.9f, 0 to -8f), blank, sure(6), blank)
        assertEquals("我再再再说", AcousticFusion.fuse("我在在在说", "我再再再说", fs, ::encode).text)
        val en = listOf(sure(1), blank, frame(8 to -0.6f, 4 to -0.9f, 0 to -8f), blank, sure(6), blank)
        assertEquals("我ok说", AcousticFusion.fuse("我在说", "我ok说", en, ::encode).text)
    }

    @Test fun userWordPositions_areNotPutBack() {
        val d = AcousticFusion.fuse("我在说", "我再说", frames(5, -0.6f, 4, -0.9f), ::encode, protectedRanges = listOf(1..1))
        assertEquals("我再说", d.text)
    }

    @Test fun unencodableText_leavesTheSecondPass() {
        val d = AcousticFusion.fuse("我在说", "我再说吧", frames(5, -0.6f, 4, -0.9f), ::encode)
        assertEquals("我再说吧", d.text)
    }

    @Test fun punctuationOfTheSecondPassStays() {
        val fs = frames(5, -0.6f, 4, -0.9f) + listOf(blank)
        assertEquals("我在说。", AcousticFusion.fuse("我在说", "我再说。", fs, encode = { t -> encode(t.replace("。", "")) }).text)
    }

    @Suppress("unused") private fun p(x: Double) = exp(x)
}
