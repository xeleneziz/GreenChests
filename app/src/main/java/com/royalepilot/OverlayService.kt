package com.royalepilot

import android.app.Service
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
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
    private var menu: ScrollView? = null
    private var status: TextView? = null
    private var afkButton: Button? = null
    private var afk = false

    override fun onCreate() {
        super.onCreate()
        current = this
        createOverlayNotificationChannel()
        startForeground(11, buildOverlayNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (floatingView != null) return START_STICKY
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                   else WindowManager.LayoutParams.TYPE_PHONE

        val bubble = ImageView(this).apply {
            setImageDrawable(packageManager.getApplicationIcon(packageName))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(5), dp(5), dp(5), dp(5))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
                setStroke(dp(2), Color.rgb(205, 48, 48))
            }
            elevation = dp(8).toFloat()
            contentDescription = "Открыть или закрыть меню Royale Pilot"
        }
        val container = FrameLayout(this).apply {
            addView(bubble, FrameLayout.LayoutParams(dp(64), dp(64)))
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
            setBackgroundColor(Color.argb(247, 20, 28, 42))
        }
        panel.addView(TextView(this).apply {
            text = "ROYALE PILOT"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(dp(4), dp(5), dp(4), dp(5))
        })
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
                status?.text = PilotRuntime.startAfk()
                afk = PilotRuntime.isAfkRequested()
                updateAfkButton()
            }
        }
        panel.addView(afkButton)
        panel.addView(makeButton("ЗАКРЫТЬ МЕНЮ") { toggleMenu() })
        menu = ScrollView(this).apply {
            isFillViewport = true
            addView(panel)
        }

        val bubbleParams = WindowManager.LayoutParams(
            dp(64), dp(64), type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(120)
        }
        try {
            wm?.addView(container, bubbleParams)
            floatingView = container
        } catch (e: Exception) {
            OverlayService.updateDiagnostic("Не удалось показать плавающий значок: проверь разрешение поверх других окон")
            stopSelf()
            return START_NOT_STICKY
        }

        bubble.setOnClickListener { toggleMenu() }
        bubble.setOnTouchListener(object : View.OnTouchListener {
            private var sx = 0
            private var sy = 0
            private var tx = 0f
            private var ty = 0f
            private var dragged = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        sx = bubbleParams.x; sy = bubbleParams.y
                        tx = e.rawX; ty = e.rawY; dragged = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (e.rawX - tx).toInt()
                        val dy = (e.rawY - ty).toInt()
                        if (kotlin.math.abs(dx) > dp(5) || kotlin.math.abs(dy) > dp(5)) dragged = true
                        bubbleParams.x = (sx + dx).coerceIn(0, resources.displayMetrics.widthPixels - dp(64))
                        bubbleParams.y = (sy + dy).coerceIn(0, resources.displayMetrics.heightPixels - dp(64))
                        try { wm?.updateViewLayout(container, bubbleParams) } catch (_: Exception) {}
                        try {
                            menu?.takeIf { it.isAttachedToWindow }?.let {
                                val mp = it.layoutParams as WindowManager.LayoutParams
                                val gap = dp(8)
                                val rightX = bubbleParams.x + dp(72)
                                mp.x = if (rightX + mp.width <= resources.displayMetrics.widthPixels - gap) {
                                    rightX
                                } else {
                                    (bubbleParams.x - mp.width - gap).coerceAtLeast(gap)
                                }
                                mp.y = bubbleParams.y.coerceIn(
                                    gap,
                                    (resources.displayMetrics.heightPixels - mp.height - gap).coerceAtLeast(gap)
                                )
                                wm?.updateViewLayout(it, mp)
                            }
                        } catch (_: Exception) {}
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
        return START_STICKY
    }


    private fun createOverlayNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                OVERLAY_CHANNEL_ID,
                "Плавающее окно Royale Pilot",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Показывает, что плавающее управление Royale Pilot работает"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildOverlayNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, OVERLAY_CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Royale Pilot активен")
            .setContentText("Плавающее окно работает • выключить можно в приложении")
            .setOngoing(true)
            .build()
    }

    private fun toggleMenu() {
        val m = menu ?: return
        val manager = wm ?: return
        if (m.isAttachedToWindow) {
            try { manager.removeView(m) } catch (_: Exception) {}
            return
        }
        val density = resources.displayMetrics.density
        val bp = floatingView?.layoutParams as? WindowManager.LayoutParams
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                   else WindowManager.LayoutParams.TYPE_PHONE
        val menuWidth = (280 * density).toInt()
        val menuHeight = (resources.displayMetrics.heightPixels * 0.58f).toInt()
            .coerceAtLeast((220 * density).toInt())
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        val bubbleX = bp?.x ?: (12 * density).toInt()
        val bubbleY = bp?.y ?: (120 * density).toInt()
        val rightX = bubbleX + (72 * density).toInt()
        val menuX = if (rightX + menuWidth <= screenWidth - (8 * density).toInt()) rightX
                    else (bubbleX - menuWidth - (8 * density).toInt()).coerceAtLeast((8 * density).toInt())
        val menuY = bubbleY.coerceIn((8 * density).toInt(), (screenHeight - menuHeight - (8 * density).toInt()).coerceAtLeast((8 * density).toInt()))
        val mp = WindowManager.LayoutParams(
            menuWidth, menuHeight, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = menuX
            y = menuY
        }
        try {
            manager.addView(m, mp)
        } catch (_: Exception) {
            status?.text = "Не удалось открыть меню. Закрой другие окна и нажми на значок ещё раз."
        }
    }

    private fun makeButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 12f
            minHeight = (38 * resources.displayMetrics.density).toInt()
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(Color.rgb(175, 35, 42))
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
        menu?.let { try { if (it.isAttachedToWindow) wm?.removeView(it) } catch (_: Exception) {} }
        menu = null
        floatingView?.let { try { wm?.removeView(it) } catch (_: Exception) {} }
        floatingView = null
        if (current === this) current = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val OVERLAY_CHANNEL_ID = "royale_pilot_overlay"
        @Volatile private var current: OverlayService? = null
        fun updateDiagnostic(message: String) {
            current?.status?.post { current?.status?.text = message }
        }
    }
}
