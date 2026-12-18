package com.royalepilot
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
class MainActivity:Activity(){
 private lateinit var status:TextView;private val captureRequest=501
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
  val layout=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(32,48,32,32)}
  status=TextView(this).apply{text="Royale Pilot 0.6\n\nДиагностика захвата экрана. Автоматическая игра ещё разрабатывается.";textSize=18f}
  layout.addView(status)
  layout.addView(Button(this).apply{text="1. Разрешить захват экрана";setOnClickListener{val m=getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager;startActivityForResult(m.createScreenCaptureIntent(),captureRequest)}})
  layout.addView(Button(this).apply{text="Остановить захват экрана";setOnClickListener{stopService(Intent(this@MainActivity,ScreenCaptureService::class.java));PilotRuntime.setCaptureReady(false);status.text="Захват экрана остановлен."}})
  layout.addView(Button(this).apply{text="2. Разрешить плавающее окно";setOnClickListener{if(!Settings.canDrawOverlays(this@MainActivity))startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))else status.text="Разрешение уже выдано."}})
  layout.addView(Button(this).apply{text="3. Открыть настройки управления";setOnClickListener{startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}})
  layout.addView(Button(this).apply{text="4. Показать плавающее окно";setOnClickListener{if(Settings.canDrawOverlays(this@MainActivity)){startService(Intent(this@MainActivity,OverlayService::class.java));status.text="Плавающая панель запущена."}else status.text="Сначала разреши плавающее окно."}})
  setContentView(layout)
 }
 @Deprecated("Activity result API kept simple for compatibility")
 override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){super.onActivityResult(requestCode,resultCode,data)
  if(requestCode==captureRequest&&resultCode==RESULT_OK&&data!=null){val service=Intent(this,ScreenCaptureService::class.java).apply{putExtra("resultCode",resultCode);putExtra("projectionData",data)};startForegroundService(service);status.text="Захват запущен. Анализ игровых объектов не подключён."}
 }
}
