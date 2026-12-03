package com.whispercppdemo.overlay

import android.Manifest
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.whispercppdemo.MainActivity
import com.whispercppdemo.R
import com.whispercppdemo.appGraph
import com.whispercppdemo.data.Kind
import com.whispercppdemo.data.Transcript
import com.whispercppdemo.live.LiveTranscriber
import com.whispercppdemo.models.ModelStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * The floating microphone. It lives on top of every app (and every keyboard), so you keep using your normal keyboard.
 *
 *  - tap            : start dictating with the last used row; tap again (or "Done") to insert the text
 *  - hold and slide : the menu opens; slide onto a row (language / translate / quick note) and release to start
 *  - drag           : move the bubble; it snaps to the nearest screen edge
 *
 * Audio is recorded and recognised by the same offline whisper.cpp model as the rest of the app. The text is typed into
 * the focused field by [DictationAccessibilityService].
 */
class OverlayService : Service() {
    private enum class State { IDLE, LOADING, RECORDING, FINISHING }

    private val main = Handler(Looper.getMainLooper())
    private val graph get() = appGraph
    private lateinit var wm: WindowManager

    private lateinit var bubble: BubbleView
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private var bubbleAdded = false

    // menu (hold and slide)
    private var menu: LinearLayout? = null
    private var menuRows: List<Pair<View, DictationProfile>> = emptyList()
    private var highlighted: DictationProfile? = null

    // recording card, cancel button, result pill
    private var card: LinearLayout? = null
    private var cardDot: TextView? = null
    private var cardStatus: TextView? = null
    private var cardTimer: TextView? = null
    private var cardText: TextView? = null
    private var cancelButton: FrameLayout? = null
    private var cancelParams: WindowManager.LayoutParams? = null
    private var pill: LinearLayout? = null

    // session
    private var state = State.IDLE
    private var profile: DictationProfile? = null
    private var session: LiveTranscriber? = null
    private var startedAt = 0L
    @Volatile private var latestLines: List<String> = emptyList()
    private var partialText = ""

    // last result (for "Use raw" / "Flag")
    private var lastRaw = ""
    private var lastText = ""
    private var lastProfile: DictationProfile? = null
    private var lastDuration = 0L
    private var lastHistoryId = -1L
    private var lastTitle = ""

