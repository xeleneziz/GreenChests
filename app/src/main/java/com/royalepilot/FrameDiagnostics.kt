package com.royalepilot
import android.graphics.Bitmap
import kotlin.math.max
object FrameDiagnostics {
 data class Result(val width:Int,val height:Int,val meanLuma:Int,val sampledPixels:Int)
 fun inspect(bitmap:Bitmap):Result {
  val sx=max(1,bitmap.width/64); val sy=max(1,bitmap.height/64)
  var total=0L; var count=0; var y=0
  while(y<bitmap.height){var x=0;while(x<bitmap.width){
   val p=bitmap.getPixel(x,y); val r=(p shr 16)and 255; val g=(p shr 8)and 255; val b=p and 255
   total+=(299L*r+587L*g+114L*b)/1000L;count++;x+=sx
  };y+=sy}
  return Result(bitmap.width,bitmap.height,if(count==0)0 else(total/count).toInt(),count)
 }
}
