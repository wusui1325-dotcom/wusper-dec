package com.wusper.dec.model

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

enum class RequestFormat(
    val id: String,
    val label: String,
    val shortLabel: String,
) {
    GEMINI_DECISION_2(
        id = "gemini_decision_2",
        label = "Gemini Dec 2 格式",
        shortLabel = "Dec 2",
    ),
    OPENROUTER_DECISIONS(
        id = "openrouter_decisions",
        label = "OpenRouter 決策格式",
        shortLabel = "OpenRouter",
    ),
    OPENAI_COMPAT(
        id = "openai_compat",
        label = "OpenAI 格式",
        shortLabel = "OpenAI",
    );

    val isDecisionsProtocol: Boolean
        get() = this != OPENAI_COMPAT

    companion object {
        fun fromId(id: String?): RequestFormat =
            entries.firstOrNull { it.id == id } ?: GEMINI_DECISION_2
    }
}

enum class ProviderPreset(
    val id: String,
    val label: String,
    val defaultUrl: String,
    val defaultModel: String,
    val defaultAuthMode: AuthHeaderMode,
    val defaultRequestFormat: RequestFormat,
    val recommended: Boolean = false,
) {
    GEMINI_DECISION_2(
        id = "gemini_decision_2",
        label = "Gemini Decision 2",
        defaultUrl = "https://generativelanguage.googleapis.com/v1beta/decisions",
        defaultModel = "gemini-decision-2",
        defaultAuthMode = AuthHeaderMode.X_GOOG_API_KEY,
        defaultRequestFormat = RequestFormat.GEMINI_DECISION_2,
        recommended = true,
    ),
    GEMINI_DECISION_1(
        id = "gemini_decision_1",
        label = "Gemini Decision 1",
        defaultUrl = "https://generativelanguage.googleapis.com/v1beta/decisions",
        defaultModel = "gemini-decision-1",
        defaultAuthMode = AuthHeaderMode.X_GOOG_API_KEY,
        defaultRequestFormat = RequestFormat.GEMINI_DECISION_2,
    ),
    OPENROUTER_DECISION_2(
        id = "openrouter_decision_2",
        label = "OpenRouter Dec 2",
        defaultUrl = "https://openrouter.ai/api/v1/decisions",
        defaultModel = "google/gemini-decision-2",
        defaultAuthMode = AuthHeaderMode.BEARER,
        defaultRequestFormat = RequestFormat.OPENROUTER_DECISIONS,
    ),
    OTHER(
        id = "other",
        label = "其他 / 自訂",
        defaultUrl = "",
        defaultModel = "gemini-decision-2",
        defaultAuthMode = AuthHeaderMode.BEARER,
        defaultRequestFormat = RequestFormat.GEMINI_DECISION_2,
    );

    companion object {
        fun fromId(id: String?): ProviderPreset = when (id) {
            "custom_decisions", "custom_openai" -> OTHER
            else -> entries.firstOrNull { it.id == id } ?: GEMINI_DECISION_2
        }
    }
}

enum class AuthHeaderMode(val id: String, val label: String) {
    X_GOOG_API_KEY("x_goog_api_key", "x-goog-api-key"),
    BEARER("bearer", "Bearer Token");

    companion object {
        fun fromId(id: String?): AuthHeaderMode =
            entries.firstOrNull { it.id == id } ?: X_GOOG_API_KEY
    }
}

enum class GridMode(
    val id: String,
    val label: String,
    val cols: Int,
    val rows: Int,
) {
    GRID_255("grid_255", "255 格 (15×17)", 15, 17),
    GRID_256("grid_256", "256 格 (16×16)", 16, 16);

    val totalCells: Int get() = cols * rows

    companion object {
        fun fromId(id: String?): GridMode =
            entries.firstOrNull { it.id == id } ?: GRID_255
    }
}

enum class ImageResolution(val id: String, val label: String, val maxDimPx: Int) {
    LOW("low", "低", 640),
    MEDIUM("medium", "中", 840),
    HIGH("high", "高", 1200);

    companion object {
        fun fromId(id: String?): ImageResolution =
            entries.firstOrNull { it.id == id } ?: MEDIUM
    }
}

enum class ThemeMode(val id: Int, val label: String) {
    SYSTEM(0, "系統"),
    LIGHT(1, "亮白"),
    DARK(2, "純黑");

