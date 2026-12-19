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
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class OverlayService : Service() {
    private var wm: WindowManager? = null
    private var floatingView: LinearLayout? = null
    private var status: TextView? = null
    private var afkButton: Button? = null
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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 8, 12, 10)
            setBackgroundColor(Color.argb(246, 20, 28, 42))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "ROYALE PILOT"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(4, 8, 4, 8)
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val close = Button(this).apply {
            text = "✕"
            textSize = 14f
            setPadding(0, 0, 0, 0)
            minWidth = 42
            setOnClickListener { stopSelf() }
        }
        header.addView(close, LinearLayout.LayoutParams(42, 42))
        root.addView(header)

        status = TextView(this).apply {
            text = "Ожидание захвата экрана"
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(4, 4, 4, 10)
        }
        root.addView(status)

        root.addView(makeButton("НАСТРОЙКИ УПРАВЛЕНИЯ") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        })

        afkButton = makeButton("АФК") {
            if (!afk) {
                val result = PilotRuntime.startAfk()
                status?.text = result
                afk = PilotRuntime.isAfkRequested()
                afkButton?.text = if (afk) "ОСТАНОВИТЬ АФК" else "АФК"
            } else {
                stopAfk("АФК остановлен")
            }
        }
        root.addView(afkButton)

        root.addView(makeButton("ЭКСТРЕННЫЙ СТОП") {
            stopAfk("Экстренная остановка")
        })
        root.addView(makeButton("ЗАКРЫТЬ ОКНО") { stopSelf() })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }
        val type = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.78f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 12
            y = 110
        }

        header.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        touchX = e.rawX
                        touchY = e.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = startX - (e.rawX - touchX).toInt()
                        params.y = startY + (e.rawY - touchY).toInt()
                        try { wm?.updateViewLayout(scroll, params) } catch (_: Exception) {}
                        return true
                    }
                    MotionEvent.ACTION_UP -> return true
                }
                return false
            }
        })

        wm?.addView(scroll, params)
        floatingView = scroll
        return START_STICKY
    }

    private fun makeButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 12f
            setOnClickListener { action() }
        }

    private fun stopAfk(message: String) {
        afk = false
        PilotRuntime.stopAfk()
        afkButton?.text = "АФК"
        status?.text = message
    }

    override fun onDestroy() {
        stopAfk("Плавающее меню закрыто")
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
