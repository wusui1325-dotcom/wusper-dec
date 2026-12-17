package com.wusper.dec.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wusper.dec.engine.DecisionAgentEngine
import com.wusper.dec.model.AgentSessionState
import com.wusper.dec.model.AgentState
import com.wusper.dec.model.AppConfig
import com.wusper.dec.service.FloatingOverlayService
import com.wusper.dec.ui.components.FlatInputField
import com.wusper.dec.ui.components.FlatPillButton
import com.wusper.dec.ui.components.FlatSectionBlock
import com.wusper.dec.ui.theme.LocalWusperColors

@Composable
fun HomeScreen(
    config: AppConfig,
    session: AgentSessionState,
    overlayGranted: Boolean,
    accessibilityGranted: Boolean,
    onNavigateModel: () -> Unit,
) {
    val c = LocalWusperColors.current
    val context = LocalContext.current
    var quickTask by remember { mutableStateOf(session.taskPrompt) }

    val isRunning = session.state == AgentState.RUNNING
    val isPaused = session.state == AgentState.PAUSED
    val isActive = isRunning || isPaused

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Floating Overlay Hero Control
        FlatSectionBlock(
            icon = Icons.Rounded.Layers,
            title = "懸浮操作窗",
            helpTitle = "懸浮操作窗",
            helpText = "開啟後會在螢幕側邊顯示黑白懸浮球，隨時點擊即可展開任務輸入框並跨應用執行多輪決策。",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlatPillButton(
                    icon = if (session.overlayRunning) Icons.Rounded.Stop else Icons.Rounded.Layers,
                    label = if (session.overlayRunning) "關閉懸浮窗" else "啟動懸浮窗",
                    primary = !session.overlayRunning,
                    onClick = {
                        if (!overlayGranted) {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}"),
                            )
                            context.startActivity(intent)
                        } else if (session.overlayRunning) {
                            FloatingOverlayService.stop(context)
                        } else {
                            FloatingOverlayService.start(context)
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                if (session.overlayRunning) {
                    FlatPillButton(
                        icon = Icons.Rounded.TouchApp,
                        label = "展開輸入",
                        onClick = { FloatingOverlayService.start(context, expand = true) },
                    )
                }
            }
        }

        // Quick Task Execution Card
        FlatSectionBlock(
            icon = Icons.Rounded.Terminal,
            title = "快速任務",
            helpTitle = "快速任務",
            helpText = "可直接在此啟動多輪任務；若任務需要輸入文字，建議將文字以引號「…」包住以便決策模型準確選取。",
        ) {
            FlatInputField(
                icon = Icons.Rounded.TaskAlt,
                label = "目標指令",
                value = quickTask,
                onValueChange = { quickTask = it },
                placeholder = "例：打開設定並開啟深色模式",
                singleLine = false,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isActive) {
                    FlatPillButton(
                        icon = Icons.Rounded.PlayArrow,
                        label = "開始執行 (${config.maxRounds} 輪)",
                        primary = true,
                        enabled = quickTask.isNotBlank() && config.isApiConfigured && accessibilityGranted,
                        onClick = {
                            if (overlayGranted && !session.overlayRunning) {
                                FloatingOverlayService.start(context)
                            }
                            DecisionAgentEngine.startTask(context, quickTask)
                        },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    FlatPillButton(
                        icon = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        label = if (isPaused) "繼續" else "暫停",
                        onClick = { DecisionAgentEngine.togglePause() },
                        modifier = Modifier.weight(1f),
                    )
                    FlatPillButton(
                        icon = Icons.Rounded.Stop,
                        label = "停止",
                        primary = true,
                        onClick = { DecisionAgentEngine.stopTask() },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Live Telemetry Strip
        FlatSectionBlock(
            icon = Icons.Rounded.TouchApp,
            title = "即時狀態 · ${session.state.label}",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${session.currentRound} / ${session.maxRounds} 輪",
                    color = c.ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = "${session.totalInputTokens} tok",
                    color = c.muted,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Spacer(Modifier.height(8.dp))
            val progress = if (session.maxRounds > 0) {
                (session.currentRound.toFloat() / session.maxRounds.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            LinearProgressIndicator(
                progress = { progress },
                color = c.ink,
                trackColor = c.wash,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(99.dp)),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = session.statusLine,
                color = c.muted,
                fontSize = 12.5.sp,
            )
        }

        // Readiness Checklist (compact 3 tiles)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusChip(
                icon = Icons.Rounded.Layers,
                label = "懸浮窗",
                ok = overlayGranted,
                onClick = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                    )
                    context.startActivity(intent)
                },
                modifier = Modifier.weight(1f),
            )
            StatusChip(
                icon = Icons.Rounded.AccessibilityNew,
                label = "無障礙",
                ok = accessibilityGranted,
                onClick = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                modifier = Modifier.weight(1f),
            )
            StatusChip(
                icon = Icons.Rounded.Key,
                label = "API Key",
                ok = config.isApiConfigured,
                onClick = onNavigateModel,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatusChip(
    icon: ImageVector,
    label: String,
    ok: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalWusperColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(c.wash)
            .border(1.dp, if (ok) c.ink else c.hairline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(if (ok) c.inverseBg else c.surface),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (ok) Icons.Rounded.CheckCircle else icon,
                contentDescription = label,
                tint = if (ok) c.inverseInk else c.muted,
                modifier = Modifier.size(16.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!ok) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = c.muted, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(3.dp))
            }
            Text(
                text = label,
                color = if (ok) c.ink else c.muted,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
