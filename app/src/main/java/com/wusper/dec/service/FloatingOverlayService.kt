package com.wusper.dec.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.wusper.dec.MainActivity
import com.wusper.dec.R
import com.wusper.dec.engine.DecisionAgentEngine
import com.wusper.dec.model.AgentState
import com.wusper.dec.model.ConfigStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var orbView: View? = null
    private var orbParams: WindowManager.LayoutParams? = null
    private var orbLabel: TextView? = null

    private var panelView: View? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var panelInput: EditText? = null
    private var panelRoundBadge: TextView? = null
    private var panelStatusText: TextView? = null
    private var panelRunBtn: TextView? = null
    private var panelPauseBtn: TextView? = null

    private var reticleView: View? = null
    private var reticleParams: WindowManager.LayoutParams? = null

    private var isExpanded = false

    override fun onCreate() {
        super.onCreate()
        ConfigStore.init(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        startForegroundNotification()
        createOrbView()
        createPanelView()
        createReticleView()

        DecisionAgentEngine.setOverlayRunning(true)
        DecisionAgentEngine.overlayVisibilityHook = { hidden ->
            mainHandler.post {
                val vis = if (hidden) View.INVISIBLE else View.VISIBLE
                if (isExpanded) {
                    panelView?.visibility = vis
                } else {
                    orbView?.visibility = vis
                }
            }
        }
        DecisionAgentEngine.tapMarkerHook = { x, y ->
            mainHandler.post { flashTapReticle(x, y) }
        }

        serviceScope.launch {
            DecisionAgentEngine.session.collectLatest { session ->
                val running = session.state == AgentState.RUNNING
                val paused = session.state == AgentState.PAUSED
                orbLabel?.text = when {
                    running -> "R${session.currentRound}"
                    paused -> "||"
                    else -> "DEC"
                }
                panelRoundBadge?.text = "${session.currentRound} / ${session.maxRounds}"
                panelStatusText?.text = session.statusLine
                panelRunBtn?.text = if (running || paused) "■ 停止" else "▶ 執行"
                panelPauseBtn?.visibility = if (running || paused) View.VISIBLE else View.GONE
                panelPauseBtn?.text = if (paused) "▶ 繼續" else "❚❚ 暫停"
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            DecisionAgentEngine.stopTask()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_EXPAND) {
            setExpanded(true)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        DecisionAgentEngine.overlayVisibilityHook = null
        DecisionAgentEngine.tapMarkerHook = null
        DecisionAgentEngine.setOverlayRunning(false)
        serviceScope.cancel()
        orbView?.let { runCatching { windowManager.removeView(it) } }
        panelView?.let { runCatching { windowManager.removeView(it) } }
        reticleView?.let { runCatching { windowManager.removeView(it) } }
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun createOrbView() {
        val size = dp(52)
        val container = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#0B0B0C"))
                setStroke(dp(2), Color.WHITE)
            }
            elevation = dp(6).toFloat()
        }

        val label = TextView(this).apply {
            text = "DEC"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        orbLabel = label
        container.addView(label, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val params = WindowManager.LayoutParams(
            size,
            size,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(14)
            y = dp(220)
        }

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > dp(5) || abs(dy) > dp(5)) moved = true
                    params.x = startX + dx
                    params.y = startY + dy
                    runCatching { windowManager.updateViewLayout(container, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        setExpanded(true)
                    } else {
                        // Snap to nearest horizontal edge
                        val screenW = resources.displayMetrics.widthPixels
                        params.x = if (params.x + size / 2 < screenW / 2) dp(10) else screenW - size - dp(10)
                        params.y = params.y.coerceIn(dp(40), resources.displayMetrics.heightPixels - size - dp(80))
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    true
                }
                else -> false
            }
        }

        orbView = container
        orbParams = params
        windowManager.addView(container, params)
    }

    private fun createPanelView() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(Color.WHITE)
                setStroke(dp(1), Color.parseColor("#0B0B0C"))
            }
            elevation = dp(10).toFloat()
            visibility = View.GONE
        }

        // Top Header Row
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "◎ Wusper Dec"
            setTextColor(Color.parseColor("#0B0B0C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val badge = TextView(this).apply {
            text = "0 / ${ConfigStore.config.value.maxRounds}"
            setTextColor(Color.parseColor("#0B0B0C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(99).toFloat()
                setColor(Color.parseColor("#F5F5F7"))
                setStroke(dp(1), Color.parseColor("#E4E4E7"))
            }
        }
        panelRoundBadge = badge

        val collapseBtn = makeSmallChip("—") { setExpanded(false) }
        val closeBtn = makeSmallChip("✕") {
            DecisionAgentEngine.stopTask()
            stopSelf()
        }

        header.addView(title)
        header.addView(badge)
        header.addView(collapseBtn, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginStart = dp(6) })
        header.addView(closeBtn, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginStart = dp(4) })
        root.addView(header)

        // Task Input Field
        val input = EditText(this).apply {
            hint = "輸入自動執行任務…"
            setHintTextColor(Color.parseColor("#6E6E73"))
            setTextColor(Color.parseColor("#0B0B0C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 3
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#F5F5F7"))
                setStroke(dp(1), Color.parseColor("#E4E4E7"))
            }
        }
        panelInput = input
        root.addView(
            input,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            },
        )

        // Action Buttons Row
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val runBtn = TextView(this).apply {
            text = "▶ 執行"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(99).toFloat()
                setColor(Color.parseColor("#0B0B0C"))
            }
            setOnClickListener {
                val st = DecisionAgentEngine.session.value.state
                if (st == AgentState.RUNNING || st == AgentState.PAUSED) {
                    DecisionAgentEngine.stopTask()
                } else {
                    val prompt = panelInput?.text?.toString()?.trim().orEmpty()
                    if (prompt.isNotBlank()) {
                        setExpanded(false)
                        DecisionAgentEngine.startTask(this@FloatingOverlayService, prompt)
                    }
                }
            }
        }
        panelRunBtn = runBtn

        val pauseBtn = TextView(this).apply {
            text = "❚❚ 暫停"
            setTextColor(Color.parseColor("#0B0B0C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
            background = GradientDrawable().apply {
                cornerRadius = dp(99).toFloat()
                setColor(Color.parseColor("#F5F5F7"))
                setStroke(dp(1), Color.parseColor("#0B0B0C"))
            }
            setOnClickListener { DecisionAgentEngine.togglePause() }
        }
        panelPauseBtn = pauseBtn

        val openAppBtn = TextView(this).apply {
            text = "⚙ 設定"
            setTextColor(Color.parseColor("#0B0B0C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(99).toFloat()
                setColor(Color.parseColor("#F5F5F7"))
                setStroke(dp(1), Color.parseColor("#E4E4E7"))
            }
            setOnClickListener {
                setExpanded(false)
                val i = Intent(this@FloatingOverlayService, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                }
                startActivity(i)
            }
        }

        actionRow.addView(runBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        actionRow.addView(pauseBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
        actionRow.addView(openAppBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
        root.addView(
            actionRow,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            },
        )

        // Status Line
        val status = TextView(this).apply {
            text = "就緒"
            setTextColor(Color.parseColor("#6E6E73"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 2
        }
        panelStatusText = status
        root.addView(
            status,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            },
        )

        val panelWidth = (resources.displayMetrics.widthPixels * 0.88f).toInt().coerceAtMost(dp(360))
        val params = WindowManager.LayoutParams(
            panelWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(76)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        }

        panelView = root
        panelParams = params
        windowManager.addView(root, params)
    }

    private fun createReticleView() {
        val size = dp(34)
        val marker = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(65, 11, 11, 12))
                setStroke(dp(2), Color.WHITE)
            }
            visibility = View.GONE
        }
        val params = WindowManager.LayoutParams(
            size,
            size,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        reticleView = marker
        reticleParams = params
        windowManager.addView(marker, params)
    }

    private fun flashTapReticle(x: Float, y: Float) {
        val v = reticleView ?: return
        val p = reticleParams ?: return
        val half = dp(17)
        p.x = (x - half).toInt()
        p.y = (y - half).toInt()
        v.visibility = View.VISIBLE
        runCatching { windowManager.updateViewLayout(v, p) }
        mainHandler.postDelayed({ v.visibility = View.GONE }, 260L)
    }

    private fun makeSmallChip(text: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor("#0B0B0C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#F5F5F7"))
                setStroke(dp(1), Color.parseColor("#E4E4E7"))
            }
            setOnClickListener { onClick() }
        }

    private fun setExpanded(expand: Boolean) {
        isExpanded = expand
        orbView?.visibility = if (expand) View.GONE else View.VISIBLE
        panelView?.visibility = if (expand) View.VISIBLE else View.GONE
        if (expand) {
            panelInput?.requestFocus()
        }
    }

    private fun startForegroundNotification() {
        val channelId = "wusper_dec_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Wusper Dec 懸浮引擎",
                NotificationManager.IMPORTANCE_LOW,
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Wusper Dec 懸浮窗運行中")
            .setContentText("點擊懸浮球展開任務輸入框")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "停止", stopIntent)
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    companion object {
        const val ACTION_STOP = "com.wusper.dec.STOP_OVERLAY"
        const val ACTION_EXPAND = "com.wusper.dec.EXPAND_OVERLAY"
        private const val NOTIFICATION_ID = 4102

        fun start(context: Context, expand: Boolean = false) {
            val intent = Intent(context, FloatingOverlayService::class.java).apply {
                if (expand) action = ACTION_EXPAND
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingOverlayService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
