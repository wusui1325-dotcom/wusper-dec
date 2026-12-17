package com.wusper.dec.engine

import android.content.Context
import android.graphics.Bitmap
import com.wusper.dec.model.ActionType
import com.wusper.dec.model.AgentSessionState
import com.wusper.dec.model.AgentState
import com.wusper.dec.model.AppConfig
import com.wusper.dec.model.CoarseRegion
import com.wusper.dec.model.ConfigStore
import com.wusper.dec.model.DecisionStepRecord
import com.wusper.dec.model.GridMode
import com.wusper.dec.model.ImageResolution
import com.wusper.dec.model.RoundLog
import com.wusper.dec.service.WusperAccessibilityService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

object DecisionAgentEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var activeJob: Job? = null

    private val _session = MutableStateFlow(AgentSessionState())
    val session: StateFlow<AgentSessionState> = _session.asStateFlow()

    @Volatile
    var overlayVisibilityHook: ((hidden: Boolean) -> Unit)? = null

    @Volatile
    var tapMarkerHook: ((x: Float, y: Float) -> Unit)? = null

    fun setOverlayRunning(running: Boolean) {
        _session.update { it.copy(overlayRunning = running) }
    }

    fun clearLogs() {
        _session.update { it.copy(logs = emptyList(), totalInputTokens = 0L) }
    }

    fun startTask(context: Context, rawTask: String) {
        val task = rawTask.trim()
        if (task.isEmpty()) return

        ConfigStore.init(context)
        val cfg = ConfigStore.config.value

        if (!cfg.isApiConfigured) {
            _session.update {
                it.copy(
                    state = AgentState.FAILED,
                    statusLine = "尚未設定 API Key 或模型網址",
                )
            }
            return
        }
        if (WusperAccessibilityService.instance == null) {
            _session.update {
                it.copy(
                    state = AgentState.FAILED,
                    statusLine = "請先開啟無障礙服務",
                )
            }
            return
        }

        activeJob?.cancel()
        _session.update {
            it.copy(
                state = AgentState.RUNNING,
                taskPrompt = task,
                currentRound = 0,
                maxRounds = cfg.maxRounds,
                statusLine = "初始化任務…",
                lastActionSummary = "",
            )
        }

        activeJob = scope.launch {
            runLoop(task)
        }
    }

    fun togglePause() {
        _session.update { cur ->
            when (cur.state) {
                AgentState.RUNNING -> cur.copy(state = AgentState.PAUSED, statusLine = "已暫停")
                AgentState.PAUSED -> cur.copy(state = AgentState.RUNNING, statusLine = "繼續執行…")
                else -> cur
            }
        }
    }

    fun stopTask() {
        activeJob?.cancel()
        activeJob = null
        _session.update { cur ->
            if (cur.state == AgentState.RUNNING || cur.state == AgentState.PAUSED) {
                cur.copy(state = AgentState.STOPPED, statusLine = "使用者已停止")
            } else {
                cur
            }
        }
    }

    private suspend fun runLoop(task: String) {
        val history = ArrayDeque<String>(10)
        var consecutiveStuck = 0
        var consecutiveErrors = 0

        try {
            val initialMax = ConfigStore.config.value.maxRounds.coerceIn(10, 5000)
            for (round in 1..initialMax) {
                while (_session.value.state == AgentState.PAUSED) {
                    delay(150L)
                }
                if (_session.value.state != AgentState.RUNNING) break

                val config = ConfigStore.config.value
                val service = WusperAccessibilityService.instance
                    ?: throw IllegalStateException("無障礙服務已斷線")

                _session.update {
                    it.copy(
                        currentRound = round,
                        maxRounds = config.maxRounds,
                        statusLine = "R$round · 擷取螢幕…",
                    )
                }

                overlayVisibilityHook?.invoke(true)
                delay(35L)
                val screenshot = service.captureScreen()
                overlayVisibilityHook?.invoke(false)

                if (screenshot == null) {
                    consecutiveErrors++
                    appendLog(
                        RoundLog(
                            roundNumber = round,
                            timestampMs = System.currentTimeMillis(),
                            actionType = ActionType.WAIT,
                            error = "截圖失敗（需要 Android 11+ 無障礙截圖權限）",
                        ),
                    )
                    if (consecutiveErrors >= 3) {
                        _session.update {
                            it.copy(state = AgentState.FAILED, statusLine = "無法擷取螢幕")
                        }
                        break
                    }
                    delay(800L)
                    continue
                }

                try {
                    val roundLog = executeSingleRound(
                        round = round,
                        task = task,
                        config = config,
                        service = service,
                        screenshot = screenshot,
                        history = history,
                        consecutiveStuck = consecutiveStuck,
                    )

                    consecutiveErrors = 0
                    consecutiveStuck = if (roundLog.stuckProb >= 0.78f) consecutiveStuck + 1 else 0

                    appendLog(roundLog)
                    history.addLast(
                        "R$round:${roundLog.actionType.id}" +
                            (roundLog.coarseRegion?.let { "(${it.id}/${roundLog.fineCellCode ?: "-"})" } ?: "") +
                            (roundLog.inputText?.let { "[\"$it\"]" } ?: ""),
                    )
                    while (history.size > 8) history.removeFirst()

                    if (roundLog.actionType == ActionType.COMPLETE) {
                        _session.update {
                            it.copy(
                                state = AgentState.COMPLETED,
                                statusLine = "任務完成（共 $round 輪）",
                                lastActionSummary = "完成",
                            )
                        }
                        break
                    }

                    if (round >= config.maxRounds) {
                        _session.update {
                            it.copy(
                                state = AgentState.STOPPED,
                                statusLine = "已達上限 ${config.maxRounds} 輪",
                            )
                        }
                        break
                    }

                    delay(config.stepDelayMs)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Throwable) {
                    consecutiveErrors++
                    appendLog(
                        RoundLog(
                            roundNumber = round,
                            timestampMs = System.currentTimeMillis(),
                            actionType = ActionType.WAIT,
                            error = err.message ?: "決策呼叫失敗",
                        ),
                    )
                    _session.update { it.copy(statusLine = "R$round · 錯誤: ${err.message?.take(36)}") }
                    if (consecutiveErrors >= 4) {
                        _session.update {
                            it.copy(state = AgentState.FAILED, statusLine = "連續錯誤中止: ${err.message?.take(40)}")
                        }
                        break
                    }
                    delay(1200L)
                } finally {
                    screenshot.recycle()
                }
            }
        } catch (_: CancellationException) {
            // Stopped cleanly
        }
    }

    private suspend fun executeSingleRound(
        round: Int,
        task: String,
        config: AppConfig,
        service: WusperAccessibilityService,
        screenshot: Bitmap,
        history: Collection<String>,
        consecutiveStuck: Int,
    ): RoundLog {
        val roundStartMs = System.currentTimeMillis()
        val subDecisions = mutableListOf<DecisionStepRecord>()
        var totalTokens = 0

        val screenW = screenshot.width
        val screenH = screenshot.height
        val uiSummary = service.collectUiSummary(maxItems = 18)
        val historyLine = if (history.isEmpty()) "None" else history.joinToString(" -> ")
        val sharedContext = buildString {
            append("Task: ").append(task).append("\n")
            append("Round: ").append(round).append("/").append(config.maxRounds).append("\n")
            append("History: ").append(historyLine).append("\n")
            if (uiSummary.isNotBlank()) append(uiSummary).append("\n")
        }

        // ------------------------------------------------------------------
        // Sub-Decision 1 (Fused Parallel Pass):
        // Routing (29 actions) + Completion + Stuck + Wait + Progress + 5-Region (+ Text Candidate)
        // ------------------------------------------------------------------
        _session.update { it.copy(statusLine = "R$round · 並行路由＋5區判定…") }
        val coarseMaxDim = minOf(config.imageResolution.maxDimPx, 720)
        val coarseBitmap = GridOverlayRenderer.drawCoarseRegionOverlay(screenshot, maxDimPx = coarseMaxDim)
        val coarseImgB64 = try {
            GridOverlayRenderer.encodeJpegBase64(coarseBitmap, coarseMaxDim, quality = 65)
        } finally {
            coarseBitmap.recycle()
        }

        val textCandidates = TaskTextExtractor.extractCandidates(task, config.quickSnippets)
        val textCriteria = if (textCandidates.size > 1) {
            LinkedHashMap<String, String>(textCandidates.size).apply {
                textCandidates.forEachIndexed { idx, txt ->
                    put("t%02d".format(idx + 1), txt)
                }
            }
        } else {
            null
        }

        val fusedQuestions = LinkedHashMap<String, DecisionQuestion>().apply {
            put(
                "task_completed",
                DecisionQuestion.Noul(
                    instructions = "Is the Task fully completed on screen?",
                    trueDescription = "Goal achieved and visible.",
                    falseDescription = "More steps needed.",
                ),
            )
            put(
                "is_stuck",
                DecisionQuestion.Noul(
                    instructions = "Is automation stuck, looping, or blocked by a popup/error?",
                ),
            )
            put(
                "needs_wait",
                DecisionQuestion.Noul(
                    instructions = "Is the screen currently loading/buffering so waiting is best?",
                ),
            )
            put(
                "action_type",
                DecisionQuestion.Choice(
                    instructions = "Best next Android action for the Task.",
                    criteria = linkedMapOf(
                        ActionType.TAP.id to "Tap a button, icon, item, or link.",
                        ActionType.DOUBLE_TAP.id to "Double-tap a target (e.g., like or zoom).",
                        ActionType.LONG_PRESS.id to "Long-press a target to open menu or select.",
                        ActionType.DRAG_UP.id to "Drag target upward (sheet, slider, reorder).",
                        ActionType.DRAG_DOWN.id to "Drag target downward (dismiss sheet, reorder).",
                        ActionType.DRAG_LEFT.id to "Drag target left (slider or swipe-to-delete row).",
                        ActionType.DRAG_RIGHT.id to "Drag target right (slider, switch, unlock).",
                        ActionType.PINCH_ZOOM_IN.id to "Two-finger zoom in on image or map at target.",
                        ActionType.PINCH_ZOOM_OUT.id to "Two-finger zoom out on image or map at target.",
                        ActionType.INPUT_TEXT.id to "Tap an input field and type text.",
                        ActionType.CLEAR_TEXT.id to "Tap an input field and clear its text.",
                        ActionType.PASTE_TEXT.id to "Tap an input field and paste clipboard text.",
                        ActionType.COPY_TEXT.id to "Copy text from the currently focused field.",
                        ActionType.SUBMIT_ENTER.id to "Press Enter/Search to submit current input.",
                        ActionType.SWIPE_UP.id to "Scroll page down (swipe upward).",
                        ActionType.SWIPE_DOWN.id to "Scroll page up or pull-to-refresh (swipe downward).",
                        ActionType.SWIPE_LEFT.id to "Swipe left to next tab/page/card.",
                        ActionType.SWIPE_RIGHT.id to "Swipe right to previous page or drawer.",
                        ActionType.SCROLL_TO_TOP.id to "Fast scroll all the way to top of page.",
                        ActionType.SCROLL_TO_BOTTOM.id to "Fast scroll all the way to bottom of page.",
                        ActionType.PRESS_BACK.id to "Press Android Back button.",
                        ActionType.PRESS_HOME.id to "Go to Android Home screen.",
                        ActionType.PRESS_RECENTS.id to "Open Android Recents app switcher.",
                        ActionType.OPEN_NOTIFICATIONS.id to "Pull down notification shade.",
                        ActionType.OPEN_QUICK_SETTINGS.id to "Open Android Quick Settings panel.",
                        ActionType.DISMISS_KEYBOARD.id to "Dismiss/hide the on-screen keyboard.",
                        ActionType.TAKE_SCREENSHOT.id to "Capture a system screenshot.",
                        ActionType.WAIT.id to "Wait for loading or animation.",
                        ActionType.COMPLETE.id to "Task fully completed.",
                    ),
                ),
            )
            put(
                "coarse_region",
                DecisionQuestion.Choice(
                    instructions = "Which labeled region contains the target UI element to interact with?",
                    criteria = GridOverlayRenderer.coarseRegionDescriptionMap(),
                ),
            )
            put(
                "progress",
                DecisionQuestion.Score(
                    instructions = "Progress toward Task.",
                    criteria = listOf("Not started", "Early", "Halfway", "Almost done", "Done"),
                ),
            )
            if (textCriteria != null) {
                put(
                    "input_candidate",
                    DecisionQuestion.Choice(
                        instructions = "If typing text now, which candidate string should be entered?",
                        criteria = textCriteria,
                    ),
                )
            }
        }

        val fusedRes = DecisionsApiClient.evaluate(
            config = config,
            textContext = sharedContext,
            imageBase64Jpeg = coarseImgB64,
            questions = fusedQuestions,
            imageResolutionOverride = ImageResolution.LOW,
        )
        totalTokens += fusedRes.totalInputTokens

        val completedProb = fusedRes.answers["task_completed"]?.noul ?: 0f
        val stuckProb = fusedRes.answers["is_stuck"]?.noul ?: 0f
        val waitProb = fusedRes.answers["needs_wait"]?.noul ?: 0f
        val actionAns = fusedRes.answers["action_type"]
        val progressScore = fusedRes.answers["progress"]?.score ?: 0f
        val coarseAns = fusedRes.answers["coarse_region"]

        var chosenAction = ActionType.fromId(actionAns?.choice)
        val actionConf = actionAns?.confidence ?: 0f
        val chosenRegion = CoarseRegion.fromId(coarseAns?.choice)
        val coarseConf = coarseAns?.confidence ?: 0f

        subDecisions.add(
            DecisionStepRecord(
                stage = "路由＋5區",
                questionType = "parallel(${fusedQuestions.size})",
                outcome = if (chosenAction.requiresTargetPoint) "${chosenAction.label}·${chosenRegion.label}" else chosenAction.label,
                confidence = if (chosenAction.requiresTargetPoint) minOf(actionConf, coarseConf) else actionConf,
                latencyMs = fusedRes.latencyMs,
            ),
        )

        // Logic Gates: Completion -> Stuck Recovery -> Loading Wait
        var logicNote = ""
        if (completedProb >= 0.85f || (chosenAction == ActionType.COMPLETE && actionConf >= 0.70f)) {
            return RoundLog(
                roundNumber = round,
                timestampMs = System.currentTimeMillis(),
                actionType = ActionType.COMPLETE,
                taskCompletedProb = completedProb,
                stuckProb = stuckProb,
                progressScore = progressScore,
                subDecisions = subDecisions,
                totalLatencyMs = System.currentTimeMillis() - roundStartMs,
                totalInputTokens = totalTokens,
                note = "完成判定 P=${"%.2f".format(completedProb)}",
            )
        }
        if (consecutiveStuck >= 2 && stuckProb >= 0.78f) {
            chosenAction = ActionType.PRESS_BACK
            logicNote = "連續卡頓自動返回恢復"
        } else if (waitProb >= 0.82f && chosenAction != ActionType.PRESS_BACK) {
            chosenAction = ActionType.WAIT
            logicNote = "偵測載入中自動等待"
        }

        // Non-positional actions: execute immediately (1 API call total!)
        if (!chosenAction.requiresTargetPoint) {
            executeNonPositionalAction(chosenAction, service, screenW, screenH)
            _session.update {
                it.copy(
                    statusLine = "R$round · ${chosenAction.label}",
                    lastActionSummary = chosenAction.label,
                )
            }
            return RoundLog(
                roundNumber = round,
                timestampMs = System.currentTimeMillis(),
                actionType = chosenAction,
                taskCompletedProb = completedProb,
                stuckProb = stuckProb,
                progressScore = progressScore,
                subDecisions = subDecisions,
                totalLatencyMs = System.currentTimeMillis() - roundStartMs,
                totalInputTokens = totalTokens,
                note = logicNote,
            )
        }

        // ------------------------------------------------------------------
        // Sub-Decision 2: Fine Grid (255 cells 15x17 native, or 256 cells 16x16 split)
        // ------------------------------------------------------------------
        val cropRect = GridMath.coarseRegionRect(chosenRegion, screenW, screenH)
        val cropped = GridOverlayRenderer.cropRegion(screenshot, cropRect)

        val fineCols = config.gridMode.cols
        val fineRows = config.gridMode.rows
        var selectedCellIndex: Int
        var fineConf: Float

        try {
            if (config.gridMode == GridMode.GRID_256 && config.requestFormat.isDecisionsProtocol) {
                _session.update { it.copy(statusLine = "R$round · ${chosenRegion.label} → 256格分半…") }
                val full256Bitmap = GridOverlayRenderer.drawFineGridOverlay(
                    cropped = cropped,
                    cols = 16,
                    rows = 16,
                    startIndex = 1,
                    maxDimPx = config.imageResolution.maxDimPx,
                )
                val full256B64 = try {
                    GridOverlayRenderer.encodeJpegBase64(full256Bitmap, config.imageResolution.maxDimPx, quality = 68)
                } finally {
                    full256Bitmap.recycle()
                }
                val halfRes = DecisionsApiClient.evaluate(
                    config = config,
                    textContext = "$sharedContext\nRegion: ${chosenRegion.id}. Top half=1..128, bottom half=129..256.",
                    imageBase64Jpeg = full256B64,
                    questions = mapOf(
                        "is_top_half" to DecisionQuestion.Noul(
                            instructions = "Is the target element in the top half (cells 1..128)?",
                            trueDescription = "Rows 1-8 (1..128).",
                            falseDescription = "Rows 9-16 (129..256).",
                        ),
                    ),
                )
                totalTokens += halfRes.totalInputTokens
                val isTopHalf = (halfRes.answers["is_top_half"]?.noul ?: 0.5f) >= 0.5f
                val startIdx = if (isTopHalf) 1 else 129
                val endIdx = if (isTopHalf) 128 else 256
                subDecisions.add(
                    DecisionStepRecord(
                        stage = "256分半",
                        questionType = "noul",
                        outcome = if (isTopHalf) "上半 1..128" else "下半 129..256",
                        confidence = halfRes.answers["is_top_half"]?.confidence ?: 0.5f,
                        latencyMs = halfRes.latencyMs,
                    ),
                )

                val criteria = LinkedHashMap<String, String>(128)
                for (i in startIdx..endIdx) {
                    criteria[GridMath.formatCellId(i)] = ""
                }
                val fineRes = DecisionsApiClient.evaluate(
                    config = config,
                    textContext = "$sharedContext\nAction: ${chosenAction.id}. Pick numbered cell ($startIdx..$endIdx) on target.",
                    imageBase64Jpeg = full256B64,
                    questions = mapOf(
                        "fine_cell" to DecisionQuestion.Choice(
                            instructions = "Pick the numbered cell (${GridMath.formatCellId(startIdx)}..${GridMath.formatCellId(endIdx)}) over the target.",
                            criteria = criteria,
                        ),
                    ),
                )
                totalTokens += fineRes.totalInputTokens
                val fineAns = fineRes.answers["fine_cell"]
                selectedCellIndex = GridMath.parseCellIndex(fineAns?.choice) ?: ((startIdx + endIdx) / 2)
                fineConf = fineAns?.confidence ?: 0f
                subDecisions.add(
                    DecisionStepRecord(
                        stage = "精準格網",
                        questionType = "choice(128)",
                        outcome = "#$selectedCellIndex",
                        confidence = fineConf,
                        latencyMs = fineRes.latencyMs,
                    ),
                )
            } else {
                val totalCells = config.gridMode.totalCells
                _session.update { it.copy(statusLine = "R$round · ${chosenRegion.label} → ${totalCells}格定位…") }
                val fineBitmap = GridOverlayRenderer.drawFineGridOverlay(
                    cropped = cropped,
                    cols = fineCols,
                    rows = fineRows,
                    startIndex = 1,
                    maxDimPx = config.imageResolution.maxDimPx,
                )
                val fineB64 = try {
                    GridOverlayRenderer.encodeJpegBase64(fineBitmap, config.imageResolution.maxDimPx, quality = 68)
                } finally {
                    fineBitmap.recycle()
                }
                val criteria = LinkedHashMap<String, String>(totalCells)
                for (i in 1..totalCells) {
                    criteria[GridMath.formatCellId(i)] = ""
                }
                val fineRes = DecisionsApiClient.evaluate(
                    config = config,
                    textContext = "$sharedContext\nAction: ${chosenAction.id}. Region: ${chosenRegion.id}. Grid 1..$totalCells.",
                    imageBase64Jpeg = fineB64,
                    questions = mapOf(
                        "fine_cell" to DecisionQuestion.Choice(
                            instructions = "Select numbered cell (c001..${GridMath.formatCellId(totalCells)}) directly over the target to ${chosenAction.id}.",
                            criteria = criteria,
                        ),
                    ),
                )
                totalTokens += fineRes.totalInputTokens
                val fineAns = fineRes.answers["fine_cell"]
                selectedCellIndex = GridMath.parseCellIndex(fineAns?.choice) ?: ((totalCells + 1) / 2)
                fineConf = fineAns?.confidence ?: 0f
                subDecisions.add(
                    DecisionStepRecord(
                        stage = "精準格網",
                        questionType = "choice($totalCells)",
                        outcome = "#$selectedCellIndex",
                        confidence = fineConf,
                        latencyMs = fineRes.latencyMs,
                    ),
                )
            }
        } finally {
            cropped.recycle()
        }

        var targetPoint = GridMath.cellCenterInRect(selectedCellIndex, fineCols, fineRows, cropRect)

        // ------------------------------------------------------------------
        // Sub-Decision 3 (Optional Micro-Zoom Verification on Low Confidence)
        // ------------------------------------------------------------------
        if (config.microZoomEnabled && fineConf < config.confidenceThreshold) {
            _session.update { it.copy(statusLine = "R$round · 低信心微距複核 (3×3)…") }
            val microRect = GridMath.microZoomRectAround(targetPoint, cropRect, fineCols, fineRows, screenW, screenH)
            val microCrop = GridOverlayRenderer.cropRegion(screenshot, microRect)
            val microGrid = GridOverlayRenderer.drawFineGridOverlay(
                cropped = microCrop,
                cols = 3,
                rows = 3,
                startIndex = 1,
                maxDimPx = 560,
            )
            val microB64 = try {
                GridOverlayRenderer.encodeJpegBase64(microGrid, 560, quality = 68)
            } finally {
                microCrop.recycle()
                microGrid.recycle()
            }
            val microCriteria = LinkedHashMap<String, String>(9)
            for (i in 1..9) microCriteria[GridMath.formatCellId(i)] = ""
            val microRes = DecisionsApiClient.evaluate(
                config = config,
                textContext = "$sharedContext\nMicro-zoom 3x3 around candidate target.",
                imageBase64Jpeg = microB64,
                questions = mapOf(
                    "micro_cell" to DecisionQuestion.Choice(
                        instructions = "Pick exact cell (c001..c009) centered on target.",
                        criteria = microCriteria,
                    ),
                ),
                imageResolutionOverride = ImageResolution.LOW,
            )
            totalTokens += microRes.totalInputTokens
            val microAns = microRes.answers["micro_cell"]
            val microIdx = GridMath.parseCellIndex(microAns?.choice) ?: 5
            targetPoint = GridMath.cellCenterInRect(microIdx, 3, 3, microRect)
            subDecisions.add(
                DecisionStepRecord(
                    stage = "微距複核",
                    questionType = "choice(9)",
                    outcome = "3×3 #$microIdx",
                    confidence = microAns?.confidence ?: 0f,
                    latencyMs = microRes.latencyMs,
                ),
            )
        }

        val chosenInputText: String? = if (chosenAction == ActionType.INPUT_TEXT) {
            when {
                textCandidates.size == 1 -> textCandidates.first()
                textCriteria != null -> {
                    val pickKey = fusedRes.answers["input_candidate"]?.choice
                    textCriteria[pickKey] ?: textCandidates.firstOrNull()
                }
                else -> null
            }
        } else {
            null
        }

        // ------------------------------------------------------------------
        // Dispatch Positional Action
        // ------------------------------------------------------------------
        if (config.showTapMarker) {
            tapMarkerHook?.invoke(targetPoint.x, targetPoint.y)
        }

        val dragDx = screenW * 0.30f
        val dragDy = screenH * 0.25f
        val maxX = (screenW - 20).toFloat().coerceAtLeast(1f)
        val maxY = (screenH - 20).toFloat().coerceAtLeast(1f)

        when (chosenAction) {
            ActionType.TAP -> service.performTap(targetPoint.x, targetPoint.y)
            ActionType.DOUBLE_TAP -> service.performDoubleTap(targetPoint.x, targetPoint.y)
            ActionType.LONG_PRESS -> service.performLongPress(targetPoint.x, targetPoint.y)
            ActionType.DRAG_UP -> service.performDrag(
                targetPoint.x,
                targetPoint.y,
                targetPoint.x,
                (targetPoint.y - dragDy).coerceIn(20f, maxY),
            )
            ActionType.DRAG_DOWN -> service.performDrag(
                targetPoint.x,
                targetPoint.y,
                targetPoint.x,
                (targetPoint.y + dragDy).coerceIn(20f, maxY),
            )
            ActionType.DRAG_LEFT -> service.performDrag(
                targetPoint.x,
                targetPoint.y,
                (targetPoint.x - dragDx).coerceIn(20f, maxX),
                targetPoint.y,
            )
            ActionType.DRAG_RIGHT -> service.performDrag(
                targetPoint.x,
                targetPoint.y,
                (targetPoint.x + dragDx).coerceIn(20f, maxX),
                targetPoint.y,
            )
            ActionType.PINCH_ZOOM_IN -> service.performPinchZoom(
                targetPoint.x,
                targetPoint.y,
                screenW,
                screenH,
                zoomIn = true,
            )
            ActionType.PINCH_ZOOM_OUT -> service.performPinchZoom(
                targetPoint.x,
                targetPoint.y,
                screenW,
                screenH,
                zoomIn = false,
            )
            ActionType.INPUT_TEXT -> {
                service.performTap(targetPoint.x, targetPoint.y)
                delay(160L)
                if (!chosenInputText.isNullOrEmpty()) {
                    service.performInputText(chosenInputText)
                }
            }
            ActionType.CLEAR_TEXT -> {
                service.performTap(targetPoint.x, targetPoint.y)
                delay(140L)
                service.performClearText()
            }
            ActionType.PASTE_TEXT -> {
                service.performTap(targetPoint.x, targetPoint.y)
                delay(140L)
                service.performPasteText()
            }
            else -> Unit
        }

        val summary = "${chosenAction.label} ${chosenRegion.label}#${selectedCellIndex} (${targetPoint.x.toInt()},${targetPoint.y.toInt()})"
        _session.update {
            it.copy(
                statusLine = "R$round · $summary",
                lastActionSummary = summary,
            )
        }

        return RoundLog(
            roundNumber = round,
            timestampMs = System.currentTimeMillis(),
            actionType = chosenAction,
            coarseRegion = chosenRegion,
            fineCellCode = GridMath.formatCellId(selectedCellIndex),
            screenX = targetPoint.x,
            screenY = targetPoint.y,
            inputText = chosenInputText,
            taskCompletedProb = completedProb,
            stuckProb = stuckProb,
            progressScore = progressScore,
            subDecisions = subDecisions,
            totalLatencyMs = System.currentTimeMillis() - roundStartMs,
            totalInputTokens = totalTokens,
            note = logicNote,
        )
    }

    private suspend fun executeNonPositionalAction(
        action: ActionType,
        service: WusperAccessibilityService,
        screenW: Int,
        screenH: Int,
    ) {
        val cx = screenW * 0.5f
        val cy = screenH * 0.5f
        when (action) {
            ActionType.SWIPE_UP -> service.performSwipe(cx, screenH * 0.76f, cx, screenH * 0.24f, 280L)
            ActionType.SWIPE_DOWN -> service.performSwipe(cx, screenH * 0.28f, cx, screenH * 0.78f, 280L)
            ActionType.SWIPE_LEFT -> service.performSwipe(screenW * 0.84f, cy, screenW * 0.16f, cy, 260L)
            ActionType.SWIPE_RIGHT -> service.performSwipe(screenW * 0.16f, cy, screenW * 0.84f, cy, 260L)
            ActionType.SCROLL_TO_TOP -> service.performFastScroll(screenW, screenH, toTop = true)
            ActionType.SCROLL_TO_BOTTOM -> service.performFastScroll(screenW, screenH, toTop = false)
            ActionType.COPY_TEXT -> service.performCopyFocusedText()
            ActionType.SUBMIT_ENTER -> service.performSubmitEnter(screenW, screenH)
            ActionType.PRESS_BACK -> service.performGlobalBack()
            ActionType.PRESS_HOME -> service.performGlobalHome()
            ActionType.PRESS_RECENTS -> service.performGlobalRecents()
            ActionType.OPEN_NOTIFICATIONS -> service.performOpenNotifications()
            ActionType.OPEN_QUICK_SETTINGS -> service.performOpenQuickSettings()
            ActionType.DISMISS_KEYBOARD -> service.performGlobalBack()
            ActionType.TAKE_SCREENSHOT -> service.performTakeScreenshot()
            ActionType.WAIT -> delay(650L)
            else -> Unit
        }
    }

    private fun appendLog(log: RoundLog) {
        _session.update { cur ->
            val updated = (listOf(log) + cur.logs).take(400)
            cur.copy(
                logs = updated,
                totalInputTokens = cur.totalInputTokens + log.totalInputTokens,
            )
        }
    }
}
