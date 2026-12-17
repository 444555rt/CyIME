package com.kingzcheung.xime.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kingzcheung.xime.ui.i18n.Text
import com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences
import com.kingzcheung.xime.ui.keyboard.KeySlide
import com.kingzcheung.xime.ui.keyboard.SlideKeyboard
import com.kingzcheung.xime.ui.keyboard.planKeyGestures
import com.kingzcheung.xime.ui.keyboard.toggleKeySlideCard

/**
 * 「按键与手势 › 键上滑动」（他 12-17：不冲突的都可以自由选择；样式沿用原来的图例卡 [IllustratedChoiceCard]，
 * 结构是 12-15 他定的「每类键盘一行，点开在同页展开」）。
 *
 * 每类键盘一行：左边小键盘图、名字、现在开着哪几样；点开是这个键盘能用的几张图例卡（迷你键 + 「手势 → 结果」），可以多选。
 * 和已选的冲突的卡变淡，下面写跟谁冲突；点它就开它，冲突的那几张跟着关（[com.kingzcheung.xime.ui.keyboard.KeySlides.toggle]）。
 * 「关」= 一样都不开。每张卡画示例真键（26 键 w、九键 2、14 键 qw）点了它以后按下、上滑、下滑、长按各出什么，
 * 和键盘同一个函数算（[com.kingzcheung.xime.ui.keyboard.planKeyGestures]），不写说明句（他 12-18）。
 * 搜索名沿用 12-13 的「中文字母键盘滑动」等四个（[searchKey]），设置搜索不用改。
 * 角标卡就是「角标与长按」那三选一和总开关存的地方（12-18）：不勾 = 这个键盘角标长按；「上下滑输入符号」关着时角标卡变淡、点不动。
 */
@Composable
internal fun KeySlideModeToggles(
    settings: KeyboardInputPreferences,
    onChange: (KeyboardInputPreferences) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.testTag("key-slide-mode")) {
        SlideKeyboard.entries.forEachIndexed { index, keyboard ->
            if (index > 0) HorizontalDivider()
            KeySlideKeyboardRow(keyboard, settings, expanded = open == keyboard.name,
                onExpand = { open = if (open == keyboard.name) null else keyboard.name }, onChange = onChange)
        }
    }
}

/** 设置搜索落点：沿用 12-13 的四个名字。 */
internal fun SlideKeyboard.searchKey(): String = when (this) {
    SlideKeyboard.CHINESE_LETTERS -> "中文字母键盘滑动"
    SlideKeyboard.MERGED -> "合并键键盘滑动"
    SlideKeyboard.T9 -> "九键滑动"
    SlideKeyboard.OTHER_LETTERS -> "英文及其他语言键盘滑动"
}

/** 行上的名字（短，不带括号）。 */
internal fun SlideKeyboard.rowTitle(): String = when (this) {
    SlideKeyboard.CHINESE_LETTERS -> "中文 26 键"
    SlideKeyboard.MERGED -> "14 键、17/18 键"
    SlideKeyboard.T9 -> "中文九键"
    SlideKeyboard.OTHER_LETTERS -> "英文及其他语言"
}

/** 行上「现在开着哪几样」：按卡片顺序用 · 连，全关写「关」。 */
internal fun SlideKeyboard.summary(settings: KeyboardInputPreferences): String {
    val on = settings.keySlides[this]
    return if (on.isEmpty()) KeySlide.OFF.short else features.filter { it in on }.joinToString(" · ") { it.short }
}

@Composable
private fun KeySlideKeyboardRow(
    keyboard: SlideKeyboard,
    settings: KeyboardInputPreferences,
    expanded: Boolean,
    onExpand: () -> Unit,
    onChange: (KeyboardInputPreferences) -> Unit,
) {
    val tag = keyboard.name.lowercase()
    Column(Modifier.settingsSearchAnchor(keyboard.searchKey())) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onExpand).testTag("key-slide-row-$tag")
            .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            KeyboardThumb(keyboard)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(keyboard.rowTitle(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(keyboard.summary(settings), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("key-slide-summary-$tag"))
            }
            Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!expanded) return@Column
        val on = settings.keySlides[keyboard]
        val sample = rememberKeyGestureSample(keyboard)
        Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            keyboard.options.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().choiceCardRowHeight(236.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { slide ->
                        val selected = if (slide == KeySlide.OFF) on.isEmpty() else slide in on
                        val clash = if (selected || slide == KeySlide.OFF) emptyList() else keyboard.conflicts(on, slide)
                        // 「上下滑输入符号」关着：四个键盘都没有角标，角标卡点不动，打开总开关才回来（12-18）。
                        val cornerOff = slide == KeySlide.CORNER && !settings.cornerSymbolInput
                        // 卡上四行画「点了这张卡以后」这个键出什么（选着的就是现在）：和键盘同一个函数算（planKeyGestures）。
                        val after = if (selected || cornerOff) settings else settings.toggleKeySlideCard(keyboard, slide)
                        Column(Modifier.weight(1f).fillMaxHeight().alpha(if (clash.isEmpty() && !cornerOff) 1f else 0.5f)) {
                            Box(Modifier.weight(1f)) {
                                IllustratedChoiceCard(slide.short, selected,
                                    onClick = { if (!cornerOff) onChange(settings.toggleKeySlideCard(keyboard, slide)) },
                                    enabled = !cornerOff,
                                    modifier = Modifier.fillMaxSize(), tag = "key-slide-$tag:${slide.name}", illustrationPadding = 3.dp) {
                                    KeyGesturePlanCard(sample, after.planKeyGestures(keyboard, sample),
                                        extraGestures(keyboard, after.keySlides[keyboard]), tag = "key-slide-plan-$tag:${slide.name}")
                                }
                                if (selected) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(16.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(12.dp),
                                        tint = MaterialTheme.colorScheme.onPrimary)
                                }
                            }
                            Text(if (cornerOff) "「上下滑输入符号」关着"
                                else if (clash.isEmpty()) "" else "和" + clash.joinToString("、") { it.short } + "冲突",
                                Modifier.fillMaxWidth().height(28.dp).padding(top = 2.dp), fontSize = 11.sp, lineHeight = 13.sp,
                                color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, maxLines = 2)
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** 行左边的小键盘图：九键画 3×3，其余画两排字母键。 */
@Composable
private fun KeyboardThumb(keyboard: SlideKeyboard) {
    val board = MaterialTheme.colorScheme.surfaceVariant
    val key = MaterialTheme.colorScheme.surface
    val (cols, rows) = when (keyboard) {
        SlideKeyboard.T9 -> 3 to 3
        SlideKeyboard.MERGED -> 5 to 2
        else -> 6 to 2
    }
    Canvas(Modifier.size(width = 44.dp, height = 30.dp).clip(RoundedCornerShape(5.dp)).background(board)) {
        val pad = 3.dp.toPx(); val gap = 2.dp.toPx()
        val w = (size.width - pad * 2 - gap * (cols - 1)) / cols
        val h = (size.height - pad * 2 - gap * (rows - 1)) / rows
        for (r in 0 until rows) for (c in 0 until cols) drawRoundRect(key,
            topLeft = Offset(pad + c * (w + gap), pad + r * (h + gap)), size = androidx.compose.ui.geometry.Size(w, h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()))
    }
}
