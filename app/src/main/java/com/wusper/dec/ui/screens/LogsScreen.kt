package com.wusper.dec.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wusper.dec.engine.DecisionAgentEngine
import com.wusper.dec.model.ActionType
import com.wusper.dec.model.AgentSessionState
import com.wusper.dec.model.RoundLog
import com.wusper.dec.ui.components.FlatPillButton
import com.wusper.dec.ui.theme.LocalWusperColors

@Composable
fun LogsScreen(session: AgentSessionState) {
    val c = LocalWusperColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.History, contentDescription = null, tint = c.ink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "決策日誌 (${session.logs.size})",
                    color = c.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (session.logs.isNotEmpty()) {
                FlatPillButton(
                    icon = Icons.Rounded.DeleteOutline,
                    label = "清除",
                    onClick = { DecisionAgentEngine.clearLogs() },
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (session.logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.wash)
                    .border(1.dp, c.hairline, RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.History, contentDescription = null, tint = c.muted, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("尚無執行紀錄", color = c.muted, fontSize = 13.sp)
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(session.logs, key = { "${it.roundNumber}_${it.timestampMs}" }) { log ->
                    RoundLogCard(log)
                }
            }
        }
    }
}

@Composable
private fun RoundLogCard(log: RoundLog) {
    val c = LocalWusperColors.current
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.paper)
            .border(1.dp, if (log.error != null) c.ink else c.hairline, RoundedCornerShape(14.dp))
            .clickable { expanded = !expanded }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (log.error != null) Icons.Rounded.ErrorOutline else iconForAction(log.actionType),
                contentDescription = null,
                tint = c.ink,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "R${log.roundNumber}",
                color = c.inverseInk,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(c.inverseBg)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = buildString {
                    append(log.actionType.label)
                    if (log.coarseRegion != null) append(" · ${log.coarseRegion.label}")
                    if (log.fineCellCode != null) append(" ${log.fineCellCode}")
                },
                color = c.ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${log.totalLatencyMs}ms",
                color = c.muted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = c.muted,
                modifier = Modifier.size(16.dp),
            )
        }

        if (log.error != null) {
            Spacer(Modifier.height(6.dp))
            Text(log.error, color = c.ink, fontSize = 12.sp)
        } else if (log.note.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(log.note, color = c.muted, fontSize = 11.5.sp)
        }

        if (expanded) {
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = c.hairline, thickness = 1.dp)
            Spacer(Modifier.height(8.dp))
            if (log.screenX != null && log.screenY != null) {
                Text(
                    text = "座標: (${log.screenX.toInt()}, ${log.screenY.toInt()}) · Token: ${log.totalInputTokens}",
                    color = c.muted,
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
            if (!log.inputText.isNullOrBlank()) {
                Text(
                    text = "輸入: ${log.inputText}",
                    color = c.ink,
                    fontSize = 12.sp,
                )
            }
            Spacer(Modifier.height(4.dp))
            log.subDecisions.forEach { sub ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${sub.stage} [${sub.questionType}]",
                        color = c.muted,
                        fontSize = 11.5.sp,
                    )
                    Text(
                        text = "${sub.outcome} (${(sub.confidence * 100).toInt()}% · ${sub.latencyMs}ms)",
                        color = c.ink,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

private fun iconForAction(action: ActionType): ImageVector = when (action) {
    ActionType.TAP, ActionType.DOUBLE_TAP, ActionType.LONG_PRESS -> Icons.Rounded.TouchApp
    ActionType.INPUT_TEXT -> Icons.Rounded.Keyboard
    ActionType.SWIPE_UP, ActionType.SWIPE_DOWN, ActionType.SWIPE_LEFT, ActionType.SWIPE_RIGHT -> Icons.Rounded.Swipe
    ActionType.PRESS_BACK -> Icons.AutoMirrored.Rounded.ArrowBack
    ActionType.PRESS_HOME -> Icons.Rounded.Home
    ActionType.PRESS_RECENTS -> Icons.Rounded.ViewCarousel
    ActionType.WAIT -> Icons.Rounded.HourglassEmpty
    ActionType.COMPLETE -> Icons.Rounded.CheckCircle
}
