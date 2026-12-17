package com.wusper.dec.model

enum class CoarseRegion(
    val id: String,
    val label: String,
    val leftFrac: Float,
    val topFrac: Float,
    val rightFrac: Float,
    val bottomFrac: Float,
) {
    TOP_LEFT("top_left", "左上", 0.0f, 0.0f, 0.55f, 0.55f),
    TOP_RIGHT("top_right", "右上", 0.45f, 0.0f, 1.0f, 0.55f),
    BOTTOM_LEFT("bottom_left", "左下", 0.0f, 0.45f, 0.55f, 1.0f),
    BOTTOM_RIGHT("bottom_right", "右下", 0.45f, 0.45f, 1.0f, 1.0f),
    CENTER("center", "中心", 0.225f, 0.225f, 0.775f, 0.775f);

    companion object {
        fun fromId(id: String?): CoarseRegion =
            entries.firstOrNull { it.id == id } ?: CENTER
    }
}

enum class ActionType(
    val id: String,
    val label: String,
    val requiresTargetPoint: Boolean,
) {
    // Positional touch & gesture actions
    TAP("tap", "點擊", true),
    DOUBLE_TAP("double_tap", "雙擊", true),
    LONG_PRESS("long_press", "長按", true),
    DRAG_UP("drag_up", "向上拖曳", true),
    DRAG_DOWN("drag_down", "向下拖曳", true),
    DRAG_LEFT("drag_left", "向左拖曳", true),
    DRAG_RIGHT("drag_right", "向右拖曳", true),
    PINCH_ZOOM_IN("pinch_zoom_in", "雙指放大", true),
    PINCH_ZOOM_OUT("pinch_zoom_out", "雙指縮小", true),

    // Text & clipboard actions
    INPUT_TEXT("input_text", "輸入文字", true),
    CLEAR_TEXT("clear_text", "清空欄位", true),
    PASTE_TEXT("paste_text", "貼上文字", true),
    COPY_TEXT("copy_text", "複製文字", false),
    SUBMIT_ENTER("submit_enter", "送出／搜尋", false),

    // Global scroll & navigation actions
    SWIPE_UP("swipe_up", "上滑捲動", false),
    SWIPE_DOWN("swipe_down", "下滑捲動", false),
    SWIPE_LEFT("swipe_left", "左滑翻頁", false),
    SWIPE_RIGHT("swipe_right", "右滑返回", false),
    SCROLL_TO_TOP("scroll_to_top", "捲至頂部", false),
    SCROLL_TO_BOTTOM("scroll_to_bottom", "捲至底部", false),

    // System & hardware-equivalent actions
    PRESS_BACK("press_back", "系統返回", false),
    PRESS_HOME("press_home", "返回主頁", false),
    PRESS_RECENTS("press_recents", "多工視窗", false),
    OPEN_NOTIFICATIONS("open_notifications", "展開通知欄", false),
    OPEN_QUICK_SETTINGS("open_quick_settings", "快速設定", false),
    DISMISS_KEYBOARD("dismiss_keyboard", "收起鍵盤", false),
    TAKE_SCREENSHOT("take_screenshot", "系統截圖", false),

    // Flow control
    WAIT("wait", "等待載入", false),
    COMPLETE("complete", "任務完成", false);

    companion object {
        fun fromId(id: String?): ActionType =
            entries.firstOrNull { it.id == id } ?: WAIT
    }
}

data class DecisionStepRecord(
    val stage: String,
    val questionType: String,
    val outcome: String,
    val confidence: Float,
    val latencyMs: Long,
)

data class RoundLog(
    val roundNumber: Int,
    val timestampMs: Long,
    val actionType: ActionType,
    val coarseRegion: CoarseRegion? = null,
    val fineCellCode: String? = null,
    val screenX: Float? = null,
    val screenY: Float? = null,
    val inputText: String? = null,
    val taskCompletedProb: Float = 0f,
    val stuckProb: Float = 0f,
    val progressScore: Float = 0f,
    val subDecisions: List<DecisionStepRecord> = emptyList(),
    val totalLatencyMs: Long = 0L,
    val totalInputTokens: Int = 0,
    val note: String = "",
    val error: String? = null,
)

enum class AgentState(val label: String) {
    IDLE("待命"),
    RUNNING("執行中"),
    PAUSED("已暫停"),
    COMPLETED("已完成"),
    STOPPED("已停止"),
    FAILED("異常"),
}

data class AgentSessionState(
    val state: AgentState = AgentState.IDLE,
    val taskPrompt: String = "",
    val currentRound: Int = 0,
    val maxRounds: Int = 200,
    val statusLine: String = "就緒",
    val lastActionSummary: String = "",
    val totalInputTokens: Long = 0L,
    val overlayRunning: Boolean = false,
    val logs: List<RoundLog> = emptyList(),
)
