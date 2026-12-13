package com.kingzcheung.xime.speech

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/**
 * 二次校正逐处裁决：首遍（流式 Paraformer，边说边出、用户已经看到的字）和第二遍（SenseVoice）按字对齐，
 * 每一处不同都问一次 SenseVoice 自己的声音证据——把这一处换回首遍的写法，整段在这段录音上的 CTC 概率掉多少
 * （自然对数，`dA`）。掉得多 = 第二遍清楚地听到了自己的写法，用第二遍；几乎不掉 = 两种写法声音上差不多，
 * 第二遍只是凭模型习惯改的，留首遍（用户的原话）。
 *
 * 只裁决两种分歧，其余照旧信第二遍：
 * - 改字：同一处两边字数相同、不超过 2 个字，`dA` 在 (−1, 0]：留首遍；
 * - 删字：第二遍把首遍的字删了，`dA` 在 (−1.5, 0.5]：留首遍。
 * 第二遍补出来的字（首遍漏字）、多字改写、带英文字母的地方都信第二遍（英文另有 [SecondPassGate] 的保护）。
 *
 * 2026-12-13 公开人工标注 8,923 句（WenetSpeech 会议 / 网络、FLEURS、ASCEND 中英混，云端同款模型），
 * 按 id 分两半，一半定阈值、另一半报数：整段替换 字错率 8.99%、改对 4,664 处 / 改坏 1,220 处 →
 * 本裁决 8.85%、4,353 / 751（改坏少 38%，救回 469 处、误挡 311 处）。九键词组模型的分数在「声音拿不准」的
 * 分歧里分不出哪边对（打字语料不像口语），所以不用（voice-fusion-1213）。
 *
 * 声音分数只用设备上每帧留下的前 [SenseVoiceCtc.TOP_K] 个 token，其余 token 按第 K 个的值计，与测评同法。
 * 写法编码不出 token（生僻字、表情等）的地方不裁决，照旧用第二遍。
 */
internal object AcousticFusion {
    const val SUB_LOW = -1.0
    const val SUB_HIGH = 0.0
    const val SUB_MAX_CHARS = 2
    const val DEL_LOW = -1.5
    const val DEL_HIGH = 0.5

    class Decision(val text: String, val regions: Int, val keptFirst: Int)

    /**
     * [first]：首遍原文（流式预览）；[second]：第二遍原文（SenseVoice token 拼成的文字，未清理）；
     * [frames]：第二遍这段录音的帧；[encode]：文字 → SenseVoice token（编码不了返回 null）；
     * [protectedRanges]：[second] 里不许换回的字符区间（如用户词出现的位置），与之相交的分歧照用第二遍。
     */
    fun fuse(
        first: String,
        second: String,
        frames: List<CtcHotwordSearch.Frame>,
        encode: (String) -> IntArray?,
        protectedRanges: List<IntRange> = emptyList(),
        blank: Int = SenseVoiceCtc.BLANK,
    ): Decision {
        if (first.isBlank() || second.isBlank() || frames.isEmpty()) return Decision(second, 0, 0)
        val f = speechUnits(first); val s = speechUnits(second)
        val regions = diffRegions(f.keys, s.keys)
        if (regions.isEmpty()) return Decision(second, 0, 0)
        val candidates = regions.filter { r -> eligible(f, s, r) && !touches(s, r, protectedRanges) }
        if (candidates.isEmpty()) return Decision(second, regions.size, 0)
        val baseIds = encode(second) ?: return Decision(second, regions.size, 0)
        val scorer = CtcScorer(frames, blank)
        val base = scorer.logLikelihood(baseIds)
        if (base == Double.NEGATIVE_INFINITY) return Decision(second, regions.size, 0)
        val keep = ArrayList<Region>()
        for (r in candidates) {
            val ids = encode(splice(first, second, f, s, listOf(r))) ?: continue
            val dA = scorer.logLikelihood(ids) - base
            val deletion = r.s1 == r.s0
            val (low, high) = if (deletion) DEL_LOW to DEL_HIGH else SUB_LOW to SUB_HIGH
            if (dA > low && dA <= high) keep.add(r)
        }
        return Decision(if (keep.isEmpty()) second else splice(first, second, f, s, keep), regions.size, keep.size)
    }

