package com.sibha.overlay

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.hypot

class BubbleService : Service() {

    companion object {
        const val ACTION_STOP = "com.sibha.overlay.action.STOP"
        const val ACTION_RESET = "com.sibha.overlay.action.RESET"

        private const val CHANNEL_ID = "sibha_floating"
        private const val NOTIFICATION_ID = 41

        @Volatile
        var isAlive: Boolean = false
    }

    private lateinit var windowManager: WindowManager
    private val handler = Handler(Looper.getMainLooper())

    private var root: FrameLayout? = null
    private var orb: SibhaOrbView? = null
    private var params: WindowManager.LayoutParams? = null

    private var panelView: FrameLayout? = null
    private var panelCountView: TextView? = null
    private val panelChips = mutableListOf<Pair<Int, TextView>>()
    private var panelClosing = false

    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false
    private var longPressed = false
    private var touchSlop = 24

    private var snapAnimator: ValueAnimator? = null

    private val longPressRunnable = Runnable {
        val frame = root ?: return@Runnable
        if (!dragging) {
            longPressed = true
            frame.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            showPanel()
        }
    }

    private val stateListener: () -> Unit = { refreshState() }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        addBubble()
        if (root == null) {
            stopSelf()
            return
        }

        SibhaState.addListener(stateListener)
        isAlive = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESET -> SibhaState.reset(this)
            else -> if (root == null) addBubble()
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        dismissPanel(animated = false)
        root?.post { snapIntoBounds() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        SibhaState.removeListener(stateListener)
        handler.removeCallbacksAndMessages(null)
        snapAnimator?.cancel()
        removePanelNow()
        root?.let { runCatching { windowManager.removeView(it) } }
        root = null
        orb = null
        params = null
        isAlive = false
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun dpf(value: Float): Float = value * resources.displayMetrics.density

    private fun screenWidth(): Int = resources.displayMetrics.widthPixels

    private fun screenHeight(): Int = resources.displayMetrics.heightPixels

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(24)
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Floating sibha",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps the sibha orb available above other apps"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val resetIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BubbleService::class.java).setAction(ACTION_RESET),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val hideIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, BubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val icon = Icon.createWithResource(this, R.drawable.ic_stat_sibha)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sibha)
            .setContentTitle("Sibha · ${SibhaState.count(this)}")
            .setContentText("Tap the floating orb to count")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(icon, "Reset", resetIntent).build())
            .addAction(Notification.Action.Builder(icon, "Hide", hideIntent).build())
            .build()
    }

    private fun updateNotification() {
        if (!isAlive) return
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification())
    }

    private fun addBubble() {
        if (root != null) return
        if (!Settings.canDrawOverlays(this)) return

        val orbSize = dp(84)
        val padding = dp(10)
        val winSize = orbSize + padding * 2

        val orbView = SibhaOrbView(this).apply {
            contentDescription = "Sibha counter. Tap to count, long-press for options."
            update(
                SibhaState.count(this@BubbleService),
                SibhaState.target(this@BubbleService),
                animate = false
            )
        }

        val frame = FrameLayout(this).apply {
            setPadding(padding, padding, padding, padding)
            addView(orbView, FrameLayout.LayoutParams(orbSize, orbSize, Gravity.CENTER))
            setOnTouchListener { view, event -> handleTouch(view, event) }
        }

        val savedX = Prefs.posX(this)
        val savedY = Prefs.posY(this)
        val initialX = if (savedX == Int.MIN_VALUE) {
            (screenWidth() - winSize - dp(14)).coerceAtLeast(0)
        } else {
            savedX
        }
        val initialY = if (savedY == Int.MIN_VALUE) {
            (screenHeight() * 0.42f).toInt()
        } else {
            savedY
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY.coerceIn(
                statusBarHeight(),
                (screenHeight() - winSize - dp(8)).coerceAtLeast(statusBarHeight())
            )
        }

        val added = runCatching {
            windowManager.addView(frame, lp)
        }.isSuccess
        if (!added) return

        root = frame
        orb = orbView
        params = lp
        frame.post { snapIntoBounds() }
    }

    private fun handleTouch(view: View, event: MotionEvent): Boolean {
        val lp = params ?: return false
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                startX = lp.x
                startY = lp.y
                dragging = false
                longPressed = false
                handler.postDelayed(longPressRunnable, 460)
                view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(80).start()
                true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                    dragging = true
                    handler.removeCallbacks(longPressRunnable)
                }
                if (dragging) {
                    val w = root?.width ?: dp(104)
                    val h = root?.height ?: dp(104)
                    lp.x = (startX + dx.toInt()).coerceIn(0, (screenWidth() - w).coerceAtLeast(0))
                    lp.y = (startY + dy.toInt()).coerceIn(
                        statusBarHeight(),
                        (screenHeight() - h - dp(4)).coerceAtLeast(statusBarHeight())
                    )
                    runCatching { windowManager.updateViewLayout(view, lp) }
                }
                true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                view.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    when {
                        !dragging && !longPressed -> {
                            view.performClick()
                            increment()
                        }
                        dragging -> snapToEdge()
                    }
                }
                true
            }

            else -> false
        }
    }

    private fun snapToEdge() {
        val lp = params ?: return
        val frame = root ?: return
        val margin = dp(12)
        val targetX = if (lp.x + frame.width / 2 < screenWidth() / 2) {
            margin
        } else {
            screenWidth() - frame.width - margin
        }.coerceAtLeast(0)

        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofInt(lp.x, targetX).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                lp.x = it.animatedValue as Int
                runCatching { windowManager.updateViewLayout(frame, lp) }
            }
            start()
        }
        Prefs.setPos(this, targetX, lp.y)
    }

    private fun snapIntoBounds() {
        val lp = params ?: return
        val frame = root ?: return
        val w = if (frame.width > 0) frame.width else dp(104)
        val h = if (frame.height > 0) frame.height else dp(104)
        lp.x = lp.x.coerceIn(0, (screenWidth() - w).coerceAtLeast(0))
        lp.y = lp.y.coerceIn(
            statusBarHeight(),
            (screenHeight() - h - dp(4)).coerceAtLeast(statusBarHeight())
        )
        runCatching { windowManager.updateViewLayout(frame, lp) }
        Prefs.setPos(this, lp.x, lp.y)
    }

    private fun increment() {
        val completed = SibhaState.increment(this)
        if (completed) {
            Haptics.complete(this)
        } else {
            root?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        orb?.pulse()
    }

    private fun refreshState() {
        orb?.update(SibhaState.count(this), SibhaState.target(this), animate = true)
        panelCountView?.text = SibhaState.count(this).toString()
        refreshPanelChips()
        updateNotification()
    }

    private fun showPanel() {
        if (panelView != null) return
        panelClosing = false
        panelChips.clear()

        val scrim = FrameLayout(this).apply {
            setBackgroundColor(0xC20A0F0C.toInt())
            isClickable = true
            setOnClickListener { dismissPanel() }
            alpha = 0f
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dp(24), dp(22), dp(24), dp(22))
            background = GradientDrawable().apply {
                cornerRadius = dpf(28f)
                setColor(0xF7131B17.toInt())
                setStroke(dp(1), 0xFF243329.toInt())
            }
            alpha = 0f
            scaleX = 0.94f
            scaleY = 0.94f
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "Sibha"
            typeface = Typeface.create("serif", Typeface.NORMAL)
            setTextColor(0xFFD8BA7C.toInt())
            textSize = 20f
        }
        val close = TextView(this).apply {
            text = "✕"
            textSize = 16f
            setTextColor(0xFF7F8F85.toInt())
            setPadding(dp(10), dp(6), dp(6), dp(6))
            isClickable = true
            setOnClickListener { dismissPanel() }
        }
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(close)
        card.addView(header)

        card.addView(label("سُبْحَانَ اللَّهِ", 25f, 0xFFF4EFE3.toInt(), "serif").apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        })

        val countRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        val minus = circleButton("−") { changeCount(-1) }
        val plus = circleButton("+") { changeCount(1) }

        val countColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val countView = TextView(this).apply {
            text = SibhaState.count(this@BubbleService).toString()
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            setTextColor(0xFFF4EFE3.toInt())
            textSize = 44f
            gravity = Gravity.CENTER
        }
        val total = label("TOTAL", 9f, 0xFF7F8F85.toInt(), "sans-serif-medium").apply {
            letterSpacing = 0.3f
            gravity = Gravity.CENTER
        }
        countColumn.addView(countView)
        countColumn.addView(total)
        countRow.addView(minus)
        countRow.addView(
            countColumn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        countRow.addView(plus)
        card.addView(countRow)
        panelCountView = countView

        card.addView(label("TARGET", 9f, 0xFF7F8F85.toInt(), "sans-serif-medium").apply {
            letterSpacing = 0.3f
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(8))
        })

        val targetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        listOf(33 to "33", 99 to "99", 0 to "∞").forEach { (value, text) ->
            val chip = TextView(this).apply {
                this.text = text
                textSize = 14f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(20), dp(9), dp(20), dp(9))
                isClickable = true
                setOnClickListener {
                    SibhaState.setTarget(this@BubbleService, value)
                    Haptics.tick(it)
                }
            }
            targetRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(5)
                    marginEnd = dp(5)
                }
            )
            panelChips.add(value to chip)
        }
        card.addView(targetRow)

        card.addView(View(this).apply {
            setBackgroundColor(0xFF1F2C25.toInt())
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(20)
        })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(16), 0, 0)
        }
        val resetButton = pillButton("Reset", false) { view ->
            SibhaState.reset(this)
            Haptics.tick(view)
            orb?.pulse()
        }
        val hideButton = pillButton("Hide", true) { view ->
            Haptics.tick(view)
            stopSelf()
        }
        actions.addView(
            resetButton,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
        )
        actions.addView(
            hideButton,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
            }
        )
        card.addView(actions)

        card.addView(label("Tap the orb to count · drag it anywhere", 11f, 0xFF66756C.toInt()).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        })

        val cardWidth = (screenWidth() - dp(48)).coerceAtMost(dp(360))
        val center = FrameLayout(this).apply {
            isClickable = true
            setOnClickListener { dismissPanel() }
            addView(
                card,
                FrameLayout.LayoutParams(
                    cardWidth,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            )
        }
        val scroller = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setPadding(0, dp(18), 0, dp(18))
            addView(
                center,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }
        scrim.addView(
            scroller,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        val added = runCatching { windowManager.addView(scrim, lp) }.isSuccess
        if (!added) return

        panelView = scrim
        refreshPanelChips()
        scrim.animate().alpha(1f).setDuration(150).start()
        card.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(220)
            .setInterpolator(OvershootInterpolator(1f))
            .start()
    }

    private fun dismissPanel(animated: Boolean = true) {
        val view = panelView ?: return
        if (panelClosing) return
        panelClosing = true
        if (animated) {
            view.animate().alpha(0f).setDuration(140).withEndAction { removePanelNow() }.start()
        } else {
            removePanelNow()
        }
    }

    private fun removePanelNow() {
        panelView?.let { runCatching { windowManager.removeView(it) } }
        panelView = null
        panelCountView = null
        panelChips.clear()
        panelClosing = false
    }

    private fun refreshPanelChips() {
        val current = SibhaState.target(this)
        panelChips.forEach { (value, chip) ->
            val selected = value == current
            chip.setTextColor(if (selected) 0xFF141A16.toInt() else 0xFFD5DDD6.toInt())
            chip.background = GradientDrawable().apply {
                cornerRadius = dpf(22f)
                if (selected) {
                    setColor(0xFFD8BA7C.toInt())
                } else {
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(1), 0xFF2B3A31.toInt())
                }
            }
        }
    }

    private fun changeCount(delta: Int) {
        val completed = if (delta > 0) {
            SibhaState.increment(this)
        } else {
            SibhaState.decrement(this)
            false
        }
        if (completed) Haptics.complete(this) else panelView?.let { Haptics.tick(it) }
        orb?.pulse()
    }

    private fun label(
        text: String,
        size: Float,
        color: Int,
        family: String = "sans-serif"
    ): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        typeface = Typeface.create(family, Typeface.NORMAL)
    }

    private fun circleButton(symbol: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = symbol
        textSize = 22f
        gravity = Gravity.CENTER
        setTextColor(0xFFE6E0D4.toInt())
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)
            setStroke(dp(1), 0xFF2B3A31.toInt())
        }
        isClickable = true
        layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        setOnClickListener { onClick() }
    }

    private fun pillButton(
        text: String,
        filled: Boolean,
        onClick: (View) -> Unit
    ): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (filled) 0xFF141A16.toInt() else 0xFFE4E9E4.toInt())
        setPadding(0, dp(13), 0, dp(13))
        background = GradientDrawable().apply {
            cornerRadius = dpf(26f)
            if (filled) {
                setColor(0xFFD8BA7C.toInt())
            } else {
                setColor(Color.TRANSPARENT)
                setStroke(dp(1), 0xFF2B3A31.toInt())
            }
        }
        isClickable = true
        setOnClickListener { onClick(it) }
    }
}
