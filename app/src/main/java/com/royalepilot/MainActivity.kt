package com.royalepilot

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private val captureRequest = 501
    private var waitingForOverlayPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 28, 24, 28)
            setBackgroundColor(0xFF101827.toInt())
        }

        val logo = ImageView(this).apply {
            val bytes = Base64.decode(LOGO_BASE64, Base64.DEFAULT)
            setImageBitmap(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            maxHeight = (resources.displayMetrics.heightPixels * 0.30f).toInt()
        }
        root.addView(logo, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        root.addView(TextView(this).apply {
            text = "ROYALE PILOT"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 20, 0, 8)
        })
        root.addView(TextView(this).apply {
            text = "Экран будет захвачен автоматически при запуске."
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(0xFFCBD5E1.toInt())
            setPadding(8, 0, 8, 24)
        })

        root.addView(Button(this).apply {
            text = "ЗАПУСТИТЬ ROYALE PILOT"
            textSize = 16f
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    waitingForOverlayPermission = true
                    startActivity(Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    ))
                } else {
                    requestScreenCapture()
                }
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        root.addView(Button(this).apply {
            text = "ВЫКЛЮЧИТЬ ПЛАВАЮЩЕЕ ОКНО"
            textSize = 14f
            setOnClickListener {
                stopService(Intent(this@MainActivity, OverlayService::class.java))
                stopService(Intent(this@MainActivity, ScreenCaptureService::class.java))
                OverlayService.updateDiagnostic("Плавающее окно и захват экрана выключены")
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = (12 * resources.displayMetrics.density).toInt()
        })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (waitingForOverlayPermission && Settings.canDrawOverlays(this)) {
            waitingForOverlayPermission = false
            requestScreenCapture()
        }
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), captureRequest)
    }

    @Deprecated("Activity result API kept simple for compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != captureRequest) return

        if (resultCode != RESULT_OK || data == null) {
            OverlayService.updateDiagnostic("Захват не разрешён. Плавающее окно не запускалось.")
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(Intent(this, OverlayService::class.java))
        } else {
            startService(Intent(this, OverlayService::class.java))
        }
        val service = Intent(this, ScreenCaptureService::class.java).apply {
            putExtra("resultCode", resultCode)
            putExtra("projectionData", data)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(service)
        } else {
            startService(service)
        }
        OverlayService.updateDiagnostic("Захват экрана запускается…")
        finish()
    }

    companion object {
        const val ACTION_CAPTURE = "com.royalepilot.ACTION_CAPTURE"
        private const val LOGO_BASE64 = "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"
    }
}
