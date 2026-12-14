package com.kingzcheung.xime.plugin

import android.app.Application
import android.content.Context
import com.kingzcheung.xime.plugin.core.config.PluginConfigStore
import com.kingzcheung.xime.util.FileLogger

class PluginConfigStoreImpl(
    private val app: Application,
    private val pluginId: String,
    private val cipher: ValueCipher = SecureValueCipher
) : PluginConfigStore {

    private val prefs: android.content.SharedPreferences =
        app.getSharedPreferences("plugin_cfg_$pluginId", Context.MODE_PRIVATE)

    /** 翻译、AI 改写、AI 回复：接口密钥、地址、模型、请求头存在共用的一份里（见 [SharedAiConnection]）。 */
    private val shared: android.content.SharedPreferences? =
        if (pluginId in SharedAiConnection.PLUGINS) {
            migrateSharedConnection(app, cipher)
            app.getSharedPreferences(SharedAiConnection.PREFS, Context.MODE_PRIVATE)
        } else null

    private fun prefsFor(key: String): android.content.SharedPreferences =
        if (shared != null && key in SharedAiConnection.KEYS) shared else prefs

    override fun get(key: String): String? {
        val stored = prefsFor(key).getString(key, null) ?: return null
        return when (val read = cipher.read(stored)) {
            is ValueCipher.Read.Value -> read.text
            ValueCipher.Read.Broken -> {
                // 日志只记插件和键名，不记值
                FileLogger.w(TAG, "插件配置读不出（不是这台手机的钥匙加密的）：$pluginId/$key")
                null
            }
            is ValueCipher.Read.Unavailable -> {
                FileLogger.w(TAG, "插件配置这会儿读不出，值还在，不许插件覆盖：$pluginId/$key（${read.cause?.javaClass?.simpleName}）")
                null
            }
        }
    }

    override fun isUnreadable(key: String): Boolean {
        val stored = prefsFor(key).getString(key, null) ?: return false
        return cipher.read(stored) is ValueCipher.Read.Unavailable
    }

    override fun set(key: String, value: String) {
        prefsFor(key).edit().putString(key, cipher.encrypt(value)).apply()
    }

    override fun remove(key: String) {
        prefsFor(key).edit().remove(key).apply()
    }

    override fun keys(): Set<String> =
        if (shared == null) prefs.all.keys
        else prefs.all.keys + shared.all.keys.filter { it in SharedAiConnection.KEYS }

    private companion object {
        const val TAG = "PluginConfigStore"

        /** 三个插件文件里还留着接口设置（第一次升级、恢复了旧备份）就搬进共用的一份。 */
        fun migrateSharedConnection(app: Application, cipher: ValueCipher) = synchronized(SharedAiConnection) {
            fun store(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE).let { p ->
                object : SharedAiConnection.RawStore {
                    override fun raw(key: String): String? = p.getString(key, null)
                    override fun put(key: String, raw: String) { p.edit().putString(key, raw).commit() }
                    override fun remove(key: String) { if (p.contains(key)) p.edit().remove(key).commit() }
                }
            }
            val files = SharedAiConnection.PLUGINS.associateWith { store("plugin_cfg_$it") }
            val moved = SharedAiConnection.migrate(files, store(SharedAiConnection.PREFS)) { raw ->
                when (val read = cipher.read(raw)) {
                    is ValueCipher.Read.Value -> read.text.isNotBlank()
                    is ValueCipher.Read.Unavailable -> true
                    ValueCipher.Read.Broken -> false
                }
            }
            // 只记做了这件事，不记值
            if (moved) FileLogger.i(TAG, "AI 插件的接口设置已合成一份（翻译、AI 改写、AI 回复共用）")
        }
    }
}
