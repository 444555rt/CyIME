package com.kingzcheung.xime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.exp

/**
 * 用户 12-04：「应该区分常用中英文 比如bug都在 不过 前面 这种就不合理 但是ok这种中文也常用的应该在前面」
 * 「中英混输就应该控制那些不常用的词 就不能打出来」。data/cyime_english_chat_ml.tsv 是英文词在中文里出现得多不多
 * （词模型里只在挨着中文时计数），生成 cyime_english_weights.txt；常用 = 不低于 base.dict 两字词的中位权重（约 1130）。
 */
class EnglishChatWeightsTest {
    private fun repoFile(rel: String): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            File(dir, rel).takeIf { it.exists() }?.let { return it }
            File(dir, "app/$rel").takeIf { it.exists() }?.let { return it }
            dir = dir.parentFile
        }
        error("missing $rel")
    }

    private val weights: Map<String, Double> by lazy {
        val lines = repoFile("data/cyime_english_chat_ml.tsv").readLines()
        val scale = lines.first { it.startsWith("#! zh_scale\t") }.substringAfter('\t').toDouble()
        lines.filter { it.isNotBlank() && !it.startsWith("#") }.associate { line ->
            val (word, ml) = line.split('\t')
            word to exp(ml.toDouble() + scale)
        }
    }

    @Test fun `common chat English is common and rare English is not`() {
        val median2Char = 1130.0
        for (word in listOf("ok", "bug", "app", "hello", "wifi", "nice")) assertTrue(word, weights.getValue(word) >= median2Char)
        for (word in listOf("meeting", "appointment", "terminal")) assertTrue(word, (weights[word] ?: 0.0) < median2Char)
        // bug 比 不过（雾凇约 214 万）少得多，ok 比 偶看（6256）多得多。
        assertTrue(weights.getValue("bug") < 2_000_000.0 / 10)
        assertTrue(weights.getValue("ok") > 6256.0 * 10)
    }

    // 12-14 他「该打不出来的中英混输还是打不出来」：词模型没见过的缩写（KTV、KFC）按公开聊天语料 LCCC 的次数算，
    // 权重 = lccc_scale × 次数（和 cyime_mixed_word_counts.tsv 同一把尺子），常用的混输关着也能打出来。
    @Test fun `acronyms the word model never saw get their chat corpus count`() {
        val counts = repoFile("data/cyime_english_lccc_counts.tsv").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.associate { line ->
                val (word, n) = line.split('\t')
                word to n.toLong()
            }
        val scale = repoFile("data/cyime_mixed_word_counts.tsv").readLines()
            .first { it.startsWith("#! lccc_scale\t") }.substringAfter('\t').toDouble()
        assertTrue(counts.keys.all { it == it.lowercase() && it.length >= 2 })
        for (word in listOf("ktv", "kfc", "cp", "gdp")) assertTrue(word, scale * counts.getValue(word) >= 1130.0)
        for (word in listOf("meeting", "appointment", "terminal")) assertTrue(word, scale * (counts[word] ?: 0) < 1130.0)
    }

    @Test fun `keys are lowercase and the file name matches the engine`() {
        assertTrue(weights.keys.all { it == it.lowercase() })
        assertEquals("cyime_english_weights.txt", ChineseSchemas.ENGLISH_WEIGHTS)
    }
}
