package com.tataassistant.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tataassistant.app.campaign.Spot
import kotlin.math.abs

internal class RewardTrack(private val context:Context) {
    private fun template(name:String)=context.assets.open("push-controls/track-$name.png").use { BitmapFactory.decodeStream(it) }
    private val close=template("close")
    private val unlock=template("unlock")
    private fun similar(frame:Bitmap,t:Bitmap,left:Int,top:Int,step:Int):Boolean {
        var diff=0
        var n=0
        for(y in 0 until t.height step step) for(x in 0 until t.width step step){
            val a=t.getPixel(x,y); val b=frame.getPixel(left+x,top+y)
            for(s in 0..16 step 8){diff+=abs((a shr s and 255)-(b shr s and 255));n++}
        }
        return diff<n*24
    }
    fun action(frame:Bitmap):Pair<String,Spot>? {
        if(!(-3..3).any { dy -> (-3..3).any { dx -> similar(frame,close,274+dx,1215+dy,4) } })return null
        // The reward ladder has a fixed vertical progress rail next to the two card columns.
        val railRows=(90..1160 step 25).count { y ->
            val rail=frame.getPixel(56,y)
            val outline=frame.getPixel(36,y)
            val r=rail shr 16 and 255; val g=rail shr 8 and 255
            (outline shr 16 and 255)<55 && (r>135 && g>75 || r<95 && g<95)
        }
        if(railRows<27)return null
        for(cx in listOf(453,220))for(top in 70..1140 step 3){
            for(dx in -3..3 step 3)if(similar(frame,unlock,cx-48+dx,top,6))
                return "解锁奖励" to Spot(cx+dx,top+22)
        }
        return "关闭奖励进度页" to Spot(296,1240)
    }
    fun release(){close.recycle();unlock.recycle()}
}
