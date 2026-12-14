package com.kingzcheung.xime.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import com.kingzcheung.xime.ui.i18n.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.model.*
import com.kingzcheung.xime.speech.AsrModelManager
import com.kingzcheung.xime.speech.SpeechModelCatalog
import com.kingzcheung.xime.speech.SpeechModelSelection
import com.kingzcheung.xime.settings.InputLanguage
import com.kingzcheung.xime.settings.SettingsPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 每种语言一组：用户不选模型（speech-arch-1214）。中文由调度器按已下载的语音包和实测效果定
 * （[AsrModelManager.plannedDictation]），其它语言照旧用语言默认；这里只说明现在怎么认，并给出还没下载、能让识别更准的包。
 */
@Composable
internal fun OfflineModelCard() {
    val context = LocalContext.current
    val manager = remember { AsrModelManager(context) }
    val models by ModelManager.modelsFlow.collectAsState()
    val downloads by ModelManager.downloadStates.collectAsState()
    var ready by remember { mutableStateOf(emptySet<String>()) }
    var plans by remember { mutableStateOf(emptyMap<InputLanguage, com.kingzcheung.xime.speech.SpeechPlan?>()) }
    var refineReady by remember { mutableStateOf(false) }
    var captionsRefined by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { ModelManager.loadFromRemote(context) } }
    LaunchedEffect(models, downloads) {
        ready = withContext(Dispatchers.IO) {
            val packs = SpeechModelSelection.primaryIds.filter { runCatching { manager.selection(it).ready }.getOrDefault(false) }.toSet()
            if (runCatching { manager.isXasrReady() }.getOrDefault(false)) packs + SpeechModelCatalog.XASR else packs
        }
        plans = withContext(Dispatchers.IO) { listOf(InputLanguage.CHINESE, InputLanguage.JAPANESE).associateWith { manager.plannedDictation(it) } }
        refineReady = withContext(Dispatchers.IO) { runCatching { manager.isQwen3Ready() }.getOrDefault(false) }
        captionsRefined = withContext(Dispatchers.IO) { manager.captionRefinerDir("zh") != null }
    }
    fun download(id: String) { ModelManager.getModel(id)?.let { ModelManager.downloadModelInBackground(context, it) } }
    // 没开日语不列「日语语音」（用户 11-22）；韩语语音（#453）同样只在开了韩语时列出。
    val shownLanguages = remember { InputLanguage.speech.filter {
        when (it) {
            InputLanguage.JAPANESE -> com.kingzcheung.xime.settings.LanguagePreferences.japaneseOn(context)
            in InputLanguage.senseVoiceOnly -> it in com.kingzcheung.xime.settings.LanguagePreferences.enabled(context)
            else -> true
        } } }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        shownLanguages.forEach { language ->
            SettingsSection(title = "${language.displayName}语音") {
                Column(Modifier.fillMaxWidth().testTag("speech-language:${language.id}").padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("自动", style = MaterialTheme.typography.bodyLarge)
                    Text(speechPlanSummary(language, plans[language], ready),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val missing = speechPacks(language).filter { it !in ready }
                if (missing.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    missing.forEach { id -> ModelDownloadAction(id, downloads) { download(id) } }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        // 千问（精修）：录音转文字整段精修；字幕要不要也精修由调度器按这台手机的实测速度定，不给开关（speech-arch-1214）。
        SettingsSection(title = "录音转文字") {
            Column(Modifier.fillMaxWidth().settingsSearchAnchor("精修语音包").testTag("speech-refine-row")
                .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("精修", style = MaterialTheme.typography.bodyLarge)
                Text(when {
                    !refineReady -> "录音转文字先出初稿，下载后再整段听一遍、改掉错字。不影响平时语音输入"
                    captionsRefined -> "已下载：录音转文字和实时字幕都会再听一遍、改掉错字"
                    else -> "已下载：录音转文字会整段再听一遍、改掉错字。这台手机算不过来实时字幕，字幕不用它"
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!refineReady) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                ModelDownloadAction(SpeechModelCatalog.QWEN3_ASR_06B, downloads) { download(SpeechModelCatalog.QWEN3_ASR_06B) }
            }
            Spacer(Modifier.height(8.dp))
        }
        Text("按已下载的语音包和实测效果自动安排，下次说话时生效。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 这种语言能用上的语音包（下载后调度器会用到）。 */
internal fun speechPacks(language: InputLanguage): List<String> = when (language) {
    InputLanguage.CHINESE -> listOf(SpeechModelCatalog.PARAFORMER, SpeechModelCatalog.SENSEVOICE, SpeechModelCatalog.XASR)
    InputLanguage.ENGLISH -> listOf(SpeechModelCatalog.PARAFORMER, SpeechModelCatalog.SENSEVOICE)
    InputLanguage.JAPANESE -> listOf(SpeechModelCatalog.ZIPFORMER_JA_INT8, SpeechModelCatalog.SENSEVOICE)
    else -> listOf(SpeechModelCatalog.SENSEVOICE)
}

/** 现在怎么认，用说话的人看得懂的话，不写模型名。 */
internal fun speechPlanSummary(language: InputLanguage, plan: com.kingzcheung.xime.speech.SpeechPlan?, ready: Set<String>): String {
    if (plan != null) {
        // 日语 Zipformer 是整句模型，说话时反复重认出预览，停顿后才定稿。
        val live = if (plan.draft == null) "停顿后出字" else if (language == InputLanguage.JAPANESE) "说话中先出预览，停顿后定稿" else "边说边出字"
        val after = when {
            plan.steps.isEmpty() -> ""
            plan.finalModel == "xasr" -> "，每次停顿和说完后整句再认一遍"
            else -> "，每次停顿后再认一遍，逐字对照着改"
        }
        return live + after
    }
    return when {
        speechPacks(language).none { it in ready } -> "还没有可用的语音包"
        language == InputLanguage.JAPANESE -> "说话中先出预览，停顿后定稿"
        SpeechModelCatalog.PARAFORMER in ready && SpeechModelCatalog.SENSEVOICE in ready && language != InputLanguage.JAPANESE ->
            "边说边出字，每次停顿后再认一遍"
        else -> "停顿后出字"
    }
}

/** Factual file sizes and output timing; do not invent cross-device latency, RAM or accuracy scores. */
internal fun speechModelFacts(id: String): String = when (id) {
    SpeechModelCatalog.PARAFORMER -> "中英 · 边说边出字 · 226 MB"
    SpeechModelCatalog.SENSEVOICE -> "中英日粤韩 · 停顿后出字 · 228 MB"
    SpeechModelCatalog.ZIPFORMER -> "中文 · 边说边出字 · 133 MB"
    SpeechModelCatalog.ZIPFORMER_JA_INT8 -> "日语 · 说话中先出预览 · 153 MB"
    SpeechModelCatalog.ZIPFORMER_JA -> "日语 · 说话中先出预览 · 586 MB"
    SpeechModelCatalog.XASR -> "中英 · 说完整句定稿 · 136 MB"
    SpeechModelCatalog.QWEN3_ASR_06B -> "录音转文字精修 · 838 MB"
    else -> ""
}

/** 语音包的叫法：说它能做什么，不写模型名。 */
internal fun speechPackName(id: String): String = when (id) {
    SpeechModelCatalog.PARAFORMER -> "边说边出字"
    SpeechModelCatalog.SENSEVOICE -> "停顿后校正（中英日粤韩）"
    SpeechModelCatalog.XASR -> "中文定稿更准"
    SpeechModelCatalog.ZIPFORMER_JA_INT8, SpeechModelCatalog.ZIPFORMER_JA -> "日语识别"
    SpeechModelCatalog.ZIPFORMER -> "边说边出字（旧版）"
    SpeechModelCatalog.QWEN3_ASR_06B -> "精修"
    else -> "语音包"
}

@Composable
private fun ModelDownloadAction(id: String, downloads: Map<String, ModelDownloadState>, onDownload: () -> Unit) {
    val name = speechPackName(id)
    when (val state = downloads[id]) {
        is ModelDownloadState.Downloading -> {
            LinearProgressIndicator(progress = { state.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text("「$name」语音包下载中 ${(state.progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
        }
        else -> {
            TextButton(onClick = onDownload, modifier = Modifier.testTag("speech-download:$id")) {
                Text(if (state is ModelDownloadState.Error) "重试下载「$name」语音包"
                    else "下载「$name」语音包 (${speechModelFacts(id).substringAfterLast(" · ")})") }
            if (state is ModelDownloadState.Error) Text(state.message, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun SpeechPunctuationSettings() {
    val context = LocalContext.current
    var autoPunctuation by remember { mutableStateOf(SettingsPreferences.isSttAutoPunctuation(context)) }
    HorizontalDivider(modifier = Modifier.padding(start = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    Row(Modifier.fillMaxWidth().settingsSearchAnchor("自动加标点").testTag("speech-auto-punctuation")
        .toggleable(value = autoPunctuation, role = Role.Switch,
            onValueChange = { autoPunctuation = it; SettingsPreferences.setSttAutoPunctuation(context, it) })
        .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("自动加标点", style = MaterialTheme.typography.bodyLarge)
            Text("按意思自动加标点",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = autoPunctuation, onCheckedChange = null,
            colors = settingsSwitchColors())
    }
    // 只带一部分标点：自动加标点开着时逐项一行开关，默认全开；关掉的那类按「停顿处加空格」留空格或不留。
    if (autoPunctuation) listOf(
        Triple("逗号、顿号、分号", SettingsPreferences::isSttPunctuationComma, SettingsPreferences::setSttPunctuationComma),
        Triple("句号", SettingsPreferences::isSttPunctuationPeriod, SettingsPreferences::setSttPunctuationPeriod),
        Triple("问号、感叹号", SettingsPreferences::isSttPunctuationQuestion, SettingsPreferences::setSttPunctuationQuestion),
        Triple("末尾的标点", SettingsPreferences::isSttPunctuationTrailing, SettingsPreferences::setSttPunctuationTrailing),
    ).forEach { (title, read, write) ->
        var kept by remember(title) { mutableStateOf(read(context)) }
        HorizontalDivider(modifier = Modifier.padding(start = 32.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        Row(Modifier.fillMaxWidth().testTag("speech-auto-punctuation:$title")
            .toggleable(value = kept, role = Role.Switch, onValueChange = { kept = it; write(context, it) })
            .padding(start = 32.dp, top = 12.dp, end = 16.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(when {
                    title == "末尾的标点" -> if (kept) "整段话最后保留句号、问号等标点。" else "整段话最后不带标点，中间的保留。"
                    kept -> "保留模型打的$title。"
                    else -> "不带$title。"
                },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = kept, onCheckedChange = null, colors = settingsSwitchColors())
        }
    }
    var pauseSpace by remember { mutableStateOf(SettingsPreferences.isSttPauseSpace(context)) }
    HorizontalDivider(modifier = Modifier.padding(start = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    Row(Modifier.fillMaxWidth().settingsSearchAnchor("停顿处加空格").testTag("speech-pause-space")
        .toggleable(value = pauseSpace, role = Role.Switch,
            onValueChange = { pauseSpace = it; SettingsPreferences.setSttPauseSpace(context, it) })
        .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("停顿处加空格", style = MaterialTheme.typography.bodyLarge)
            Text(if (pauseSpace) "说话停顿、没加标点的地方空一格。" else "中文里不加空格；英文单词之间照常空一格。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = pauseSpace, onCheckedChange = null, colors = settingsSwitchColors())
    }
}

/** 数字转阿拉伯数字：别人提的需求，默认关(VoiceNumbers)。 */
@Composable
internal fun SpeechNumberSettings() {
    val context = LocalContext.current
    var arabic by remember { mutableStateOf(SettingsPreferences.isSttArabicNumbers(context)) }
    Row(Modifier.fillMaxWidth().settingsSearchAnchor("数字转阿拉伯数字").testTag("speech-arabic-numbers")
        .toggleable(value = arabic, role = Role.Switch,
            onValueChange = { arabic = it; SettingsPreferences.setSttArabicNumbers(context, it) })
        .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("数字转阿拉伯数字", style = MaterialTheme.typography.bodyLarge)
            Text("将口述数字转换为阿拉伯数字，例如 325、3.5、50%",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = arabic, onCheckedChange = null, colors = settingsSwitchColors())
    }
}
