package com.wusper.dec.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wusper.dec.model.AppConfig
import com.wusper.dec.model.ConfigStore
import com.wusper.dec.model.GridMode
import com.wusper.dec.model.ThemeMode
import com.wusper.dec.ui.components.FlatInputField
import com.wusper.dec.ui.components.FlatPillButton
import com.wusper.dec.ui.components.FlatSectionBlock
import com.wusper.dec.ui.components.FlatSegmentedCapsule
import com.wusper.dec.ui.components.FlatToggleRow
import com.wusper.dec.ui.components.HelpCircleButton
import com.wusper.dec.ui.theme.LocalWusperColors
import kotlin.math.roundToInt

@Composable
fun EngineConfigScreen(
    config: AppConfig,
    onReplayOnboarding: () -> Unit,
) {
    val c = LocalWusperColors.current
    val context = LocalContext.current
    var snippetDraft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Max Rounds (default 200, up to 5000)
        FlatSectionBlock(
            icon = Icons.Rounded.Loop,
            title = "最大輪數上限",
            helpTitle = "最大輪數（預設 200，上限 5000）",
            helpText = "每輪以並行決策先一次完成「動作路由＋5 大區定位」，再執行 255/256 格精準定位與操作。達上限或模型判定任務完成時自動停止。",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${config.maxRounds} 輪",
                    color = c.ink,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(50, 200, 1000, 5000).forEach { preset ->
                        val active = config.maxRounds == preset
                        Text(
                            text = preset.toString(),
                            color = if (active) c.inverseInk else c.ink,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(if (active) c.inverseBg else c.wash)
                                .border(1.dp, if (active) c.inverseBg else c.hairline, RoundedCornerShape(99.dp))
                                .clickable { ConfigStore.update(context) { it.copy(maxRounds = preset) } }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
            Slider(
                value = config.maxRounds.toFloat(),
                onValueChange = { v ->
                    val snapped = ((v / 10f).roundToInt() * 10).coerceIn(10, 5000)
                    ConfigStore.update(context) { it.copy(maxRounds = snapped) }
                },
                valueRange = 10f..5000f,
                colors = SliderDefaults.colors(
                    thumbColor = c.ink,
                    activeTrackColor = c.ink,
                    inactiveTrackColor = c.wash,
                ),
            )
        }

        // Spatial Grid & Precision Logic
        FlatSectionBlock(
            icon = Icons.Rounded.GridOn,
            title = "空間格網與決策邏輯",
            helpTitle = "255 格 vs 256 格",
            helpText = "Gemini Decision 2 單次 choice 最多支援 255 個選項，因此 255 格（15×17）可在單次請求完成精準定位（最快）；256 格（16×16）會自動分上下半區 128 格兩段判定。",
        ) {
            FlatSegmentedCapsule(
                options = GridMode.entries.map { it to it.label },
                selected = config.gridMode,
                onSelect = { mode -> ConfigStore.update(context) { it.copy(gridMode = mode) } },
            )
            Spacer(Modifier.height(12.dp))

            FlatToggleRow(
                icon = Icons.Rounded.CenterFocusStrong,
                label = "低信心微距複核 (3×3)",
                checked = config.microZoomEnabled,
                onCheckedChange = { v -> ConfigStore.update(context) { it.copy(microZoomEnabled = v) } },
                helpText = "預設關閉以維持極速。開啟後，當 255/256 格信心低於門檻時，會多花一次請求放大 3×3 九宮格二次複核。",
            )
            FlatToggleRow(
                icon = Icons.Rounded.MyLocation,
                label = "顯示點擊準星",
                checked = config.showTapMarker,
                onCheckedChange = { v -> ConfigStore.update(context) { it.copy(showTapMarker = v) } },
                helpText = "執行點擊時於目標座標非阻塞閃現極簡黑白準星，方便觀察落點且不拖慢速度。",
            )

            if (config.microZoomEnabled) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = c.muted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "複核門檻 ${(config.confidenceThreshold * 100).roundToInt()}%",
                        color = c.ink,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(6.dp))
                    HelpCircleButton(
                        title = "複核信心門檻",
                        explanation = "精準格網回傳的最高機率若低於此門檻，即觸發 3×3 微距二次定位。",
                    )
                }
                Slider(
                    value = config.confidenceThreshold,
                    onValueChange = { v -> ConfigStore.update(context) { it.copy(confidenceThreshold = v) } },
                    valueRange = 0.15f..0.85f,
                    colors = SliderDefaults.colors(
                        thumbColor = c.ink,
                        activeTrackColor = c.ink,
                        inactiveTrackColor = c.wash,
                    ),
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Timer, contentDescription = null, tint = c.muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "輪間等待 ${config.stepDelayMs} ms",
                    color = c.ink,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Slider(
                value = config.stepDelayMs.toFloat(),
                onValueChange = { v ->
                    val ms = ((v / 50f).roundToInt() * 50L).coerceIn(100L, 3000L)
                    ConfigStore.update(context) { it.copy(stepDelayMs = ms) }
                },
                valueRange = 100f..3000f,
                colors = SliderDefaults.colors(
                    thumbColor = c.ink,
                    activeTrackColor = c.ink,
                    inactiveTrackColor = c.wash,
                ),
            )
        }

        // Quick Text Snippets for zero-output-token INPUT_TEXT
        FlatSectionBlock(
            icon = Icons.Rounded.TextFields,
            title = "常用輸入片段",
            helpTitle = "常用輸入片段",
            helpText = "純決策模型不產生自由文字；除了自動從任務指令擷取引號文字外，這裡的常用片段也會作為輸入動作的候選清單供模型挑選。",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlatInputField(
                    icon = Icons.Rounded.TextFields,
                    label = "新增片段",
                    value = snippetDraft,
                    onValueChange = { snippetDraft = it },
                    placeholder = "例：常用搜尋詞、信箱",
                    modifier = Modifier.weight(1f),
                )
                FlatPillButton(
                    icon = Icons.Rounded.Add,
                    label = "加入",
                    primary = true,
                    enabled = snippetDraft.isNotBlank(),
                    onClick = {
                        val clean = snippetDraft.trim()
                        if (clean.isNotBlank()) {
                            ConfigStore.update(context) { cur ->
                                cur.copy(quickSnippets = (cur.quickSnippets + clean).distinct().take(20))
                            }
                            snippetDraft = ""
                        }
                    },
                )
            }
            if (config.quickSnippets.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    config.quickSnippets.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(c.wash)
                                .border(1.dp, c.hairline, RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(item, color = c.ink, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "移除",
                                tint = c.muted,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable {
                                        ConfigStore.update(context) { cur ->
                                            cur.copy(quickSnippets = cur.quickSnippets.filterNot { it == item })
                                        }
                                    },
                            )
                        }
                    }
                }
            }
        }

        // Theme & Onboarding
        FlatSectionBlock(
            icon = Icons.Rounded.Contrast,
            title = "外觀與引導",
        ) {
            FlatSegmentedCapsule(
                options = ThemeMode.entries.map { it to it.label },
                selected = config.themeMode,
                onSelect = { m -> ConfigStore.update(context) { it.copy(themeMode = m) } },
            )
            Spacer(Modifier.height(12.dp))
            FlatPillButton(
                icon = Icons.Rounded.RestartAlt,
                label = "重播初次使用引導",
                onClick = onReplayOnboarding,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
