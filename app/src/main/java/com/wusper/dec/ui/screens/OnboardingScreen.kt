package com.wusper.dec.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wusper.dec.engine.DecisionsApiClient
import com.wusper.dec.model.AppConfig
import com.wusper.dec.model.ConfigStore
import com.wusper.dec.model.ProviderPreset
import com.wusper.dec.model.RequestFormat
import com.wusper.dec.service.FloatingOverlayService
import com.wusper.dec.ui.components.FlatInputField
import com.wusper.dec.ui.components.FlatPillButton
import com.wusper.dec.ui.components.FlatSegmentedCapsule
import com.wusper.dec.ui.components.HelpCircleButton
import com.wusper.dec.ui.theme.LocalWusperColors
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    config: AppConfig,
    overlayGranted: Boolean,
    accessibilityGranted: Boolean,
    onRefreshPermissions: () -> Unit,
    onFinished: () -> Unit,
) {
    val c = LocalWusperColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    var showKey by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { onRefreshPermissions() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.paper)
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        // Step Indicator Pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(4) { idx ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (idx <= step) c.ink else c.hairline),
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            when (step) {
                0 -> {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(c.inverseBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TouchApp,
                            contentDescription = null,
                            tint = c.inverseInk,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Wusper Dec",
                        color = c.ink,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "決策模型驅動 · 懸浮自動操作",
                        color = c.muted,
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(22.dp))
                    OnboardingFeatureChip(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "Gemini Decision 2 模板",
                        help = "原生串接 Gemini Decisions API（0 輸出 token、毫秒級多選與布林決策）；其他自訂端點預設採用 Gemini Decision 2 請求格式，亦可切換為 OpenAI 格式。",
                    )
                    Spacer(Modifier.height(10.dp))
                    OnboardingFeatureChip(
                        icon = Icons.Rounded.GridOn,
                        title = "5 區 → 255/256 格精準點擊",
                        help = "每輪先判定動作類型與螢幕 5 大區（左上／右上／左下／右下／中心），再將該區細分為 255 或 256 格精準定位執行。",
                    )
                    Spacer(Modifier.height(10.dp))
                    OnboardingFeatureChip(
                        icon = Icons.Rounded.Layers,
                        title = "隨時展開懸浮窗（上限 5000 輪）",
                        help = "懸浮球常駐任何應用上方，點擊展開即可輸入任務；預設最多 200 輪，可自由調整至最高 5000 輪。",
                    )
                }

                1 -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = c.ink, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("BYOK 模型設定", color = c.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        HelpCircleButton(
                            title = "BYOK（自備金鑰）",
                            explanation = "金鑰僅儲存在本機，直接呼叫你指定的端點。推薦使用 Google AI Studio 的 Gemini Decision 2；若選擇「其他 / 自訂」，預設沿用 Gemini Decision 2 請求格式，亦可切換為 OpenAI 格式。",
                        )
                    }
                    Spacer(Modifier.height(14.dp))

                    // Provider selector
                    ProviderPreset.entries.forEach { preset ->
                        val selected = config.provider == preset
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) c.inverseBg else c.wash)
                                .border(1.dp, if (selected) c.inverseBg else c.hairline, RoundedCornerShape(14.dp))
                                .clickable {
                                    ConfigStore.update(context) { cur ->
                                        cur.copy(
                                            provider = preset,
                                            requestFormat = preset.defaultRequestFormat,
                                            endpointUrl = preset.defaultUrl.ifBlank { cur.endpointUrl },
                                            modelId = preset.defaultModel,
                                            authHeaderMode = preset.defaultAuthMode,
                                        )
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (preset.recommended) Icons.Rounded.AutoAwesome else Icons.Rounded.Hub,
                                contentDescription = null,
                                tint = if (selected) c.inverseInk else c.ink,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = preset.label,
                                color = if (selected) c.inverseInk else c.ink,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            if (preset.recommended) {
                                Text(
                                    text = "推薦",
                                    color = if (selected) c.ink else c.inverseInk,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(if (selected) c.inverseInk else c.inverseBg)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }

                    if (config.provider == ProviderPreset.OTHER) {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Code, contentDescription = null, tint = c.muted, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("請求格式", color = c.ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(6.dp))
                            HelpCircleButton(
                                title = "自訂端點請求格式",
                                explanation = "預設使用 Gemini Decision 2 請求格式（model + input + questions），亦可切換至 OpenAI 格式（已移除不適用的 temperature 與 response_format 參數）。",
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        FlatSegmentedCapsule(
                            options = listOf(
                                RequestFormat.GEMINI_DECISION_2 to RequestFormat.GEMINI_DECISION_2.shortLabel,
                                RequestFormat.OPENAI_COMPAT to RequestFormat.OPENAI_COMPAT.shortLabel,
                            ),
                            selected = if (config.requestFormat == RequestFormat.OPENAI_COMPAT) {
                                RequestFormat.OPENAI_COMPAT
                            } else {
                                RequestFormat.GEMINI_DECISION_2
                            },
                            onSelect = { fmt ->
                                ConfigStore.update(context) { it.copy(requestFormat = fmt) }
                            },
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    FlatInputField(
                        icon = Icons.Rounded.Link,
                        label = "API 網址",
                        value = config.endpointUrl,
                        onValueChange = { v -> ConfigStore.update(context) { it.copy(endpointUrl = v) } },
                        placeholder = when (config.requestFormat) {
                            RequestFormat.GEMINI_DECISION_2 -> "https://generativelanguage.googleapis.com/v1beta/decisions"
                            RequestFormat.OPENROUTER_DECISIONS -> "https://openrouter.ai/api/v1/decisions"
                            RequestFormat.OPENAI_COMPAT -> "https://api.openai.com/v1/chat/completions"
                        },
                        helpText = "預設填入所選模型的標準端點，亦可自由修改為自架代理或相容網址。",
                    )
                    Spacer(Modifier.height(10.dp))
                    FlatInputField(
                        icon = Icons.Rounded.Hub,
                        label = "模型代碼",
                        value = config.modelId,
                        onValueChange = { v -> ConfigStore.update(context) { it.copy(modelId = v) } },
                        placeholder = "gemini-decision-2",
                    )
                    Spacer(Modifier.height(10.dp))
                    FlatInputField(
                        icon = Icons.Rounded.Key,
                        label = "API Key",
                        value = config.apiKey,
                        onValueChange = { v -> ConfigStore.update(context) { it.copy(apiKey = v) } },
                        placeholder = "貼上你的 API Key",
                        isSecret = !showKey,
                        trailing = {
                            Icon(
                                imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "顯示金鑰",
                                tint = c.muted,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable { showKey = !showKey },
                            )
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    FlatPillButton(
                        icon = Icons.Rounded.Speed,
                        label = if (testing) "測試中…" else "測試連線",
                        enabled = !testing && config.isApiConfigured,
                        onClick = {
                            testing = true
                            testStatus = null
                            scope.launch {
                                val res = DecisionsApiClient.testConnection(ConfigStore.config.value)
                                testStatus = res.detail
                                testing = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (testStatus != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = testStatus.orEmpty(),
                            color = c.muted,
                            fontSize = 12.sp,
                        )
                    }
                }

                2 -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Layers, contentDescription = null, tint = c.ink, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("系統權限", color = c.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(8.dp))
                        HelpCircleButton(
                            title = "為何需要這些權限？",
                            explanation = "懸浮窗用於在任意畫面展開輸入框；無障礙服務用於執行點擊／滑動／輸入與擷取當前畫面；通知用於維持懸浮引擎在背景穩定運作。",
                        )
                    }
                    Spacer(Modifier.height(16.dp))

                    PermissionActionTile(
                        icon = Icons.Rounded.Layers,
                        title = "懸浮窗權限",
                        granted = overlayGranted,
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}"),
                            )
                            context.startActivity(intent)
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    PermissionActionTile(
                        icon = Icons.Rounded.AccessibilityNew,
                        title = "無障礙服務",
                        granted = accessibilityGranted,
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Spacer(Modifier.height(10.dp))
                        PermissionActionTile(
                            icon = Icons.Rounded.Notifications,
                            title = "通知權限",
                            granted = false,
                            actionLabel = "授權",
                            onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        )
                    }
                }

                3 -> {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(c.inverseBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RocketLaunch,
                            contentDescription = null,
                            tint = c.inverseInk,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("準備就緒", color = c.ink, fontSize = 24.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(16.dp))

                    SummaryRow(Icons.Rounded.Hub, "模型", config.modelId.ifBlank { "未設定" })
                    SummaryRow(Icons.Rounded.Code, "格式", config.requestFormat.label)
                    SummaryRow(Icons.Rounded.GridOn, "格網", config.gridMode.label)
                    SummaryRow(Icons.Rounded.Speed, "輪數上限", "${config.maxRounds} 輪")
                    SummaryRow(Icons.Rounded.Layers, "懸浮窗", if (overlayGranted) "已授權" else "待授權")
                    SummaryRow(Icons.Rounded.AccessibilityNew, "無障礙", if (accessibilityGranted) "已連線" else "待開啟")

                    Spacer(Modifier.height(18.dp))
                    if (overlayGranted) {
                        FlatPillButton(
                            icon = Icons.Rounded.Layers,
                            label = "立即啟動懸浮窗並進入",
                            primary = true,
                            onClick = {
                                ConfigStore.update(context) { it.copy(onboardingCompleted = true) }
                                FloatingOverlayService.start(context)
                                onFinished()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (step > 0) {
                FlatPillButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    label = "上一步",
                    onClick = { step-- },
                    modifier = Modifier.weight(1f),
                )
            }
            FlatPillButton(
                icon = if (step < 3) Icons.AutoMirrored.Rounded.ArrowForward else Icons.Rounded.Check,
                label = if (step < 3) "下一步" else "進入主頁",
                primary = true,
                onClick = {
                    if (step < 3) {
                        onRefreshPermissions()
                        step++
                    } else {
                        ConfigStore.update(context) { it.copy(onboardingCompleted = true) }
                        onFinished()
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun OnboardingFeatureChip(
    icon: ImageVector,
    title: String,
    help: String,
) {
    val c = LocalWusperColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.wash)
            .border(1.dp, c.hairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = c.ink, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(title, color = c.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        HelpCircleButton(title = title, explanation = help)
    }
}

@Composable
private fun PermissionActionTile(
    icon: ImageVector,
    title: String,
    granted: Boolean,
    actionLabel: String = "前往設定",
    onClick: () -> Unit,
) {
    val c = LocalWusperColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.wash)
            .border(1.dp, if (granted) c.ink else c.hairline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = c.ink, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(title, color = c.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (granted) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = "已授權", tint = c.ink, modifier = Modifier.size(20.dp))
        } else {
            Text(
                text = actionLabel,
                color = c.inverseInk,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(c.inverseBg)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun SummaryRow(icon: ImageVector, label: String, value: String) {
    val c = LocalWusperColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = c.muted, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, color = c.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = c.ink, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
    }
}
