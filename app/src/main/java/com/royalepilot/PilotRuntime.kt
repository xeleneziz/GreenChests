package com.royalepilot
import android.graphics.Bitmap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
object PilotRuntime{
 private val afkRequested=AtomicBoolean(false);private val frames=AtomicLong(0)
 @Volatile var captureReady=false;private set
 @Volatile var lastFrameResult:FrameDiagnostics.Result?=null;private set
 @Volatile var lastGameFeatures:GameScreenAnalyzer.Result?=null;private set
 fun setCaptureReady(ready:Boolean){captureReady=ready;if(!ready){stopAfk();lastFrameResult=null;lastGameFeatures=null}}
 fun startAfk():String{
  if(!captureReady)return "Сначала запусти захват экрана"
  if(GameAccessibilityService.current==null)return "Включи службу специальных возможностей Royale Pilot"
  afkRequested.set(false);return "Анализатор собирает признаки экрана. Автоигра пока отключена."
 }
 fun stopAfk(){afkRequested.set(false)}
 fun isAfkRequested()=afkRequested.get()
 fun onFrame(bitmap:Bitmap){
  lastFrameResult=FrameDiagnostics.inspect(bitmap);lastGameFeatures=GameScreenAnalyzer.analyze(bitmap)
  val count=frames.incrementAndGet()
  if(count%10L==0L){val f=lastGameFeatures;OverlayService.updateDiagnostic("Кадров: $count • ${f?.width}×${f?.height} • поле ярк. ${f?.arena?.brightness} • фиолет. зона ${(100*(f?.elixirBarCandidate?.purpleRatio?:0f)).toInt()}%")}
 }
}
