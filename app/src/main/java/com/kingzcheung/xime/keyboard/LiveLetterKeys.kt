package com.kingzcheung.xime.keyboard

import kotlin.math.sqrt

/**
 * 正在显示的键盘上每个字母键在屏幕上的位置（LetterGeometry 量出来的），给不走引擎的纠错用（英文、法德西意俄等直接输入，
 * 见 association/TypoCorrection.kt）：按偏的代价按这块键盘上两个键的实际距离算，分体、折叠屏、自建布局、换了排列都跟着变，
 * 不写死 QWERTY 表。还没量到（键盘没显示过）或这个字母不在键盘上时为 null，纠错按「按错远处的键」算。
 *
 * 只记单个字母的键（含 ä ñ й 这类），合并键不记（同一个键上的字母不是按偏）。主线程写，后台线程读。
 */
object LiveLetterKeys {
    @Volatile private var keys: Map<Char, LetterKeyRect> = emptyMap()
    @Volatile private var unit: Float = 0f

    fun publish(measured: Map<Char, LetterKeyRect>) {
        val clean = measured.filterValues {
            it.x.isFinite() && it.y.isFinite() && it.width.isFinite() && it.height.isFinite() && it.width > 0f && it.height > 0f
        }
        val widths = clean.values.map { it.width }.sorted()
        unit = if (widths.isEmpty()) 0f else widths[widths.size / 2]
        keys = clean.toMap()
    }

    /** 两个字母键中心的距离，单位是键宽（中位数）；横竖都按屏幕上的实际长度，行比键宽高就远。 */
    fun distance(a: Char, b: Char): Float? {
        val width = unit.takeIf { it > 0f } ?: return null
        val pa = keys[a.lowercaseChar()] ?: return null
        val pb = keys[b.lowercaseChar()] ?: return null
        val dx = (pa.x + pa.width / 2) - (pb.x + pb.width / 2)
        val dy = (pa.y + pa.height / 2) - (pb.y + pb.height / 2)
        return sqrt(dx * dx + dy * dy) / width
    }

    /** 有没有量到这几个字母（测试和「量到了才用实测」的判断用）。 */
    fun has(letters: String): Boolean = letters.all { it.lowercaseChar() in keys }
}
