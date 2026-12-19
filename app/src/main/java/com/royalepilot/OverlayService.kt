package com.royalepilot

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class OverlayService : Service() {
    private var wm: WindowManager? = null
    private var floatingView: View? = null
    private var status: TextView? = null
    private var afkButton: Button? = null
    private var menu: ScrollView? = null
    private var afk = false

    override fun onCreate() {
        super.onCreate()
        current = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (floatingView != null) return START_STICKY
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val container = FrameLayout(this)
        val bubble = ImageView(this).apply {
            setImageDrawable(packageManager.getApplicationIcon(packageName))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(Color.WHITE)
                setStroke(dp(2), Color.rgb(45, 115, 210))
            }
            elevation = dp(8).toFloat()
            contentDescription = "Открыть или закрыть меню Royale Pilot"
        }
        val bubbleParams = FrameLayout.LayoutParams(dp(64), dp(64), Gravity.TOP or Gravity.START)
        container.addView(bubble, bubbleParams)

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
            setBackgroundColor(Color.argb(247, 20, 28, 42))
            visibility = View.GONE
            elevation = dp(7).toFloat()
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "ROYALE PILOT"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(dp(4), dp(5), dp(4), dp(5))
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(header)

        status = TextView(this).apply {
            text = "Ожидание захвата экрана"
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(dp(4), dp(3), dp(4), dp(7))
        }
        panel.addView(status)

        panel.addView(makeButton("НАСТРОЙКИ УПРАВЛЕНИЯ") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        })

        afkButton = makeButton("АФК: ВЫКЛ") {
            if (afk) {
                stopAfk("АФК выключен")
            } else {
                val result = PilotRuntime.startAfk()
                status?.text = result
                afk = PilotRuntime.isAfkRequested()
                updateAfkButton()
            }
        }
        panel.addView(afkButton)

        val panelScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(panel)
        }
        val panelParams = FrameLayout.LayoutParams(dp(280), -2, Gravity.TOP or Gravity.START).apply {
            leftMargin = dp(72)
            topMargin = 0
        }
        container.addView(panelScroll, panelParams)

        bubble.setOnClickListener {
            panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        val type = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            dp(64), dp(64), type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(120)
        }

        bubble.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f
            private var dragged = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        touchX = e.rawX
                        touchY = e.rawY
                        dragged = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (e.rawX - touchX).toInt()
                        val dy = (e.rawY - touchY).toInt()
                        if (kotlin.math.abs(dx) > dp(5) || kotlin.math.abs(dy) > dp(5)) dragged = true
                        params.x = (startX + dx).coerceIn(0, resources.displayMetrics.widthPixels - dp(64))
                        params.y = (startY + dy).coerceIn(0, resources.displayMetrics.heightPixels - dp(64))
                        try { wm?.updateViewLayout(container, params) } catch (_: Exception) {}
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!dragged) bubble.performClick()
                        return true
                    }
                }
                return true
            }
        })

        wm?.addView(container, params)
        floatingView = container
        return START_STICKY
    }

    private fun makeButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 12f
            minHeight = (38 * resources.displayMetrics.density).toInt()
            setOnClickListener { action() }
        }

    private fun updateAfkButton() {
        afkButton?.text = if (afk) "АФК: ВКЛ" else "АФК: ВЫКЛ"
    }

    private fun stopAfk(message: String) {
        afk = false
        PilotRuntime.stopAfk()
        updateAfkButton()
        status?.text = message
    }

    override fun onDestroy() {
        stopAfk("Плавающее окно закрыто")
        floatingView?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        floatingView = null
        if (current === this) current = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        @Volatile private var current: OverlayService? = null
        fun updateDiagnostic(message: String) {
            current?.status?.post { current?.status?.text = message }
        }
    }
}
