package com.kingzcheung.xime.plugin

/**
 * 翻译、AI 改写、AI 回复三个插件的接口设置只存一份（12-14 查重复实现）。
 *
 * 以前每个插件各存一份 API 密钥、接口地址、模型、请求头、星火 APIPassword：同一个密钥要填三遍，
 * 换了一个另两个还是旧的。现在这几个键不管从哪个插件读写，都落在同一个文件 [PREFS] 里；
 * 三个插件的设置页还各有这几个输入框（入口不删），改哪个都是改这一份。
 * 选哪家服务商（provider）、提示词、翻译成什么语言、讯飞机器翻译（只有翻译用）仍是各插件自己的。
 *
 * 旧的几份怎么合（[migrate]）：插件自己的文件里还有这些键时（第一次升级、恢复了旧备份）就搬过来，
 * 几份不一样时用 [PLUGINS] 里排前面、而且填了密钥的那个插件的；一组键一起搬，不会拿 A 的密钥配 B 的地址。
 * 搬完插件文件里就不再有这些键，以后只存一份。
 */
internal object SharedAiConnection {

    /** 共用的那份设置文件（和插件各自的 `plugin_cfg_<插件>` 一样加密存值）。 */
    const val PREFS = "plugin_cfg_shared_ai_connection"

    /** 用共用接口设置的插件。迁移时几份不一样，用排前面的：AI 改写最常用（剪贴板长按「翻译」也走它）。 */
    val PLUGINS = listOf(
        "com.kingzcheung.xime.plugin.ai_rewrite",
        "com.kingzcheung.xime.plugin.translate",
        "com.kingzcheung.xime.plugin.ai_reply",
    )

    /** 一组一起搬；每组第一个键是「这组填了没有」看的那个。 */
    val GROUPS = listOf(
        listOf("apiKey", "baseUrl", "model", "customHeaders"),
        listOf("sparkPassword"),
    )

    val KEYS: Set<String> = GROUPS.flatten().toSet()

    fun isShared(pluginId: String, key: String): Boolean = pluginId in PLUGINS && key in KEYS

    /** 一个设置文件里存着的原样字符串（加密的就是密文；搬的时候不解密，原样搬）。 */
    interface RawStore {
        fun raw(key: String): String?
        fun put(key: String, raw: String)
        fun remove(key: String)
    }

    /**
     * 把插件文件里的接口设置搬进 [shared]。[filled]：存着的这个值算不算填了（读不出但值还在的算，
     * 别的手机的钥匙加密、这台读不出的不算）。返回 true = 动过。
     */
    fun migrate(files: Map<String, RawStore>, shared: RawStore, filled: (String) -> Boolean): Boolean {
        var changed = false
        for (group in GROUPS) {
            val holders = PLUGINS.filter { id -> files[id]?.let { f -> group.any { f.raw(it) != null } } == true }
            if (holders.isEmpty()) continue
            val primary = group.first()
            val winner = holders.firstOrNull { id -> files.getValue(id).raw(primary)?.let(filled) == true }
            val sharedFilled = shared.raw(primary)?.let(filled) == true
            // 插件文件里只剩没填密钥的旧值（比如恢复的旧备份只带了地址），共用那份已经填好了：别拿空的盖掉
            val source = winner ?: holders.first().takeUnless { sharedFilled }
            if (source != null) {
                val from = files.getValue(source)
                for (key in group) {
                    val value = from.raw(key)
                    if (value != null) shared.put(key, value) else shared.remove(key)
                }
            }
            for (id in holders) {
                val file = files.getValue(id)
                group.forEach { file.remove(it) }
            }
            changed = true
        }
        return changed
    }
}
