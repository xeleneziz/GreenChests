package com.royalepilot
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
class ScreenCaptureService:Service(){
 @Volatile private var projection:MediaProjection?=null;private var reader:ImageReader?=null;private var display:android.hardware.display.VirtualDisplay?=null
 private var worker:HandlerThread?=null;private var handler:Handler?=null;private var modelLoader:HandlerThread?=null;private val processing=AtomicBoolean(false);private val stopping=AtomicBoolean(false);private val frameGate=CaptureFrameGate(125L);private val lastFrameAt=AtomicLong(0L);private val captureStartedAt=AtomicLong(0L);private val watchdog=object:Runnable{override fun run(){if(stopping.get()||projection==null)return;val now=SystemClock.elapsedRealtime();val last=lastFrameAt.get();val noInitialFrame=last==0L&&captureStartedAt.get()>0L&&now-captureStartedAt.get()>20000L;val stalled=last>0L&&now-last>8000L;if(noInitialFrame||stalled){stopCapture();OverlayService.updateDiagnostic("Поток кадров не поступает • запусти захват экрана заново");return};handler?.postDelayed(this,3000L)}}
 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
  if(intent?.action==ACTION_STOP){stopCapture();return START_NOT_STICKY};if(projection!=null)return START_STICKY
  createChannel();startForeground(10,notification())
  val code=intent?.getIntExtra("resultCode",0)?:0
  val data=if(Build.VERSION.SDK_INT>=33)intent?.getParcelableExtra("projectionData",Intent::class.java) else @Suppress("DEPRECATION")(intent?.getParcelableExtra("projectionData") as? Intent)
  if(data==null||code==0){stopCapture();OverlayService.updateDiagnostic("Нет разрешения на захват экрана • запусти его и подтверди системный запрос Android");return START_NOT_STICKY}
  try{
   val manager=getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager;val activeProjection=manager.getMediaProjection(code,data)?:throw IllegalStateException("MediaProjection was not created");projection=activeProjection;PilotRuntime.setCaptureReady(true)
   worker=HandlerThread("RoyaleFrameWorker").also{it.start()};handler=Handler(worker!!.looper);captureStartedAt.set(SystemClock.elapsedRealtime());lastFrameAt.set(0L)
   // Keep model loading off both the main thread and the frame-processing queue.
   modelLoader=HandlerThread("RoyaleModelLoader").also{it.start()}
   Handler(modelLoader!!.looper).post { if(projection!=null) PilotRuntime.initializeCardRecognition(applicationContext) }
   val metrics=DisplayMetrics();@Suppress("DEPRECATION")(getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
   val w=metrics.widthPixels;val h=metrics.heightPixels;reader=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,2)
   projection?.registerCallback(object:MediaProjection.Callback(){override fun onStop(){stopCapture()}},handler)
   reader?.setOnImageAvailableListener({source->val image=source.acquireLatestImage()?:return@setOnImageAvailableListener;try{processFrame(image)}finally{image.close()}},handler)
   display=projection?.createVirtualDisplay("RoyalePilotCapture",w,h,metrics.densityDpi,android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader?.surface,null,handler)
    if(display==null)throw IllegalStateException("VirtualDisplay was not created")
    handler?.postDelayed(watchdog,3000L)
  }catch(error:Exception){stopCapture();OverlayService.updateDiagnostic("Не удалось запустить захват экрана • "+error.javaClass.simpleName)}
  return START_NOT_STICKY
 }
 private fun processFrame(image:Image){
  lastFrameAt.set(SystemClock.elapsedRealtime())
  if(!frameGate.shouldProcess(SystemClock.elapsedRealtime()))return
  if(!processing.compareAndSet(false,true))return
  var padded:Bitmap?=null
  var frame:Bitmap?=null
  try{
   if(image.planes.isEmpty())throw IllegalStateException("Нет плоскости изображения")
   val plane=image.planes[0]
   val buffer=plane.buffer
   val ps=plane.pixelStride
   if(ps<=0||image.width<=0||image.height<=0)throw IllegalStateException("Некорректный размер кадра")
   val padding=image.planes[0].rowStride-ps*image.width
   if(padding<0)throw IllegalStateException("Некорректная длина строки кадра")
   val paddedBitmap=Bitmap.createBitmap(image.width+padding/ps,image.height,Bitmap.Config.ARGB_8888)
   padded=paddedBitmap
   paddedBitmap.copyPixelsFromBuffer(buffer)
   val frameBitmap=Bitmap.createBitmap(paddedBitmap,0,0,image.width,image.height)
   frame=frameBitmap
   paddedBitmap.recycle()
   padded=null
   PilotRuntime.onFrame(frameBitmap)
   frameBitmap.recycle()
   frame=null
  }catch(error:Exception){
   OverlayService.updateDiagnostic("Ошибка обработки кадра • "+error.javaClass.simpleName+" • повторная попытка")
  }finally{
   try{frame?.recycle()}catch(_:Exception){}
   try{padded?.recycle()}catch(_:Exception){}
   processing.set(false)
  }
 }
 private fun release(stopProjection:Boolean){handler?.removeCallbacks(watchdog);lastFrameAt.set(0L);captureStartedAt.set(0L);frameGate.reset();display?.release();display=null;reader?.setOnImageAvailableListener(null,null);reader?.close();reader=null;if(stopProjection)projection?.stop();projection=null;worker?.quitSafely();worker=null;handler=null;modelLoader?.quitSafely();modelLoader=null}
 private fun stopCapture(){if(!stopping.compareAndSet(false,true))return;PilotRuntime.setCaptureReady(false);release(true);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
 override fun onDestroy(){if(!stopping.get())stopCapture();super.onDestroy()}
 override fun onBind(intent:Intent?):IBinder?=null
 companion object{const val ACTION_STOP="com.royalepilot.action.STOP_CAPTURE"}
 private fun createChannel(){if(Build.VERSION.SDK_INT>=26){val c=NotificationChannel("capture","Royale Pilot",NotificationManager.IMPORTANCE_LOW);getSystemService(NotificationManager::class.java).createNotificationChannel(c)}}
 private fun notification():Notification=if(Build.VERSION.SDK_INT>=26)Notification.Builder(this,"capture").setContentTitle("Royale Pilot").setContentText("Захват игрового экрана активен").setSmallIcon(android.R.drawable.ic_media_play).build() else @Suppress("DEPRECATION")(Notification.Builder(this).setContentTitle("Royale Pilot").setContentText("Захват экрана активен").setSmallIcon(android.R.drawable.ic_media_play).build())
}
