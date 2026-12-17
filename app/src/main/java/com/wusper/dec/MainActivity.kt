package com.wusper.dec

import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wusper.dec.engine.DecisionAgentEngine
import com.wusper.dec.model.ConfigStore
import com.wusper.dec.service.WusperAccessibilityService
import com.wusper.dec.ui.components.BottomCapsuleNavBar
import com.wusper.dec.ui.components.HelpCircleButton
import com.wusper.dec.ui.components.NavTabItem
import com.wusper.dec.ui.screens.EngineConfigScreen
import com.wusper.dec.ui.screens.HomeScreen
import com.wusper.dec.ui.screens.LogsScreen
import com.wusper.dec.ui.screens.ModelConfigScreen
import com.wusper.dec.ui.screens.OnboardingScreen
import com.wusper.dec.ui.theme.LocalWusperColors
import com.wusper.dec.ui.theme.WusperDecTheme

class MainActivity : ComponentActivity() {

    private var permissionRefreshTick by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ConfigStore.init(this)

        setContent {
            val config by ConfigStore.config.collectAsState()
            val session by DecisionAgentEngine.session.collectAsState()
            val accessibilityConnected by WusperAccessibilityService.isConnected.collectAsState()

            val tick = permissionRefreshTick
            val overlayGranted = remember(tick) { Settings.canDrawOverlays(this@MainActivity) }
            val accessibilityGranted = remember(tick, accessibilityConnected) {
                accessibilityConnected || WusperAccessibilityService.isEnabledInSettings(this@MainActivity)
            }

            var showOnboarding by remember(config.onboardingCompleted) {
                mutableStateOf(!config.onboardingCompleted)
            }

            WusperDecTheme(themeMode = config.themeMode) {
                if (showOnboarding) {
                    OnboardingScreen(
                        config = config,
                        overlayGranted = overlayGranted,
                        accessibilityGranted = accessibilityGranted,
                        onRefreshPermissions = { permissionRefreshTick++ },
                        onFinished = { showOnboarding = false },
                    )
                } else {
                    MainShell(
                        overlayGranted = overlayGranted,
                        accessibilityGranted = accessibilityGranted,
                        onReplayOnboarding = { showOnboarding = true },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        permissionRefreshTick++
    }
}

@Composable
private fun MainShell(
    overlayGranted: Boolean,
    accessibilityGranted: Boolean,
    onReplayOnboarding: () -> Unit,
) {
    val c = LocalWusperColors.current
    val config by ConfigStore.config.collectAsState()
    val session by DecisionAgentEngine.session.collectAsState()
    var activeTab by remember { mutableStateOf("home") }

    val navItems = remember {
        listOf(
            NavTabItem("home", "控制", Icons.Rounded.Layers),
            NavTabItem("model", "模型", Icons.Rounded.Hub),
            NavTabItem("engine", "引擎", Icons.Rounded.Tune),
            NavTabItem("logs", "日誌", Icons.Rounded.History),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.paper)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Minimalist Monochrome Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.TouchApp,
                contentDescription = null,
                tint = c.ink,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Wusper Dec",
                color = c.ink,
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = config.modelId.take(18),
                color = c.muted,
                fontSize = 11.5.sp,
            )
            Spacer(Modifier.width(8.dp))
            HelpCircleButton(
                title = "Wusper Dec 運作原理",
                explanation = "啟動懸浮窗後，在任何畫面點擊懸浮球展開輸入框即可下達任務。每輪以決策模型判斷動作類型、5 大區域與 255/256 精準格網，執行後循環直至完成或達輪數上限。",
            )
        }
        HorizontalDivider(color = c.hairline, thickness = 1.dp)

        Box(modifier = Modifier.weight(1f)) {
            when (activeTab) {
                "home" -> HomeScreen(
                    config = config,
                    session = session,
                    overlayGranted = overlayGranted,
                    accessibilityGranted = accessibilityGranted,
                    onNavigateModel = { activeTab = "model" },
                )
                "model" -> ModelConfigScreen(config = config)
                "engine" -> EngineConfigScreen(
                    config = config,
                    onReplayOnboarding = onReplayOnboarding,
                )
                "logs" -> LogsScreen(session = session)
            }
        }

        HorizontalDivider(color = c.hairline, thickness = 1.dp)
        BottomCapsuleNavBar(
            items = navItems,
            selectedId = activeTab,
            onSelect = { activeTab = it },
        )
    }
}
