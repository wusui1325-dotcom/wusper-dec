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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wusper.dec.engine.DecisionsApiClient
import com.wusper.dec.model.AppConfig
import com.wusper.dec.model.AuthHeaderMode
import com.wusper.dec.model.ConfigStore
import com.wusper.dec.model.ImageResolution
import com.wusper.dec.model.ProviderPreset
import com.wusper.dec.model.RequestFormat
import com.wusper.dec.ui.components.FlatInputField
import com.wusper.dec.ui.components.FlatPillButton
import com.wusper.dec.ui.components.FlatSectionBlock
import com.wusper.dec.ui.components.FlatSegmentedCapsule
import com.wusper.dec.ui.components.HelpCircleButton
import com.wusper.dec.ui.theme.LocalWusperColors
import kotlinx.coroutines.launch

@Composable
fun ModelConfigScreen(config: AppConfig) {
    val c = LocalWusperColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlatSectionBlock(
            icon = Icons.Rounded.AutoAwesome,
            title = "決策模型預設",
            helpTitle = "為何推薦 Gemini Decision 2？",
            helpText = "Gemini Decision 2 是原生多模態決策模型：0 輸出 token、毫秒級延遲，支援單次傳圖同時判定 noul（布林）、choice（最多 255 選項）與 score（評分）。選擇「其他 / 自訂」時預設採用 Gemini Decision 2 請求格式，亦可隨時切換為 OpenAI 格式。",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ProviderPreset.entries.forEach { preset ->
                    val selected = config.provider == preset
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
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
            }
        }

        FlatSectionBlock(
            icon = Icons.Rounded.Key,
            title = "連線與金鑰 (BYOK)",
            helpTitle = "BYOK 連線設定",
            helpText = "所有金鑰僅儲存在本機 SharedPreferences，絕不上傳第三方伺服器。自訂端點預設使用 Gemini Decision 2 請求格式，亦可切換至 OpenAI 格式（已依官方文件移除 temperature、response_format 等不適用參數）。",
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Code, contentDescription = null, tint = c.muted, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("請求格式", color = c.ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
                HelpCircleButton(
                    title = "請求格式說明",
                    explanation = "• Dec 2（預設）：Google 官方 /v1beta/decisions 格式（model + input + questions）。\n• OpenRouter：OpenRouter 官方 /api/v1/decisions 格式（model + state + questions）。\n• OpenAI：標準 chat/completions 格式，僅保留 model + messages，移除不適用的 temperature 與 response_format。",
                )
            }
            Spacer(Modifier.height(6.dp))
            FlatSegmentedCapsule(
                options = RequestFormat.entries.map { it to it.shortLabel },
                selected = config.requestFormat,
                onSelect = { fmt ->
                    ConfigStore.update(context) { cur ->
                        cur.copy(requestFormat = fmt)
                    }
                },
            )

            Spacer(Modifier.height(12.dp))
            FlatInputField(
                icon = Icons.Rounded.Link,
                label = "端點網址",
                value = config.endpointUrl,
                onValueChange = { v -> ConfigStore.update(context) { it.copy(endpointUrl = v) } },
                placeholder = when (config.requestFormat) {
                    RequestFormat.GEMINI_DECISION_2 -> "https://generativelanguage.googleapis.com/v1beta/decisions"
                    RequestFormat.OPENROUTER_DECISIONS -> "https://openrouter.ai/api/v1/decisions"
                    RequestFormat.OPENAI_COMPAT -> "https://api.openai.com/v1/chat/completions"
                },
            )
            Spacer(Modifier.height(10.dp))
            FlatInputField(
                icon = Icons.Rounded.Hub,
                label = "模型代碼",
                value = config.modelId,
                onValueChange = { v -> ConfigStore.update(context) { it.copy(modelId = v) } },
                placeholder = when (config.requestFormat) {
                    RequestFormat.GEMINI_DECISION_2 -> "gemini-decision-2"
                    RequestFormat.OPENROUTER_DECISIONS -> "google/gemini-decision-2"
                    RequestFormat.OPENAI_COMPAT -> "gpt-4o-mini"
                },
            )
            Spacer(Modifier.height(10.dp))
            FlatInputField(
                icon = Icons.Rounded.Key,
                label = "API Key",
                value = config.apiKey,
                onValueChange = { v -> ConfigStore.update(context) { it.copy(apiKey = v) } },
                placeholder = "貼上金鑰",
                isSecret = !showKey,
                trailing = {
                    Icon(
                        imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = "切換顯示",
                        tint = c.muted,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { showKey = !showKey },
                    )
                },
            )
            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Security, contentDescription = null, tint = c.muted, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("驗證標頭", color = c.ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            FlatSegmentedCapsule(
                options = AuthHeaderMode.entries.map { it to it.label },
                selected = config.authHeaderMode,
                onSelect = { mode -> ConfigStore.update(context) { it.copy(authHeaderMode = mode) } },
            )

            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.HighQuality, contentDescription = null, tint = c.muted, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("畫面解析度", color = c.ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            FlatSegmentedCapsule(
                options = ImageResolution.entries.map { it to it.label },
                selected = config.imageResolution,
                onSelect = { res -> ConfigStore.update(context) { it.copy(imageResolution = res) } },
            )

            Spacer(Modifier.height(14.dp))
            FlatPillButton(
                icon = Icons.Rounded.Speed,
                label = if (testing) "測試中…" else "測試連線",
                primary = true,
                enabled = !testing && config.isApiConfigured,
                onClick = {
                    testing = true
                    testResult = null
                    scope.launch {
                        val res = DecisionsApiClient.testConnection(ConfigStore.config.value)
                        testResult = res.detail
                        testing = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (testResult != null) {
                Spacer(Modifier.height(8.dp))
                Text(testResult.orEmpty(), color = c.muted, fontSize = 12.sp)
            }
        }
    }
}
