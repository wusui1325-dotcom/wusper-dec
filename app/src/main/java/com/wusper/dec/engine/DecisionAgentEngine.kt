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
        val history = ArrayDeque<String>(12)
        var consecutiveStuck = 0
        var consecutiveErrors = 0

        try {
            val initialMax = ConfigStore.config.value.maxRounds.coerceIn(10, 5000)
            for (round in 1..initialMax) {
                // Respect pause state
                while (_session.value.state == AgentState.PAUSED) {
                    delay(200L)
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

                // Hide overlay briefly so screenshot is unobstructed
                overlayVisibilityHook?.invoke(true)
                delay(90L)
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
                    delay(1000L)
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
                    while (history.size > 10) history.removeFirst()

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
                    delay(1500L)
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
        val uiSummary = service.collectUiSummary()
        val historyLine = if (history.isEmpty()) "None" else history.joinToString(" -> ")
        val sharedContext = buildString {
            append("User Task: ").append(task).append("\n")
            append("Round: ").append(round).append(" / ").append(config.maxRounds).append("\n")
            append("Screen: ").append(screenW).append("x").append(screenH).append("\n")
            append("Recent Actions: ").append(historyLine).append("\n")
            if (uiSummary.isNotBlank()) append(uiSummary).append("\n")
        }

        // ------------------------------------------------------------------
        // Sub-Decision 1: Parallel Routing + Completion + Stuck + Progress
        // ------------------------------------------------------------------
        _session.update { it.copy(statusLine = "R$round · 決策動作類型…") }
        val fullImgB64 = GridOverlayRenderer.encodeJpegBase64(screenshot, config.imageResolution.maxDimPx)
        val routingRes = DecisionsApiClient.evaluate(
            config = config,
            textContext = sharedContext,
            imageBase64Jpeg = fullImgB64,
            questions = mapOf(
                "task_completed" to DecisionQuestion.Noul(
                    instructions = "Has the User Task been completely achieved on the current screen?",
                    trueDescription = "The requested goal is clearly finished and visible on screen.",
                    falseDescription = "More steps are needed or the goal is not yet reached.",
                ),
                "is_stuck" to DecisionQuestion.Noul(
                    instructions = "Is the automation stuck, repeating ineffective actions, or blocked by a popup/error?",
                ),
                "needs_wait" to DecisionQuestion.Noul(
                    instructions = "Is the screen currently loading, buffering, or mid-transition so waiting is best?",
                ),
                "action_type" to DecisionQuestion.Choice(
                    instructions = "Choose the single best next Android action to advance the User Task.",
                    criteria = linkedMapOf(
                        ActionType.TAP.id to "Tap a visible button, icon, list item, link, or UI control.",
                        ActionType.DOUBLE_TAP.id to "Double-tap a target that specifically requires double tap.",
                        ActionType.LONG_PRESS.id to "Long-press a target to open a context menu or selection.",
                        ActionType.INPUT_TEXT.id to "Tap an input field and type text required by the task.",
                        ActionType.SWIPE_UP.id to "Scroll down the page (finger swipes upward).",
                        ActionType.SWIPE_DOWN.id to "Scroll up or pull-to-refresh (finger swipes downward).",
                        ActionType.SWIPE_LEFT.id to "Swipe left to next tab/page/card.",
                        ActionType.SWIPE_RIGHT.id to "Swipe right to previous page or open drawer.",
                        ActionType.PRESS_BACK.id to "Press Android Back to close popup/keyboard or go back.",
                        ActionType.PRESS_HOME.id to "Go to Android Home screen to switch apps.",
                        ActionType.PRESS_RECENTS.id to "Open Android Recents app switcher.",
                        ActionType.WAIT.id to "Wait for content or animation to finish loading.",
                        ActionType.COMPLETE.id to "User Task is fully completed; no further action needed.",
                    ),
                ),
                "progress" to DecisionQuestion.Score(
                    instructions = "Rate overall progress toward completing the User Task.",
                    criteria = listOf(
                        "0: Not started or wrong screen",
                        "1: Early navigation",
                        "2: Halfway there",
                        "3: Almost complete",
                        "4: Fully completed",
                    ),
                ),
            ),
        )
        totalTokens += routingRes.totalInputTokens

        val completedProb = routingRes.answers["task_completed"]?.noul ?: 0f
        val stuckProb = routingRes.answers["is_stuck"]?.noul ?: 0f
        val waitProb = routingRes.answers["needs_wait"]?.noul ?: 0f
        val actionAns = routingRes.answers["action_type"]
        val progressScore = routingRes.answers["progress"]?.score ?: 0f

        var chosenAction = ActionType.fromId(actionAns?.choice)
        val actionConf = actionAns?.confidence ?: 0f

        subDecisions.add(
            DecisionStepRecord(
                stage = "路由判定",
                questionType = "choice+noul+score",
                outcome = chosenAction.label,
                confidence = actionConf,
                latencyMs = routingRes.latencyMs,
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

        // ------------------------------------------------------------------
        // Non-positional actions: execute immediately
        // ------------------------------------------------------------------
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
        // Sub-Decision 2: Coarse Region (TOP_LEFT / TOP_RIGHT / BOTTOM_LEFT / BOTTOM_RIGHT / CENTER)
        // ------------------------------------------------------------------
        _session.update { it.copy(statusLine = "R$round · 區域判定 (5區)…") }
        val coarseBitmap = GridOverlayRenderer.drawCoarseRegionOverlay(screenshot)
        val coarseB64 = try {
            GridOverlayRenderer.encodeJpegBase64(coarseBitmap, config.imageResolution.maxDimPx)
        } finally {
            coarseBitmap.recycle()
        }

        val coarseRes = DecisionsApiClient.evaluate(
            config = config,
            textContext = "$sharedContext\nNext Action: ${chosenAction.id}. Locate the exact UI target to interact with.",
            imageBase64Jpeg = coarseB64,
            questions = mapOf(
                "coarse_region" to DecisionQuestion.Choice(
                    instructions = "Which labeled region on the screen contains the exact UI element to ${chosenAction.id} for the User Task?",
                    criteria = GridOverlayRenderer.coarseRegionDescriptionMap(),
                ),
            ),
        )
        totalTokens += coarseRes.totalInputTokens
        val coarseAns = coarseRes.answers["coarse_region"]
        val chosenRegion = CoarseRegion.fromId(coarseAns?.choice)
        val coarseConf = coarseAns?.confidence ?: 0f

        subDecisions.add(
            DecisionStepRecord(
                stage = "大區判定",
                questionType = "choice(5)",
                outcome = chosenRegion.label,
                confidence = coarseConf,
                latencyMs = coarseRes.latencyMs,
            ),
        )

        // ------------------------------------------------------------------
        // Sub-Decision 3: Fine Grid (255 cells 15x17 native, or 256 cells 16x16 split/compat)
        // ------------------------------------------------------------------
        val cropRect = GridMath.coarseRegionRect(chosenRegion, screenW, screenH)
        val cropped = GridOverlayRenderer.cropRegion(screenshot, cropRect)

        val fineCols = config.gridMode.cols
        val fineRows = config.gridMode.rows
        var selectedCellIndex: Int
        var fineConf: Float

        try {
            if (config.gridMode == GridMode.GRID_256 && config.requestFormat.isDecisionsProtocol) {
                // Gemini Decisions API caps choice at 255 options; for 256 (16x16), split into top/bottom 128 halves
                _session.update { it.copy(statusLine = "R$round · ${chosenRegion.label} → 256格分半…") }
                val full256Bitmap = GridOverlayRenderer.drawFineGridOverlay(cropped, 16, 16, startIndex = 1)
                val full256B64 = try {
                    GridOverlayRenderer.encodeJpegBase64(full256Bitmap, config.imageResolution.maxDimPx)
                } finally {
                    full256Bitmap.recycle()
                }
                val halfRes = DecisionsApiClient.evaluate(
                    config = config,
                    textContext = "$sharedContext\nCropped Region: ${chosenRegion.id}. Grid cells 1..128 are top half; 129..256 are bottom half.",
                    imageBase64Jpeg = full256B64,
                    questions = mapOf(
                        "is_top_half" to DecisionQuestion.Noul(
                            instructions = "Is the exact target UI element in the top half (cells 1 to 128)?",
                            trueDescription = "Target is in rows 1-8 (cells 1..128).",
                            falseDescription = "Target is in rows 9-16 (cells 129..256).",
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
                        outcome = if (isTopHalf) "上半(1-128)" else "下半(129-256)",
                        confidence = halfRes.answers["is_top_half"]?.confidence ?: 0.5f,
                        latencyMs = halfRes.latencyMs,
                    ),
                )

                _session.update { it.copy(statusLine = "R$round · 精準格網 ($startIdx-$endIdx)…") }
                val criteria128 = LinkedHashMap<String, String>(128)
                for (i in startIdx..endIdx) {
                    criteria128[GridMath.formatCellId(i)] = ""
                }
                val fineRes = DecisionsApiClient.evaluate(
                    config = config,
                    textContext = "$sharedContext\nPick the numbered grid cell ($startIdx..$endIdx) directly on the target element for ${chosenAction.id}.",
                    imageBase64Jpeg = full256B64,
                    questions = mapOf(
                        "fine_cell" to DecisionQuestion.Choice(
                            instructions = "Select the single numbered cell (c001..c256) centered on the UI element to ${chosenAction.id}.",
                            criteria = criteria128,
                        ),
                    ),
                )
                totalTokens += fineRes.totalInputTokens
                val fineAns = fineRes.answers["fine_cell"]
                selectedCellIndex = GridMath.parseCellIndex(fineAns?.choice) ?: startIdx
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
                // Native 255-cell single-pass choice (15x17 = 255) or OpenAI-compatible 256-cell
                val totalCells = config.gridMode.totalCells
                _session.update {
                    it.copy(statusLine = "R$round · ${chosenRegion.label} → ${totalCells}格定位…")
                }
                val gridBitmap = GridOverlayRenderer.drawFineGridOverlay(cropped, fineCols, fineRows, startIndex = 1)
                val gridB64 = try {
                    GridOverlayRenderer.encodeJpegBase64(gridBitmap, config.imageResolution.maxDimPx)
                } finally {
                    gridBitmap.recycle()
                }
                val criteria = LinkedHashMap<String, String>(totalCells)
                for (i in 1..totalCells) {
                    criteria[GridMath.formatCellId(i)] = ""
                }
                val fineRes = DecisionsApiClient.evaluate(
                    config = config,
                    textContext = "$sharedContext\nCropped Region: ${chosenRegion.id}. Pick the exact numbered cell (1..$totalCells) on the target element for ${chosenAction.id}.",
                    imageBase64Jpeg = gridB64,
                    questions = mapOf(
                        "fine_cell" to DecisionQuestion.Choice(
                            instructions = "Select the single numbered grid cell (c001..${GridMath.formatCellId(totalCells)}) directly over the target element to ${chosenAction.id}.",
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
        // Sub-Decision 4 (Optional Micro-Zoom Verification on Low Confidence)
        // ------------------------------------------------------------------
        if (config.microZoomEnabled && fineConf < config.confidenceThreshold) {
            _session.update { it.copy(statusLine = "R$round · 低信心微距複核 (3×3)…") }
            val microRect = GridMath.microZoomRectAround(targetPoint, cropRect, fineCols, fineRows, screenW, screenH)
            val microCrop = GridOverlayRenderer.cropRegion(screenshot, microRect)
            val microGrid = GridOverlayRenderer.drawFineGridOverlay(microCrop, 3, 3, startIndex = 1)
            val microB64 = try {
                GridOverlayRenderer.encodeJpegBase64(microGrid, 720)
            } finally {
                microCrop.recycle()
                microGrid.recycle()
            }
            val microCriteria = LinkedHashMap<String, String>(9)
            for (i in 1..9) microCriteria[GridMath.formatCellId(i)] = ""
            val microRes = DecisionsApiClient.evaluate(
                config = config,
                textContext = "$sharedContext\nMicro-zoom 3x3 refinement around candidate target.",
                imageBase64Jpeg = microB64,
                questions = mapOf(
                    "micro_cell" to DecisionQuestion.Choice(
                        instructions = "Pick the exact cell (c001..c009) centered on the target element.",
                        criteria = microCriteria,
                    ),
                ),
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

        // ------------------------------------------------------------------
        // Sub-Decision 5: Text Candidate Selection (when INPUT_TEXT)
        // ------------------------------------------------------------------
        var chosenInputText: String? = null
        if (chosenAction == ActionType.INPUT_TEXT) {
            val candidates = TaskTextExtractor.extractCandidates(task, config.quickSnippets)
            if (candidates.size == 1) {
                chosenInputText = candidates.first()
            } else if (candidates.size > 1) {
                val textCriteria = LinkedHashMap<String, String>(candidates.size)
                candidates.forEachIndexed { idx, txt ->
                    textCriteria["t%02d".format(idx + 1)] = txt
                }
                val textRes = DecisionsApiClient.evaluate(
                    config = config,
                    textContext = "$sharedContext\nChoose which text string should be entered into the focused input field.",
                    imageBase64Jpeg = fullImgB64,
                    questions = mapOf(
                        "input_candidate" to DecisionQuestion.Choice(
                            instructions = "Select the exact text string to type into the input field now.",
                            criteria = textCriteria,
                        ),
                    ),
                )
                totalTokens += textRes.totalInputTokens
                val pickKey = textRes.answers["input_candidate"]?.choice
                chosenInputText = textCriteria[pickKey] ?: candidates.first()
                subDecisions.add(
                    DecisionStepRecord(
                        stage = "文字候選",
                        questionType = "choice(${candidates.size})",
                        outcome = chosenInputText.take(18),
                        confidence = textRes.answers["input_candidate"]?.confidence ?: 0f,
                        latencyMs = textRes.latencyMs,
                    ),
                )
            }
        }

        // ------------------------------------------------------------------
        // Dispatch Positional Action
        // ------------------------------------------------------------------
        if (config.showTapMarker) {
            tapMarkerHook?.invoke(targetPoint.x, targetPoint.y)
            delay(140L)
        }

        when (chosenAction) {
            ActionType.TAP -> service.performTap(targetPoint.x, targetPoint.y)
            ActionType.DOUBLE_TAP -> service.performDoubleTap(targetPoint.x, targetPoint.y)
            ActionType.LONG_PRESS -> service.performLongPress(targetPoint.x, targetPoint.y)
            ActionType.INPUT_TEXT -> {
                service.performTap(targetPoint.x, targetPoint.y)
                delay(280L)
                if (!chosenInputText.isNullOrEmpty()) {
                    service.performInputText(chosenInputText)
                }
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
            ActionType.SWIPE_UP -> service.performSwipe(cx, screenH * 0.76f, cx, screenH * 0.24f, 340L)
            ActionType.SWIPE_DOWN -> service.performSwipe(cx, screenH * 0.28f, cx, screenH * 0.78f, 340L)
            ActionType.SWIPE_LEFT -> service.performSwipe(screenW * 0.84f, cy, screenW * 0.16f, cy, 300L)
            ActionType.SWIPE_RIGHT -> service.performSwipe(screenW * 0.16f, cy, screenW * 0.84f, cy, 300L)
            ActionType.PRESS_BACK -> service.performGlobalBack()
            ActionType.PRESS_HOME -> service.performGlobalHome()
            ActionType.PRESS_RECENTS -> service.performGlobalRecents()
            ActionType.WAIT -> delay(1100L)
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
