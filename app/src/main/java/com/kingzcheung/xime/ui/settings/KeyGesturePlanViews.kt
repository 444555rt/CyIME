package com.kingzcheung.xime.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.ui.i18n.Text
import com.kingzcheung.xime.ui.keyboard.KeyGesturePlan
import com.kingzcheung.xime.ui.keyboard.KeyGestureSample
import com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences
import com.kingzcheung.xime.ui.keyboard.KeyOutcome
import com.kingzcheung.xime.ui.keyboard.KeySlide
import com.kingzcheung.xime.ui.keyboard.SlideKeyboard
import com.kingzcheung.xime.ui.keyboard.keyGestureSample
import com.kingzcheung.xime.ui.keyboard.label
import com.kingzcheung.xime.ui.keyboard.planKeyGestures

/**
 * 设置页画「这个键按下、上滑、下滑、长按各出什么」的地方（他 12-18）：字全由 [planKeyGestures] 算，不手写。
 * 键面画真键（[keyGestureSample]）：上方角标在右上、下方角标在左下，和键盘上一样。
 */
@Composable
internal fun rememberKeyGestureSample(keyboard: SlideKeyboard): KeyGestureSample {
    val version by KeysConfigHelper.configVersion.collectAsState()
    return remember(keyboard, version) { keyGestureSample(keyboard) }
}

/**
 * 固定四行（按下、上滑、下滑、长按），没有的写「无」，弹一排写「弹出 X Y」；有左右滑（合并键选字母、九键拂动）时
 * 再加左右两行，[extra] 是上下左右以外的手势（横扫移光标、打拼音时划笔画）。
 */
@Composable
internal fun KeyGesturePlanCard(
    sample: KeyGestureSample,
    plan: KeyGesturePlan,
    extra: List<Pair<String, String>> = emptyList(),
    tag: String? = null,
    /** 键上不显示的那一角画淡（「上方／下方角标提示」只管显示，照样能输入）。 */
    upperShown: Boolean = true,
    lowerShown: Boolean = true,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally,
        modifier = if (tag != null) Modifier.testTag(tag) else Modifier) {
        SettingsKeyFace(sample.label, plan.drawnUpper, plan.drawnLower, Modifier.size(width = 40.dp, height = 40.dp),
            mainSize = if (sample.label.length > 2) 12.sp else 17.sp, cornerSize = 10.sp,
            upperShown = upperShown, lowerShown = lowerShown)
        Spacer(Modifier.height(4.dp))
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            PlanLine("按下", plan.tap)
            PlanLine("↑上滑", plan.up)
            PlanLine("↓下滑", plan.down)
            PlanLine("长按", plan.longPress)
            plan.left?.let { PlanLine("←左滑", it) }
            plan.right?.let { PlanLine("→右滑", it) }
            extra.forEach { (gesture, result) -> PlanLine(gesture, result) }
        }
    }
}

@Composable
private fun PlanLine(gesture: String, outcome: KeyOutcome) = PlanLine(gesture, outcome.label())

@Composable
private fun PlanLine(gesture: String, result: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(gesture, Modifier.width(40.dp), fontSize = 10.sp, lineHeight = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(result, fontSize = 11.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold)
    }
}

/** 上下左右四个方向以外这组功能还管的手势（不写成说明句，照 [KeySlide] 的名字写一行）。 */
internal fun extraGestures(keyboard: SlideKeyboard, slides: Set<KeySlide>): List<Pair<String, String>> = buildList {
    if (KeySlide.CURSOR in slides) add("←→横扫" to KeySlide.CURSOR.short)
    if (KeySlide.STROKE in slides) add("拼音时划" to KeySlide.STROKE.short)
    if (KeySlide.GLIDE in slides) add("连划几键" to KeySlide.GLIDE.short)
    if (KeySlide.HANDWRITING in slides) add("空闲时写" to KeySlide.HANDWRITING.short)
}

/**
 * 「角标与长按」下面的一张表：四个键盘现在各自的示例键上滑、下滑、长按出什么（三选一管所有键盘，
 * 各键盘的键上滑动又不一样，一张卡说不全，所以四个都列）。
 */
@Composable
internal fun KeyGesturePlanTable(settings: KeyboardInputPreferences) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
        .padding(horizontal = 12.dp, vertical = 8.dp).testTag("key-gesture-plan-table"),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row {
            Text("键盘", Modifier.weight(1.3f), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            listOf("↑上滑", "↓下滑", "长按").forEach {
                Text(it, Modifier.weight(1f), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        SlideKeyboard.entries.forEach { keyboard ->
            val sample = rememberKeyGestureSample(keyboard)
            val plan = settings.planKeyGestures(keyboard, sample)
            Row(Modifier.testTag("key-gesture-plan-row-${keyboard.name.lowercase()}"), verticalAlignment = Alignment.Top) {
                Text(keyboard.rowTitle() + " " + sample.label, Modifier.weight(1.3f), fontSize = 11.sp, lineHeight = 13.sp)
                listOf(plan.up, plan.down, plan.longPress).forEach {
                    Text(it.label(), Modifier.weight(1f), fontSize = 12.sp, lineHeight = 14.sp,
                        color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
