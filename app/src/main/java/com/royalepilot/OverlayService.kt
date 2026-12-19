package com.royalepilot

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class OverlayService : Service() {
    private var wm: WindowManager? = null
    private var panel: LinearLayout? = null
    private var status: TextView? = null
    private var afkButton: Button? = null
    private var afk = false

    override fun onCreate() {
        super.onCreate()
        current = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (panel != null) return START_STICKY

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 10, 14, 10)
            setBackgroundColor(Color.argb(240, 25, 30, 40))
        }

        status = TextView(this).apply {
            text = "Royale Pilot • ожидание"
            setTextColor(Color.WHITE)
            textSize = 12f
            setPadding(4, 4, 4, 8)
        }
        content.addView(status)

        content.addView(makeButton("ЗАПУСТИТЬ ЗАХВАТ ЭКРАНА") {
            val i = Intent(this, MainActivity::class.java).apply {
                action = MainActivity.ACTION_CAPTURE
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(i)
        })

        content.addView(makeButton("ОСТАНОВИТЬ ЗАХВАТ ЭКРАНА") {
            stopService(Intent(this, ScreenCaptureService::class.java))
            PilotRuntime.setCaptureReady(false)
            status?.text = "Захват экрана остановлен"
        })

        content.addView(makeButton("НАСТРОЙКИ УПРАВЛЕНИЯ") {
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
        content.addView(afkButton)

        content.addView(makeButton("ЭКСТРЕННЫЙ СТОП") {
            stopAfk("Экстренная остановка")
        })

        content.addView(makeButton("СКРЫТЬ ПЛАВАЮЩЕЕ МЕНЮ") {
            stopSelf()
        })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }

        val type = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 12
            y = 120
            width = (resources.displayMetrics.widthPixels * 0.78f).toInt()
            height = (resources.displayMetrics.heightPixels * 0.72f).toInt()
        }

        scroll.setOnTouchListener(object : android.view.View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f
            override fun onTouch(v: android.view.View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        touchX = e.rawX
                        touchY = e.rawY
                        return false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = startX - (e.rawX - touchX).toInt()
                        params.y = startY + (e.rawY - touchY).toInt()
                        wm?.updateViewLayout(scroll, params)
                        return true
                    }
                }
                return false
            }
        })

        wm?.addView(scroll, params)
        panel = content
        floatingView = scroll
        return START_STICKY
    }

    private var floatingView: ScrollView? = null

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
        floatingView?.let { wm?.removeView(it) }
        floatingView = null
        panel = null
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
