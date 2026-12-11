package com.kingzcheung.xime.service

/**
 * Rime 引擎初始化故障隔离与有限重试策略（消除 R02 无限 3 秒重试与单个损坏方案锁死整个输入法）：
 * 1. 当用户当前保存的方案（如损坏的导入方案）切换失败时，按内置可靠方案优先序依次尝试降级激活；
 * 2. 引擎初始化连续失败时最多自动退避重试 [MAX_AUTO_RETRIES] 次（第 2 次重试前强制复位部署标记触发资源修复同步），
 *    超出上限后停止后台死循环并在界面立即暴露「重新启动输入法 / 切换输入法」恢复入口。
 */
internal object RimeInitRecoveryPolicy {
    const val MAX_AUTO_RETRIES = 3

    private val SAFE_FALLBACK_ORDER = listOf(
        "rime_ice",
        "t9_pinyin",
        "pinyin_14jian",
        "double_pinyin_flypy",
        "pinyin_simp",
    )

    sealed class RetryDecision {
        data class Retry(
            val attempt: Int,
            val delayMs: Long,
            val forceRedeployRepair: Boolean,
            val statusMessage: String,
        ) : RetryDecision()

        data class Halt(
            val attemptsMade: Int,
            val statusMessage: String,
        ) : RetryDecision()
    }

    fun decideOnFailure(previousFailures: Int, errorSummary: String?): RetryDecision {
        val attempt = previousFailures + 1
        if (attempt <= MAX_AUTO_RETRIES) {
            val delaySec = 3 * attempt
            val forceRepair = attempt == 2
            val msg = if (forceRepair) {
                "词库准备异常，${delaySec} 秒后自动校验修复（第 $attempt/$MAX_AUTO_RETRIES 次）"
            } else {
                "输入准备未完成，${delaySec} 秒后自动重试（第 $attempt/$MAX_AUTO_RETRIES 次）"
            }
            return RetryDecision.Retry(
                attempt = attempt,
                delayMs = delaySec * 1_000L,
                forceRedeployRepair = forceRepair,
                statusMessage = msg,
            )
        }
        val detail = errorSummary?.takeIf { it.isNotBlank() }?.take(60) ?: "未知错误"
        return RetryDecision.Halt(
            attemptsMade = previousFailures,
            statusMessage = "输入引擎初始化失败（$detail）",
        )
    }

    /**
     * 生成方案激活候选链：[preferred] 排首位，随后按内置可靠方案与其余可用方案去重排列。
     */
    fun candidateSchemaOrder(preferred: String, availableSchemas: List<String>): List<String> {
        val ordered = LinkedHashSet<String>()
        if (preferred.isNotBlank()) ordered += preferred
        for (safe in SAFE_FALLBACK_ORDER) {
            if (safe in availableSchemas) ordered += safe
        }
        for (avail in availableSchemas) {
            if (avail.isNotBlank()) ordered += avail
        }
        return ordered.toList()
    }

    /**
     * 依次尝试切换到第一个可正常加载的方案；全部失败时返回 `null`。
     */
    inline fun switchWithFallback(
        preferred: String,
        availableSchemas: List<String>,
        trySwitch: (String) -> Boolean,
    ): String? {
        for (candidate in candidateSchemaOrder(preferred, availableSchemas)) {
            val ok = try {
                trySwitch(candidate)
            } catch (_: Throwable) {
                false
            }
            if (ok) return candidate
        }
        return null
    }
}
