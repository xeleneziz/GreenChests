package com.royalepilot
import android.graphics.Bitmap
import kotlin.math.max
object GameScreenAnalyzer{
 data class RegionStats(val meanRed:Int,val meanGreen:Int,val meanBlue:Int,val brightness:Int,val purpleRatio:Float,val samples:Int)
 data class Result(val width:Int,val height:Int,val arena:RegionStats,val bottomUi:RegionStats,val elixirBarCandidate:RegionStats,val cardSlotFeatures:List<RegionStats>,val sampledPixels:Int,val note:String)
 fun analyze(bitmap:Bitmap):Result{
  val arena=sample(bitmap,.08f,.10f,.92f,.72f);val bottom=sample(bitmap,.05f,.72f,.95f,.99f)
  val elixir=sample(bitmap,.28f,.78f,.72f,.91f)
  val slots=(0 until 4).map{i->val l=.08f+i*.215f;sample(bitmap,l,.82f,l+.19f,.985f)}
  return Result(bitmap.width,bitmap.height,arena,bottom,elixir,slots,arena.samples+bottom.samples+elixir.samples+slots.sumOf{it.samples},"Цветовые признаки; распознавание объектов ещё не выполняется")
 }
 private fun sample(b:Bitmap,l:Float,t:Float,r:Float,bt:Float):RegionStats{
  val x0=(b.width*l).toInt().coerceIn(0,b.width-1);val y0=(b.height*t).toInt().coerceIn(0,b.height-1)
  val x1=(b.width*r).toInt().coerceIn(x0+1,b.width);val y1=(b.height*bt).toInt().coerceIn(y0+1,b.height)
  val sx=max(1,(x1-x0)/24);val sy=max(1,(y1-y0)/12)
  var rs=0L;var gs=0L;var bs=0L;var ls=0L;var purple=0;var n=0;var y=y0
  while(y<y1){var x=x0;while(x<x1){
   val c=b.getPixel(x,y);val rr=(c shr 16)and 255;val g=(c shr 8)and 255;val bb=c and 255
   rs+=rr;gs+=g;bs+=bb;ls+=(299L*rr+587L*g+114L*bb)/1000L
   if(rr>75&&bb>90&&bb*10>g*13&&rr*10>g*12)purple++
   n++;x+=sx
  };y+=sy}
  if(n==0)return RegionStats(0,0,0,0,0f,0)
  return RegionStats((rs/n).toInt(),(gs/n).toInt(),(bs/n).toInt(),(ls/n).toInt(),purple.toFloat()/n,n)
 }
}
