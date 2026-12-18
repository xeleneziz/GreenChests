package com.royalepilot
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
class OverlayService:Service(){
 private var wm:WindowManager?=null;private var panel:LinearLayout?=null;private var status:TextView?=null;private var afkButton:Button?=null;private var afk=false
 override fun onCreate(){super.onCreate();current=this}
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
  if(panel!=null)return START_STICKY
  wm=getSystemService(WINDOW_SERVICE) as WindowManager
  panel=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(14,10,14,10);setBackgroundColor(Color.argb(235,25,30,40))}
  status=TextView(this).apply{text="Royale Pilot 0.6 • ожидание";setTextColor(Color.WHITE);textSize=12f};panel!!.addView(status)
  afkButton=Button(this).apply{text="АФК";setOnClickListener{if(!afk){val result=PilotRuntime.startAfk();status?.text=result;afk=PilotRuntime.isAfkRequested();text=if(afk)"ОСТАНОВИТЬ" else "АФК"}else stopAfk("АФК остановлен")}}
  panel!!.addView(afkButton);panel!!.addView(Button(this).apply{text="СТОП";setOnClickListener{stopAfk("Экстренная остановка")}})
  val type=if(Build.VERSION.SDK_INT>=26)WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
  val p=WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,type,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.END;x=12;y=180}
  panel!!.setOnTouchListener(object:android.view.View.OnTouchListener{
   private var sx=0;private var sy=0;private var dx=0f;private var dy=0f
   override fun onTouch(v:android.view.View,e:MotionEvent):Boolean{when(e.action){
    MotionEvent.ACTION_DOWN->{sx=p.x;sy=p.y;dx=e.rawX;dy=e.rawY;return false}
    MotionEvent.ACTION_MOVE->{p.x=sx-(e.rawX-dx).toInt();p.y=sy+(e.rawY-dy).toInt();wm?.updateViewLayout(panel,p);return true}
   };return false}
  })
  wm?.addView(panel,p);return START_STICKY
 }
 private fun stopAfk(message:String){afk=false;PilotRuntime.stopAfk();afkButton?.text="АФК";status?.text=message}
 override fun onDestroy(){stopAfk("Панель закрыта");panel?.let{wm?.removeView(it)};panel=null;if(current===this)current=null;super.onDestroy()}
 override fun onBind(intent:Intent?):IBinder?=null
 companion object{@Volatile private var current:OverlayService?=null;fun updateDiagnostic(message:String){current?.status?.post{current?.status?.text=message}}}
}
