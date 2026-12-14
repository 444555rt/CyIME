package com.kingzcheung.xime.rime

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/**
 * 中英混输不看开关（12-14 他「该打不出来的中英混输还是打不出来」；12-04 他定：常用的英文词一律出，开关只管不常用的）。
 * 开关关着（默认）：常用英文词夹在中文里整句能出；纯中文照旧第一。26 键、14 键、九键都一样。
 */
class MixedInputDefaultTest {
    @Test fun commonEnglishInsideChineseWithTheSwitchOff(): Unit = runBlocking {
        assertTrue(RimeConfigHelper.prepareEngine(InstrumentationRegistry.getInstrumentation().targetContext))
        val engine = RimeEngine.getInstance()
        val previous = engine.getCurrentSchema()
        val ascii = engine.isAsciiMode()
        try {
            for ((schema, mixed, wanted, chinese) in listOf(
                listOf("rime_ice", "dakaimapkanyixia", "打开map看一下", "women"),
                listOf("pinyin_14jian", "QOZUABCGECJTUZUA", "我先check一下", "QOmEB"),
                // 九键 12-14 接上：数字键按九键查英文词。
                listOf("t9_pinyin", "9694262432594942", "我先check一下", "96636"))) {
                assertTrue(engine.switchSchema(schema))
                engine.setOption("ascii_mode", false)
                engine.setOption("cyime_mixed_input", false)
                assertTrue(engine.setInput(mixed))
                val shown = engine.getAllCandidates(10).map { it.text.replace(" ", "") }
                assertTrue("$schema candidates=$shown", wanted in shown.take(3))
                engine.clearQueuedComposition()
                assertTrue(engine.setInput(chinese))
                assertEquals("我们", engine.getAllCandidates(5).first().text)
                engine.clearQueuedComposition()
            }
        } finally {
            engine.clearQueuedComposition()
            engine.switchSchema(previous)
            engine.setOption("ascii_mode", ascii)
        }
    }
}
