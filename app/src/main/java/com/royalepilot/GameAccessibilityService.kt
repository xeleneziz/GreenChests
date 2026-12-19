package com.royalepilot
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
class GameAccessibilityService:AccessibilityService(){
 override fun onServiceConnected(){super.onServiceConnected();current=this;OverlayService.updateDiagnostic("Управление Android подключено")}
 override fun onAccessibilityEvent(event:AccessibilityEvent?){}
 override fun onInterrupt(){PilotRuntime.stopAfk()}
 override fun onDestroy(){if(current===this)current=null;PilotRuntime.stopAfk();super.onDestroy()}
 fun tapNormalized(x:Float,y:Float,screenWidth:Int,screenHeight:Int,durationMs:Long=80L):Boolean{\n  if(screenWidth<=0||screenHeight<=0||x !in 0f..1f||y !in 0f..1f)return false\n  return tapScreen(x*(screenWidth-1),y*(screenHeight-1),durationMs)\n }\n fun tapScreen(x:Float,y:Float,durationMs:Long=80L):Boolean{
  if(!x.isFinite()||!y.isFinite()||x<0f||y<0f||durationMs !in 1L..1000L)return false
  val path=Path().apply{moveTo(x,y)}
  val gesture=GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path,0,durationMs)).build()
  return dispatchGesture(gesture,null,null)
 }
 companion object{@Volatile var current:GameAccessibilityService?=null;private set}
}