    companion object {
        fun fromId(id: Int): ThemeMode = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

data class AppConfig(
    val provider: ProviderPreset = ProviderPreset.GEMINI_DECISION_2,
    val requestFormat: RequestFormat = ProviderPreset.GEMINI_DECISION_2.defaultRequestFormat,
    val endpointUrl: String = ProviderPreset.GEMINI_DECISION_2.defaultUrl,
    val modelId: String = ProviderPreset.GEMINI_DECISION_2.defaultModel,
    val apiKey: String = "",
    val authHeaderMode: AuthHeaderMode = ProviderPreset.GEMINI_DECISION_2.defaultAuthMode,
    val maxRounds: Int = 200,
    val gridMode: GridMode = GridMode.GRID_255,
    val confidenceThreshold: Float = 0.30f,
    val microZoomEnabled: Boolean = false,
    val stepDelayMs: Long = 300L,
    val imageResolution: ImageResolution = ImageResolution.MEDIUM,
    val showTapMarker: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val onboardingCompleted: Boolean = false,
    val quickSnippets: List<String> = emptyList(),
) {
    val isApiConfigured: Boolean
        get() = endpointUrl.isNotBlank() && modelId.isNotBlank() && apiKey.isNotBlank()
}

object ConfigStore {
    private const val PREFS_NAME = "wusper_dec_config_v1"
    private const val KEY_PROVIDER = "provider"
    private const val KEY_REQUEST_FORMAT = "request_format"
    private const val KEY_ENDPOINT = "endpoint"
    private const val KEY_MODEL = "model"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_AUTH_MODE = "auth_mode"
    private const val KEY_MAX_ROUNDS = "max_rounds"
    private const val KEY_GRID_MODE = "grid_mode"
    private const val KEY_CONFIDENCE = "confidence"
    private const val KEY_MICRO_ZOOM = "micro_zoom"
    private const val KEY_STEP_DELAY = "step_delay"
    private const val KEY_RESOLUTION = "resolution"
    private const val KEY_TAP_MARKER = "tap_marker"
    private const val KEY_THEME = "theme"
    private const val KEY_ONBOARDING = "onboarding"
    private const val KEY_SNIPPETS = "snippets"

    private val _config = MutableStateFlow(AppConfig())
    val config: StateFlow<AppConfig> = _config.asStateFlow()

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val rawProviderId = prefs.getString(KEY_PROVIDER, null)
            val provider = ProviderPreset.fromId(rawProviderId)
            val savedFormatId = prefs.getString(KEY_REQUEST_FORMAT, null)
            val requestFormat = when {
                savedFormatId != null -> RequestFormat.fromId(savedFormatId)
                rawProviderId == "custom_openai" -> RequestFormat.OPENAI_COMPAT
                else -> provider.defaultRequestFormat
            }
            val snippetsJson = prefs.getString(KEY_SNIPPETS, "[]") ?: "[]"
            val snippets = runCatching {
                val arr = JSONArray(snippetsJson)
                List(arr.length()) { i -> arr.optString(i) }.filter { it.isNotBlank() }
            }.getOrDefault(emptyList())

            _config.value = AppConfig(
                provider = provider,
                requestFormat = requestFormat,
                endpointUrl = prefs.getString(KEY_ENDPOINT, provider.defaultUrl) ?: provider.defaultUrl,
                modelId = prefs.getString(KEY_MODEL, provider.defaultModel) ?: provider.defaultModel,
                apiKey = prefs.getString(KEY_API_KEY, "") ?: "",
                authHeaderMode = AuthHeaderMode.fromId(prefs.getString(KEY_AUTH_MODE, provider.defaultAuthMode.id)),
                maxRounds = prefs.getInt(KEY_MAX_ROUNDS, 200).coerceIn(10, 5000),
                gridMode = GridMode.fromId(prefs.getString(KEY_GRID_MODE, null)),
                confidenceThreshold = prefs.getFloat(KEY_CONFIDENCE, 0.30f).coerceIn(0.15f, 0.85f),
                microZoomEnabled = prefs.getBoolean(KEY_MICRO_ZOOM, false),
                stepDelayMs = prefs.getLong(KEY_STEP_DELAY, 300L).coerceIn(100L, 3000L),
                imageResolution = ImageResolution.fromId(prefs.getString(KEY_RESOLUTION, null)),
                showTapMarker = prefs.getBoolean(KEY_TAP_MARKER, true),
                themeMode = ThemeMode.fromId(prefs.getInt(KEY_THEME, 0)),
                onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING, false),
                quickSnippets = snippets,
            )
            initialized = true
        }
    }

    fun update(context: Context, transform: (AppConfig) -> AppConfig) {
        init(context)
        val next = transform(_config.value).let { c ->
            c.copy(
                maxRounds = c.maxRounds.coerceIn(10, 5000),
                confidenceThreshold = c.confidenceThreshold.coerceIn(0.15f, 0.85f),
                stepDelayMs = c.stepDelayMs.coerceIn(100L, 3000L),
            )
        }
        _config.value = next
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = JSONArray()
        next.quickSnippets.forEach { arr.put(it) }
        prefs.edit()
            .putString(KEY_PROVIDER, next.provider.id)
            .putString(KEY_REQUEST_FORMAT, next.requestFormat.id)
            .putString(KEY_ENDPOINT, next.endpointUrl)
            .putString(KEY_MODEL, next.modelId)
            .putString(KEY_API_KEY, next.apiKey)
            .putString(KEY_AUTH_MODE, next.authHeaderMode.id)
            .putInt(KEY_MAX_ROUNDS, next.maxRounds)
            .putString(KEY_GRID_MODE, next.gridMode.id)
            .putFloat(KEY_CONFIDENCE, next.confidenceThreshold)
            .putBoolean(KEY_MICRO_ZOOM, next.microZoomEnabled)
            .putLong(KEY_STEP_DELAY, next.stepDelayMs)
            .putString(KEY_RESOLUTION, next.imageResolution.id)
            .putBoolean(KEY_TAP_MARKER, next.showTapMarker)
            .putInt(KEY_THEME, next.themeMode.id)
            .putBoolean(KEY_ONBOARDING, next.onboardingCompleted)
            .putString(KEY_SNIPPETS, arr.toString())
            .apply()
    }
}