    /** 只裁决删字和短的等长改字；不碰英文字母。 */
    private fun eligible(f: SpeechUnits, s: SpeechUnits, r: Region): Boolean {
        val fn = r.f1 - r.f0; val sn = r.s1 - r.s0
        if (fn == 0) return false                                     // 第二遍补字：信第二遍
        if (sn != 0 && (fn != sn || fn > SUB_MAX_CHARS)) return false   // 多字改写：信第二遍
        val spans = f.keys.subList(r.f0, r.f1) + s.keys.subList(r.s0, r.s1)
        return spans.none { u -> u.any { it in 'a'..'z' } }
    }

    private fun touches(s: SpeechUnits, r: Region, ranges: List<IntRange>): Boolean {
        if (ranges.isEmpty() || r.s1 == r.s0) return false
        val a = s.start[r.s0]; val b = s.end[r.s1 - 1] - 1
        return ranges.any { it.first <= b && a <= it.last }
    }

    /** [second] 里把 [keep] 各处换回 [first] 的字（同 [SecondPassGate.merge] 的拼接，英文词两边补空格）。 */
    internal fun splice(first: String, second: String, f: SpeechUnits, s: SpeechUnits, keep: List<Region>): String {
        val out = StringBuilder(); var pos = 0
        for (r in keep.sortedBy { it.s0 }) {
            val (a0, a1) = if (r.s1 > r.s0) s.start[r.s0] to s.end[r.s1 - 1]
                else (if (r.s0 < s.start.size) s.start[r.s0] else trailingMarkStart(second)).let { it to it }
            out.append(second, pos, a0)
            if (r.f1 > r.f0) {
                val piece = first.substring(f.start[r.f0], f.end[r.f1 - 1])
                if (out.isNotEmpty() && piece.isNotEmpty() && latin(out.last()) && latin(piece.first())) out.append(' ')
                out.append(piece)
                if (piece.isNotEmpty() && a1 < second.length && latin(piece.last()) && latin(second[a1])) out.append(' ')
            }
            pos = a1
        }
        out.append(second, pos, second.length)
        return out.toString()
    }

    private fun latin(c: Char) = c in 'a'..'z' || c in 'A'..'Z'
}

/**
 * CTC 前向算法：一串 token 在这些帧上的总对数概率（所有对齐路径求和）。帧只存前 K 个 token，
 * 不在其中的 token 取第 K 个的值（不会低于真实值）。
 */
internal class CtcScorer(private val frames: List<CtcHotwordSearch.Frame>, private val blank: Int) {
    private fun logp(t: Int, token: Int): Double {
        val f = frames[t]
        if (token == blank) return f.blank.toDouble()
        val ids = f.ids
        for (k in ids.indices) if (ids[k] == token) return f.logp[k].toDouble()
        return f.logp[f.logp.size - 1].toDouble()
    }

    fun logLikelihood(tokens: IntArray): Double {
        val t = frames.size
        if (tokens.isEmpty()) { var s = 0.0; for (i in 0 until t) s += frames[i].blank; return s }
        if (t < tokens.size) return Double.NEGATIVE_INFINITY
        val l = 2 * tokens.size + 1
        val ext = IntArray(l) { if (it % 2 == 0) blank else tokens[it / 2] }
        val skip = BooleanArray(l) { it >= 2 && ext[it] != blank && ext[it] != ext[it - 2] }
        var a = DoubleArray(l) { Double.NEGATIVE_INFINITY }
        var b = DoubleArray(l)
        a[0] = logp(0, ext[0]); a[1] = logp(0, ext[1])
        for (i in 1 until t) {
            for (s in 0 until l) {
                var v = a[s]
                if (s >= 1) v = lse(v, a[s - 1])
                if (skip[s]) v = lse(v, a[s - 2])
                b[s] = if (v == Double.NEGATIVE_INFINITY) v else v + logp(i, ext[s])
            }
            val tmp = a; a = b; b = tmp
        }
        return lse(a[l - 1], a[l - 2])
    }

    private fun lse(x: Double, y: Double): Double {
        if (x == Double.NEGATIVE_INFINITY) return y
        if (y == Double.NEGATIVE_INFINITY) return x
        val m = max(x, y)
        return m + ln(exp(x - m) + exp(y - m))
    }
}
