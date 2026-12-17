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
import com.kingzcheung.xime.ui.keyboard.toggleKeySlideCard

/**
 * 「按键与手势 › 键上滑动」（他 12-17：不冲突的都可以自由选择；样式沿用原来的图例卡 [IllustratedChoiceCard]，
 * 结构是 12-15 他定的「每类键盘一行，点开在同页展开」）。
 *
 * 每类键盘一行：左边小键盘图、名字、现在开着哪几样；点开是这个键盘能用的几张图例卡（迷你键 + 「手势 → 结果」），可以多选。
 * 和已选的冲突的卡变淡，下面写跟谁冲突；点它就开它，冲突的那几张跟着关（[com.kingzcheung.xime.ui.keyboard.KeySlides.toggle]）。
 * 「关」= 一样都不开。卡片下面一块按开着的组合写清每种手势做什么（[SlideKeyboard.describe]）。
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
        Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            keyboard.options.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().height(172.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { slide ->
                        val selected = if (slide == KeySlide.OFF) on.isEmpty() else slide in on
                        val clash = if (selected || slide == KeySlide.OFF) emptyList() else keyboard.conflicts(on, slide)
                        // 「上下滑输入符号」关着：四个键盘都没有角标，角标卡点不动，打开总开关才回来（12-18）。
                        val cornerOff = slide == KeySlide.CORNER && !settings.cornerSymbolInput
                        Column(Modifier.weight(1f).fillMaxHeight().alpha(if (clash.isEmpty() && !cornerOff) 1f else 0.5f)) {
                            Box(Modifier.weight(1f)) {
                                IllustratedChoiceCard(slide.short, selected,
                                    onClick = { if (!cornerOff) onChange(settings.toggleKeySlideCard(keyboard, slide)) },
                                    enabled = !cornerOff,
                                    modifier = Modifier.fillMaxSize(), tag = "key-slide-$tag:${slide.name}", illustrationPadding = 4.dp) {
                                    KeySlideIllustration(keyboard, slide)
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
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 8.dp).testTag("key-slide-describe-$tag"),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                keyboard.describe(on, settings.cornerSymbolInput,
                    settings.symbolInputMode == com.kingzcheung.xime.ui.keyboard.SymbolInputMode.LONG_PRESS).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            Text("可以多选，冲突的卡变淡，点它会把冲突的那几张关掉。各键盘分开选，互不影响。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

/** 一张卡里的图例：按键盘画（九键画数字键，合并键画两字母键）。 */
@Composable
private fun KeySlideIllustration(keyboard: SlideKeyboard, slide: KeySlide) {
    val t9 = keyboard == SlideKeyboard.T9
    when (slide) {
        KeySlide.CORNER -> {
            SettingsKeyFace(if (t9) "ABC" else "a", "@", "1", Modifier.size(width = 40.dp, height = 44.dp),
                mainSize = if (t9) 13.sp else 18.sp)
            Spacer(Modifier.height(4.dp))
            SlideGestureLine("↑上滑", "@")
            SlideGestureLine("↓下滑", "1")
        }
        KeySlide.CURSOR -> {
            MiniKeyRow(if (t9) listOf("1", "2", "3") else listOf("q", "w", "e", "r", "t"))
            Spacer(Modifier.height(4.dp))
            SlideGestureLine("←→横扫", "光标")
            Spacer(Modifier.height(2.dp))
            Row(Modifier.clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surface).padding(horizontal = 5.dp)) {
                Text("你好", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface)
                Text("|", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text("世界", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface)
            }
        }
        KeySlide.STROKE -> {
            Row(Modifier.clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surface).padding(horizontal = 4.dp)) {
                Text("shi ", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("是 时 事", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface)
            }
            Spacer(Modifier.height(3.dp))
            if (t9) MiniNineKeys(ink = listOf(listOf(Offset(52f, 4f), Offset(46f, 18f), Offset(34f, 32f))))
            else MiniQwerty(ink = listOf(listOf(Offset(52f, 4f), Offset(47f, 20f), Offset(36f, 33f))))
            Spacer(Modifier.height(3.dp))
            SlideGestureLine("划 丿", "失 使")
        }
        KeySlide.HANDWRITING -> {
            MiniQwerty(ink = listOf(
                listOf(Offset(40f, 2f), Offset(38f, 18f), Offset(26f, 34f)),
                listOf(Offset(39f, 15f), Offset(46f, 26f), Offset(56f, 34f)),
            ))
            Spacer(Modifier.height(4.dp))
            SlideGestureLine("在键上写", "人")
        }
        KeySlide.GLIDE -> {
            when (keyboard) {
                SlideKeyboard.T9 -> {
                    MiniNineKeys(inkKeys = "64426")
                    Spacer(Modifier.height(4.dp))
                    SlideGestureLine("划过 64426", "你好")
                }
                SlideKeyboard.OTHER_LETTERS -> {
                    MiniQwerty(inkKeys = "hello")
                    Spacer(Modifier.height(4.dp))
                    SlideGestureLine("划过 hello", "hello")
                }
                else -> {
                    MiniQwerty(inkKeys = "nihao")
                    Spacer(Modifier.height(4.dp))
                    SlideGestureLine("划过 nihao", "你好")
                }
            }
        }
        KeySlide.KEY_LETTERS -> if (t9) {
            SettingsKeyFace("ABC", null, null, Modifier.size(width = 40.dp, height = 40.dp), mainSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            SlideGestureLine("←左", "A")
            SlideGestureLine("↑上", "B")
            SlideGestureLine("→右", "C")
        } else {
            SettingsKeyFace("qw", null, null, Modifier.size(width = 44.dp, height = 40.dp), mainSize = 16.sp)
            Spacer(Modifier.height(4.dp))
            SlideGestureLine("←左滑", "q")
            SlideGestureLine("→右滑", "w")
        }
        KeySlide.OFF -> {
            MiniQwerty(inkKeys = "as")
            Spacer(Modifier.height(4.dp))
            SlideGestureLine("滑到 s 松手", "s")
            SlideGestureLine("长按", "@ 1")
        }
    }
}

@Composable
private fun SlideGestureLine(gesture: String, result: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(gesture, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text("→", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(result, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun MiniKeyRow(keys: List<String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        keys.forEach { k ->
            Box(Modifier.size(width = 14.dp, height = 18.dp).clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(3.dp)),
                contentAlignment = Alignment.Center) {
                Text(k, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

private val QWERTY_ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
private val QWERTY_OFFSET = listOf(0f, 4f, 12f)
private const val MINI_KEY_W = 7.2f
private const val MINI_KEY_H = 10.5f
private const val MINI_GAP = 0.6f
private const val MINI_ROW_GAP = 2f

/** 迷你 26 键（宽 78dp、高 36dp）；[inkKeys] 按字母连一笔（滑行轨迹），[ink] 是 dp 坐标的笔迹（手写、笔画）。 */
@Composable
private fun MiniQwerty(inkKeys: String = "", ink: List<List<Offset>> = emptyList()) {
    val centers = buildMap {
        QWERTY_ROWS.forEachIndexed { r, row -> row.forEachIndexed { i, c ->
            put(c, Offset(QWERTY_OFFSET[r] + i * (MINI_KEY_W + MINI_GAP) + MINI_KEY_W / 2, r * (MINI_KEY_H + MINI_ROW_GAP) + MINI_KEY_H / 2))
        } }
    }
    MiniKeysWithInk(width = 78.dp, height = 36.dp,
        keys = QWERTY_ROWS.flatMapIndexed { r, row -> row.mapIndexed { i, c ->
            Triple(c.toString(), Offset(QWERTY_OFFSET[r] + i * (MINI_KEY_W + MINI_GAP), r * (MINI_KEY_H + MINI_ROW_GAP)),
                androidx.compose.ui.geometry.Size(MINI_KEY_W, MINI_KEY_H))
        } },
        strokes = (if (inkKeys.isEmpty()) emptyList() else listOf(inkKeys.mapNotNull { centers[it] })) + ink,
        startDot = inkKeys.isNotEmpty())
}

/** 迷你九键（3×3，1–9）。 */
@Composable
private fun MiniNineKeys(inkKeys: String = "", ink: List<List<Offset>> = emptyList()) {
    val w = 22f; val h = 10.5f; val gap = 2f
    fun origin(d: Int) = Offset(((d - 1) % 3) * (w + gap), ((d - 1) / 3) * (h + gap))
    MiniKeysWithInk(width = 70.dp, height = 36.dp,
        keys = (1..9).map { Triple(it.toString(), origin(it), androidx.compose.ui.geometry.Size(w, h)) },
        strokes = (if (inkKeys.isEmpty()) emptyList() else listOf(inkKeys.map { origin(it.digitToInt()) + Offset(w / 2, h / 2) })) + ink,
        startDot = inkKeys.isNotEmpty())
}

/** 画几个键（dp 坐标）再在上面画笔迹（主题强调色，半透明）。 */
@Composable
private fun MiniKeysWithInk(
    width: Dp, height: Dp,
    keys: List<Triple<String, Offset, androidx.compose.ui.geometry.Size>>,
    strokes: List<List<Offset>>,
    startDot: Boolean,
) {
    val inkColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
    Box(Modifier.size(width, height)) {
        keys.forEach { (label, at, size) ->
            Box(Modifier.offset(at.x.dp, at.y.dp).size(size.width.dp, size.height.dp).clip(RoundedCornerShape(1.5.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(0.4.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(1.5.dp)),
                contentAlignment = Alignment.Center) {
                Text(label, fontSize = 6.sp, lineHeight = 6.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Canvas(Modifier.size(width, height).semantics { role = Role.Image }) {
            strokes.filter { it.size >= 2 }.forEach { points ->
                val path = Path().apply {
                    moveTo(points[0].x.dp.toPx(), points[0].y.dp.toPx())
                    points.drop(1).forEach { lineTo(it.x.dp.toPx(), it.y.dp.toPx()) }
                }
                drawPath(path, inkColor, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            if (startDot) strokes.firstOrNull()?.firstOrNull()?.let {
                drawCircle(inkColor, radius = 2.4.dp.toPx(), center = Offset(it.x.dp.toPx(), it.y.dp.toPx()))
            }
        }
    }
}
