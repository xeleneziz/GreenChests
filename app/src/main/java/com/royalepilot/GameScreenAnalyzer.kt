package com.royalepilot

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.sqrt

object GameScreenAnalyzer {
 data class RegionStats(val meanRed:Int,val meanGreen:Int,val meanBlue:Int,val brightness:Int,val purpleRatio:Float,val saturation:Int,val contrast:Int,val edgeRatio:Float,val samples:Int)
 data class Result(val width:Int,val height:Int,val arena:RegionStats,val bottomUi:RegionStats,val elixirBarCandidate:RegionStats,val cardSlotFeatures:List<RegionStats>,val elixirMeter:ElixirMeterAnalyzer.Result,val sampledPixels:Int,val layoutSupported:Boolean,val note:String)
 fun analyze(bitmap:Bitmap):Result {
  val arena=sample(bitmap,.06f,.12f,.94f,.78f)
  val bottom=sample(bitmap,.02f,.84f,.98f,.999f)
  val elixir=sample(bitmap,.20f,.955f,.98f,.995f)
  // Card positions are based on the published 368x652 Clash Royale HUD reference.
  val tallHud=bitmap.width.toFloat()/bitmap.height.toFloat() in 0.44f..0.46f
  val slots=(0 until 4).map { i ->
   val l=if(tallHud) 0.224f+i*0.190f else (87f+i*66f)/368f
   val r=if(tallHud) l+0.176f else (87f+i*66f+61f)/368f
   val top=if(tallHud) 0.864f else 546f/652f
   val bottom=if(tallHud) 0.965f else 622f/652f
   sample(bitmap,l,top,r,bottom)
  }
  val elixirMeter=ElixirMeterAnalyzer.analyze(bitmap)
  val supported=ScreenLayoutValidator.supportsCurrentCalibration(bitmap.width,bitmap.height)
  val note=if(supported) "Портретная раскладка подходит для предварительного анализа; координаты карт требуют проверки на устройстве" else "Формат экрана не соответствует портретной калибровке; игровые зоны ненадёжны"
  return Result(bitmap.width,bitmap.height,arena,bottom,elixir,slots,elixirMeter,arena.samples+bottom.samples+elixir.samples+slots.sumOf{it.samples},supported,note)
 }
 private fun sample(b:Bitmap,l:Float,t:Float,r:Float,bt:Float):RegionStats {
  val x0=(b.width*l).toInt().coerceIn(0,b.width-1); val y0=(b.height*t).toInt().coerceIn(0,b.height-1)
  val x1=(b.width*r).toInt().coerceIn(x0+1,b.width); val y1=(b.height*bt).toInt().coerceIn(y0+1,b.height)
  val sx=max(1,(x1-x0)/28); val sy=max(1,(y1-y0)/14)
  var rs=0L;var gs=0L;var bs=0L;var ls=0L;var l2=0.0;var sat=0L;var purple=0;var edges=0;var n=0
  var previous=IntArray(0);var y=y0
  while(y<y1) {
   val row=ArrayList<Int>();var x=x0
   while(x<x1) {
    val c=b.getPixel(x,y);val rr=(c shr 16)and 255;val g=(c shr 8)and 255;val bb=c and 255
    val hi=max(rr,max(g,bb));val lo=minOf(rr,g,bb);val lum=((299L*rr+587L*g+114L*bb)/1000L).toInt()
    rs+=rr;gs+=g;bs+=bb;ls+=lum;l2+=lum.toDouble()*lum; sat+=if(hi==0)0 else (hi-lo)*255/hi
    if(rr>75&&bb>90&&bb*10>g*13&&rr*10>g*12)purple++
    if(row.isNotEmpty()&&kotlin.math.abs(lum-row.last())>=28)edges++
    if(row.size<previous.size&&kotlin.math.abs(lum-previous[row.size])>=28)edges++
    row.add(lum);n++;x+=sx
   }
   previous=row.toIntArray();y+=sy
  }
  if(n==0)return RegionStats(0,0,0,0,0f,0,0,0f,0)
  val mean=ls.toDouble()/n;val variance=(l2/n-mean*mean).coerceAtLeast(0.0)
  return RegionStats((rs/n).toInt(),(gs/n).toInt(),(bs/n).toInt(),mean.toInt(),purple.toFloat()/n,(sat/n).toInt(),sqrt(variance).toInt(),edges.toFloat()/(n*2).coerceAtLeast(1),n)
 }
}