    // touch handling
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false
    private var menuOpen = false
    private val touchSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }

    private val longPress = Runnable { openMenu() }
    private val hidePill = Runnable { removePill() }
    private val tick = object : Runnable {
        override fun run() {
            if (state != State.RECORDING) {
                return
            }
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            val seconds = elapsed / 1000
            cardTimer?.text = String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
            cardDot?.alpha = if ((elapsed / 500) % 2 == 0L) 1f else 0.35f
            if (elapsed >= MAX_SESSION_MS) {
                finish()
            } else {
                main.postDelayed(this, 250)
            }
        }
    }

    // ------------------------------------------------------------------ lifecycle

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            graph.settings.overlayEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (!canRun(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!startInForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!bubbleAdded) {
            addBubble()
            // load the model now so the first dictation starts quickly
            graph.scope.launch {
                if (graph.engine.context == null && ModelStorage.hasAccess(applicationContext)) {
                    graph.engine.ensureLoaded()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        session?.abort()
        session = null
        removeMenu()
        removeCard()
        removePill()
        if (bubbleAdded) {
            try {
                wm.removeView(bubble)
            } catch (e: Exception) {
                // already gone
            }
            bubbleAdded = false
        }
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (bubbleAdded) {
            removeMenu()
            placeBubble(graph.settings.overlayOnRight, graph.settings.overlayYFraction)
            layoutAttached()
        }
    }

    private fun startInForeground(): Boolean {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Floating microphone", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val hide = PendingIntent.getService(
            this, 2, Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Floating microphone is on")
            .setContentText("Tap the mic over any app to dictate. Works offline.")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_close), "Hide", hide).build())
            .build()
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    private fun screenW(): Int =
        if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.width()
        else android.util.DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }.widthPixels

    private fun screenH(): Int =
        if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.height()
        else android.util.DisplayMetrics().also { wm.defaultDisplay.getRealMetrics(it) }.heightPixels

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(24f)
    }

    private fun bubbleSize() = dp(56f)

    private fun rounded(color: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 0f): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            if (strokeDp > 0f) {
                setStroke(dp(strokeDp), strokeColor)
            }
        }

    private fun windowParams(w: Int, h: Int, gravity: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { this.gravity = gravity }

    private fun addWindow(view: View, params: WindowManager.LayoutParams): Boolean =
        try {
            wm.addView(view, params)
            true
        } catch (e: Exception) {
            false
        }

    private fun removeWindow(view: View?) {
        if (view == null) {
            return
        }
        try {
            wm.removeView(view)
        } catch (e: Exception) {
            // not attached
        }
    }

    private fun label(text: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            if (bold) {
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
        }

    private fun badgeView(text: String): TextView =
        label(text, 10f, Color.WHITE, true).apply {
            background = rounded(Color.parseColor("#1A73E8"), 5f)
            setPadding(dp(6f), dp(1f), dp(6f), dp(1f))
        }

    // ------------------------------------------------------------------ bubble

    private fun addBubble() {
        bubble = BubbleView(this).apply {
            contentDescription = "Dictate with Whisper Live"
            setOnTouchListener { _, event -> onBubbleTouch(event) }
        }
        bubbleParams = windowParams(bubbleSize(), bubbleSize(), Gravity.TOP or Gravity.START)
        placeBubble(graph.settings.overlayOnRight, graph.settings.overlayYFraction)
        bubbleAdded = addWindow(bubble, bubbleParams)
    }

    private fun placeBubble(onRight: Boolean, yFraction: Float) {
        val margin = dp(4f)
        bubbleParams.x = if (onRight) screenW() - bubbleSize() - margin else margin
        bubbleParams.y = clampY((screenH() * yFraction).toInt())
        if (bubbleAdded) {
            updateBubble()
        }
    }

    private fun clampY(y: Int): Int = y.coerceIn(statusBarHeight(), max(statusBarHeight(), screenH() - bubbleSize() - dp(48f)))

    private fun updateBubble() {
        try {
            wm.updateViewLayout(bubble, bubbleParams)
        } catch (e: Exception) {
            // not attached
        }
    }

    /** Keeps the cancel button next to the bubble while it moves. */
    private fun layoutAttached() {
        val button = cancelButton
        val p = cancelParams
        if (button != null && p != null) {
            val size = dp(40f)
            p.x = bubbleParams.x + (bubbleSize() - size) / 2
            val below = bubbleParams.y + bubbleSize() + dp(4f)
            p.y = if (below + size < screenH() - dp(8f)) below else bubbleParams.y - size - dp(4f)
            try {
                wm.updateViewLayout(button, p)
            } catch (e: Exception) {
                // not attached
            }
        }
    }

    private fun snapToEdge() {
        val center = bubbleParams.x + bubbleSize() / 2
        val right = center > screenW() / 2
        val margin = dp(4f)
        val target = if (right) screenW() - bubbleSize() - margin else margin
        graph.settings.overlayOnRight = right
        graph.settings.overlayYFraction = bubbleParams.y.toFloat() / max(1, screenH())
        ValueAnimator.ofInt(bubbleParams.x, target).apply {
            duration = 180
            addUpdateListener {
                bubbleParams.x = it.animatedValue as Int
                updateBubble()
                layoutAttached()
            }
            start()
        }
    }

    private fun onBubbleTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                startX = bubbleParams.x
                startY = bubbleParams.y
                dragging = false
                menuOpen = false
                if (state == State.IDLE) {
                    main.postDelayed(longPress, LONG_PRESS_MS)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (menuOpen) {
                    highlightAt(e.rawX, e.rawY)
                } else {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && hypot(dx, dy) > touchSlop) {
                        dragging = true
                        main.removeCallbacks(longPress)
                    }
                    if (dragging) {
                        bubbleParams.x = (startX + dx).toInt().coerceIn(0, screenW() - bubbleSize())
                        bubbleParams.y = clampY((startY + dy).toInt())
                        updateBubble()
                        layoutAttached()
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                main.removeCallbacks(longPress)
                when {
                    menuOpen -> {
                        val picked = highlighted
                        removeMenu()
                        menuOpen = false
                        if (picked != null) {
                            startRecording(picked)
                        }
                    }
                    dragging -> snapToEdge()
                    else -> onBubbleTap()
                }
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> {
                main.removeCallbacks(longPress)
                if (menuOpen) {
                    removeMenu()
                    menuOpen = false
                }
                if (dragging) {
                    snapToEdge()
                }
                dragging = false
            }
        }
        return true
    }

    private fun onBubbleTap() {
        when (state) {
            State.IDLE -> {
                val rows = DictationProfile.fromSettings(graph.settings)
                val last = graph.settings.overlayLastProfile
                startRecording(rows.firstOrNull { it.id == last } ?: rows.first())
            }
            State.RECORDING -> finish()
            State.LOADING -> cancel()
            State.FINISHING -> Unit
        }
    }

    // ------------------------------------------------------------------ hold-and-slide menu

    private fun openMenu() {
        if (state != State.IDLE || dragging) {
            return
        }
        removePill()
        val rows = DictationProfile.fromSettings(graph.settings)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val hint = label("Slide onto a row · Release on mic to cancel", 11f, Color.parseColor("#C9C9CF")).apply {
            background = rounded(Color.parseColor("#F0232327"), 12f, Color.parseColor("#3A3A40"), 1f)
            setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
            gravity = Gravity.CENTER
        }
        container.addView(hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(6f)
        })
        val built = ArrayList<Pair<View, DictationProfile>>()
        for (row in rows) {
            val view = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10f), dp(8f), dp(14f), dp(8f))
                background = rowBackground(false)
            }
            val tag = label(row.badge, 11f, Color.parseColor("#9DB8F5"), true).apply {
                gravity = Gravity.CENTER
                background = rounded(Color.parseColor("#2A3550"), 8f)
            }
            view.addView(tag, LinearLayout.LayoutParams(dp(44f), dp(32f)).apply { marginEnd = dp(12f) })
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(label(row.name, 15f, Color.WHITE, true))
            texts.addView(label(row.detail, 12f, Color.parseColor("#A0A0A8")))
            view.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            container.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(6f)
            })
            built.add(view to row)
        }
        val width = dp(230f)
        container.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val height = container.measuredHeight
        val onRight = bubbleParams.x + bubbleSize() / 2 > screenW() / 2
        val params = windowParams(width, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
            x = if (onRight) max(0, bubbleParams.x - width - dp(8f)) else bubbleParams.x + bubbleSize() + dp(8f)
            y = (bubbleParams.y + bubbleSize() / 2 - height / 2).coerceIn(statusBarHeight(), max(statusBarHeight(), screenH() - height - dp(24f)))
        }
        if (addWindow(container, params)) {
            menu = container
            menuRows = built
            highlighted = null
            menuOpen = true
            bubble.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        }
    }

    private fun rowBackground(selected: Boolean): GradientDrawable =
        if (selected) rounded(Color.parseColor("#F0243350"), 14f, Color.parseColor("#8AB4F8"), 1.5f)
        else rounded(Color.parseColor("#F01C1C20"), 14f, Color.parseColor("#3A3A40"), 1f)

    private fun highlightAt(rawX: Float, rawY: Float) {
        var hit: DictationProfile? = null
        val loc = IntArray(2)
        for ((view, row) in menuRows) {
            view.getLocationOnScreen(loc)
            val inside = rawX >= loc[0] - dp(24f) && rawX <= loc[0] + view.width + dp(24f) && rawY >= loc[1] && rawY <= loc[1] + view.height
            view.background = rowBackground(inside)
            if (inside) {
                hit = row
            }
        }
        highlighted = hit
    }

    private fun removeMenu() {
        removeWindow(menu)
        menu = null
        menuRows = emptyList()
        highlighted = null
    }

    // ------------------------------------------------------------------ dictation session

    private fun startRecording(p: DictationProfile) {
        if (state != State.IDLE) {
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showPill("Allow the microphone in Whisper Live first", emptyList())
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (graph.recorder.isRecording) {
            showPill("Stop the recording in Whisper Live first", emptyList())
            return
        }
        removePill()
        profile = p
        graph.settings.overlayLastProfile = p.id
        latestLines = emptyList()
        partialText = ""
        state = State.LOADING
        bubble.badge = p.badge
        bubble.mode = BubbleView.Mode.RECORDING
        showCard(p)
        showCancelButton()
        setCard("Loading model…", Color.parseColor("#E0A030"))
        graph.scope.launch {
            val error = graph.engine.ensureLoaded()
            main.post {
                when {
                    state != State.LOADING -> Unit
                    error != null -> {
                        resetUi()
                        showPill(error, emptyList(), 7000)
                    }
                    else -> beginSession(p)
                }
            }
        }
    }

    private fun beginSession(p: DictationProfile) {
        val s = LiveTranscriber(
            initialLines = emptyList(),
            transcribe = { audio -> graph.engine.transcribeLive(audio, graph.personalization.prompt, p.language, p.translate) },
            onText = { lines, partial ->
                latestLines = lines
                main.post {
                    partialText = partial
                    updateCardText()
                }
            },
            onLevel = { level -> bubble.level = level; bubble.postInvalidate() },
            onInference = { _, _ -> },
            onError = { message ->
                main.post {
                    if (state == State.RECORDING || state == State.LOADING) {
                        cancel()
                        showPill(message, emptyList(), 7000)
                    }
                }
            },
            postProcess = { text -> graph.personalization.rules.apply(text) }
        )
        session = s
        s.start(graph.scope)
        state = State.RECORDING
        startedAt = SystemClock.elapsedRealtime()
        setCard("Streaming", Color.parseColor("#E5484D"))
        updateCardText()
        main.post(tick)
    }

    /** "Done": stop listening, finish the last words, clean the text and insert it. */
    private fun finish() {
        if (state != State.RECORDING) {
            return
        }
        val p = profile ?: return
        state = State.FINISHING
        main.removeCallbacks(tick)
        bubble.mode = BubbleView.Mode.BUSY
        setCard(if (p.polish) "Polishing" else "Finishing", Color.parseColor("#8AB4F8"))
        val s = session
        session = null
        val duration = SystemClock.elapsedRealtime() - startedAt
        graph.scope.launch {
            s?.stop()
            val raw = latestLines.joinToString(" ").trim()
            val text = if (p.polish && raw.isNotEmpty()) TextPolisher.polish(raw, if (p.translate) "en" else p.language) else raw
            main.post { deliver(p, raw, text, duration) }
        }
    }

    private fun cancel() {
        main.removeCallbacks(tick)
        session?.abort()
        session = null
        latestLines = emptyList()
        resetUi()
    }

    private fun resetUi() {
        state = State.IDLE
        main.removeCallbacks(tick)
        bubble.mode = BubbleView.Mode.IDLE
        bubble.badge = null
        bubble.level = 0f
        removeCard()
        removeCancelButton()
    }

    /** Types the text into the focused field (or copies it when that is not possible) and shows the result pill. */
    private fun deliver(p: DictationProfile, raw: String, text: String, durationMs: Long) {
        resetUi()
        if (raw.isEmpty()) {
            showPill("Nothing heard", emptyList(), 3000)
            return
        }
        val service = DictationAccessibilityService.instance
        val inserted = service?.insert(text) == true
        lastRaw = raw
        lastText = text
        lastProfile = p
        lastDuration = durationMs
        lastHistoryId = -1L
        lastTitle = "Dictation " + SimpleDateFormat("d MMM yyyy HH:mm", Locale.getDefault()).format(Date())
        if (graph.settings.autoSaveLive) {
            saveToHistory(flagged = false)
        }
        val tag = p.badge
        if (inserted) {
            val actions = ArrayList<Triple<String, Int, () -> Unit>>()
            if (p.polish && raw != text) {
                actions.add(Triple("Use raw", Color.parseColor("#8AB4F8")) { useRaw() })
            }
            actions.add(Triple("Flag", Color.parseColor("#F0A030")) { flag() })
            showPill(tag + " · " + (if (p.polish) "Polished & inserted" else "Inserted"), actions, 6000)
        } else {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Whisper Live", text))
            val why = if (service == null) "turn on text insertion in Whisper Live" else "tap a text field first, then paste"
            showPill("$tag · Copied — $why", listOf(Triple("Flag", Color.parseColor("#F0A030")) { flag() }), 8000)
        }
    }

    private fun useRaw() {
        val replaced = DictationAccessibilityService.instance?.replaceLast(lastText, lastRaw) == true
        if (replaced) {
            lastText = lastRaw
            showPill("Raw text restored", listOf(Triple("Flag", Color.parseColor("#F0A030")) { flag() }), 4000)
        } else {
            showPill("Could not replace it — the field changed", emptyList(), 4000)
        }
    }

    private fun flag() {
        saveToHistory(flagged = true)
        showPill("Flagged — saved in History", emptyList(), 3000)
    }

    private fun saveToHistory(flagged: Boolean) {
        val p = lastProfile ?: return
        val raw = lastRaw
        val text = lastText
        val title = (if (flagged) "⚑ " else "") + lastTitle
        val existing = lastHistoryId
        val duration = lastDuration
        graph.scope.launch(Dispatchers.IO) {
            val body = if (flagged && raw != text) "$text\n\n— raw —\n$raw" else text
            if (existing > 0) {
                graph.db.updateTitle(existing, title)
            } else {
                val id = graph.db.insertTranscript(
                    Transcript(
                        0, System.currentTimeMillis(), Kind.LIVE, title, "floating mic", p.language,
                        graph.engine.loadedModel ?: "", duration, body, emptyList(), null, false
                    )
                )
                lastHistoryId = id
            }
            graph.jobs.notifyHistoryChanged()
        }
    }

    // ------------------------------------------------------------------ card, cancel button, pill

    private fun showCard(p: DictationProfile) {
        removeCard()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.parseColor("#F21C1C20"), 16f, Color.parseColor("#34343A"), 1f)
            setPadding(dp(14f), dp(10f), dp(14f), dp(8f))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val dot = label("●", 11f, Color.parseColor("#E0A030"))
        val status = label("", 12f, Color.parseColor("#B8B8C0"))
        status.setPadding(dp(5f), 0, dp(8f), 0)
        val detail = label(p.name + " · " + (if (p.polish) "Polish" else "Raw"), 12f, Color.parseColor("#8E8E96"))
        detail.setPadding(dp(8f), 0, 0, 0)
        val timer = label("0:00", 12f, Color.parseColor("#B8B8C0"))
        header.addView(dot)
        header.addView(status)
        header.addView(badgeView(p.badge))
        header.addView(detail, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(timer)
        container.addView(header)

        val text = label("", 17f, Color.WHITE).apply {
            minLines = 2
            maxLines = 6
            setPadding(0, dp(8f), 0, dp(6f))
        }
        container.addView(text)

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        val cancelLabel = label("Cancel", 14f, Color.parseColor("#B8B8C0")).apply {
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            setOnClickListener { cancel() }
        }
        val doneLabel = label("Done", 14f, Color.WHITE, true).apply {
            background = rounded(Color.parseColor("#1A73E8"), 18f)
            setPadding(dp(22f), dp(8f), dp(22f), dp(8f))
            setOnClickListener { finish() }
        }
        buttons.addView(cancelLabel)
        buttons.addView(doneLabel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(6f)
        })
        container.addView(buttons)

        val width = min(screenW() - dp(24f), dp(520f))
        val params = windowParams(width, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            y = statusBarHeight() + dp(8f)
        }
        if (addWindow(container, params)) {
            card = container
            cardDot = dot
            cardStatus = status
            cardTimer = timer
            cardText = text
        }
    }

    private fun setCard(status: String, dotColor: Int) {
        cardStatus?.text = status
        cardDot?.setTextColor(dotColor)
        cardDot?.alpha = 1f
        updateCardText()
    }

    private fun updateCardText() {
        val view = cardText ?: return
        val done = latestLines.joinToString(" ").trim()
        val maxChars = 260
        val shownDone = if (done.length > maxChars) "…" + done.takeLast(maxChars) else done
        val partial = partialText.trim()
        if (shownDone.isEmpty() && partial.isEmpty()) {
            view.text = if (state == State.RECORDING) "Listening…" else ""
            view.setTextColor(Color.parseColor("#7C7C84"))
            return
        }
        val builder = SpannableStringBuilder(shownDone)
        if (partial.isNotEmpty()) {
            if (builder.isNotEmpty()) {
                builder.append(' ')
            }
            val start = builder.length
            builder.append(partial)
            builder.setSpan(ForegroundColorSpan(Color.parseColor("#9A9AA2")), start, builder.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        view.setTextColor(Color.WHITE)
        view.text = builder
    }

    private fun removeCard() {
        removeWindow(card)
        card = null
        cardDot = null
        cardStatus = null
        cardTimer = null
        cardText = null
    }

    private fun showCancelButton() {
        removeCancelButton()
        val size = dp(40f)
        val button = FrameLayout(this).apply {
            background = rounded(Color.parseColor("#F01E1E22"), 20f, Color.parseColor("#4A4A52"), 1.5f)
            contentDescription = "Cancel dictation"
            setOnClickListener { cancel() }
        }
        button.addView(
            ImageView(this).apply { setImageResource(R.drawable.ic_close) },
            FrameLayout.LayoutParams(dp(18f), dp(18f), Gravity.CENTER)
        )
        val params = windowParams(size, size, Gravity.TOP or Gravity.START)
        if (addWindow(button, params)) {
            cancelButton = button
            cancelParams = params
            layoutAttached()
        }
    }

    private fun removeCancelButton() {
        removeWindow(cancelButton)
        cancelButton = null
        cancelParams = null
    }

    private fun showPill(message: String, actions: List<Triple<String, Int, () -> Unit>>, millis: Long = 4000) {
        removePill()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Color.parseColor("#F21C1C20"), 22f, Color.parseColor("#34343A"), 1f)
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
        }
        container.addView(label(message, 14f, Color.WHITE).apply { maxLines = 3 }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        for ((name, color, action) in actions) {
            container.addView(
                label(name, 14f, color, true).apply {
                    setPadding(dp(14f), dp(4f), 0, dp(4f))
                    setOnClickListener {
                        main.removeCallbacks(hidePill)
                        action()
                    }
                }
            )
        }
        val width = min(screenW() - dp(24f), dp(520f))
        val params = windowParams(width, WindowManager.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            y = statusBarHeight() + dp(8f)
        }
        if (addWindow(container, params)) {
            pill = container
            main.postDelayed(hidePill, millis)
        }
    }

    private fun removePill() {
        main.removeCallbacks(hidePill)
        removeWindow(pill)
        pill = null
    }

    companion object {
        const val ACTION_STOP = "com.whispercppdemo.STOP_OVERLAY"
        private const val CHANNEL_ID = "overlay"
        private const val NOTIFICATION_ID = 43
        private const val LONG_PRESS_MS = 380L
        private const val MAX_SESSION_MS = 5 * 60 * 1000L

        @Volatile var running = false
            private set

        fun hasOverlayPermission(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun hasMicPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        fun canRun(context: Context): Boolean = hasOverlayPermission(context) && hasMicPermission(context)

        /** Must be called while the app is visible (Android only lets a microphone service start from the foreground). */
        fun start(context: Context) {
            if (!canRun(context)) {
                return
            }
            try {
                context.startForegroundService(Intent(context, OverlayService::class.java))
            } catch (e: Exception) {
                // refused by the system; the user can toggle the switch again
            }
        }

        fun stop(context: Context) {
            context.appGraph.settings.overlayEnabled = false
            context.stopService(Intent(context, OverlayService::class.java))
        }
    }
}
