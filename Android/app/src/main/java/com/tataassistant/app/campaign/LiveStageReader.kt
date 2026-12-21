package com.tataassistant.app.campaign

import android.content.Context
import android.graphics.Bitmap
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

internal class LiveStageReader(context:Context) {
    private val digits=JSONObject(context.assets.open("live-stage-digits.json").bufferedReader().use { it.readText() })
    fun read(frame:Bitmap):Pair<Int,Int>? {
        if(abs(frame.width.toDouble()/frame.height-592.0/1280)>.025)return null
        val b=Bitmap.createScaledBitmap(frame,592,1280,true)
        try {
            fun channel(p:Int,s:Int)=p ushr s and 255
            fun button(x0:Int,green:Boolean):Boolean {
                var hits=0
                for(y in 1190..1240 step 5)for(x in x0 until x0+210 step 5){
                    val p=b.getPixel(x,y);val r=channel(p,16);val g=channel(p,8);val blue=channel(p,0)
                    if(if(green) g>155 && r<190 && blue<110 else r>185 && g>120 && blue<120) hits++
                }
                return hits>225
            }
            if(!button(105,true)||!button(355,false))return null
            return readStageGlyphs(b)
        } finally { if(b!==frame)b.recycle() }
    }

    internal fun readStageGlyphs(b: Bitmap): Pair<Int, Int>? {
        readDigits(b, 150)?.let { return it }
        // Full-resolution device frames can shift the antialiased edges of the white digits.
        val alternatives = listOf(110, 120, 130, 140, 160, 170, 180, 190).mapNotNull { readDigits(b, it) }
        return alternatives.firstOrNull()?.takeIf { alternatives.size >= 2 && alternatives.all { result -> result == it } }
    }

    // Resample only the title strip from the original screenshot.
    internal fun retryHeader(raw:Bitmap):Pair<Int,Int>? {
        val strip=Bitmap.createBitmap(93,24,Bitmap.Config.ARGB_8888)
        try {
            val canvas=android.graphics.Canvas(strip)
            val paint=android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
            val votes=mutableListOf<Pair<Int,Int>>()
            for(dx in listOf(-.35f,.35f)) for(dy in listOf(-.35f,.35f)) {
                val rect=android.graphics.RectF(-207f+dx,-77f+dy,385f+dx,1203f+dy)
                canvas.drawBitmap(raw,null,rect,paint)
                val reads=listOf(130,150,170,190).mapNotNull { readDigits(strip,it,207,77) }
                if(reads.distinct().size>1)return null
                if(reads.size>=2) votes.add(reads.first())
            }
            return votes.distinct().singleOrNull()?.takeIf { votes.size>=2 }
        } finally { strip.recycle() }
    }

    private fun readDigits(b: Bitmap, threshold: Int, ox:Int=0, oy:Int=0): Pair<Int, Int>? {
        fun channel(pixel: Int, shift: Int) = pixel ushr shift and 255
        val cols=(207..299).map { x->(77..100).filter { y->
            val p=b.getPixel(x-ox,y-oy);minOf(channel(p,16),channel(p,8),channel(p,0))>threshold
        } }
        return decodeStageColumns(cols) { bits ->
            digits.keys().asSequence().map { key->val a=digits.getJSONArray(key)
                val err=(0 until a.length()).minOf { n->val ref=a.getString(n);bits.indices.count { bits[it]!=ref[it] } }
                key.toInt() to err
            }.sortedBy { it.second }.toList()
        }
    }
}

internal fun decodeStageColumns(cols:List<List<Int>>, rank:(String)->List<Pair<Int,Int>>):Pair<Int,Int>? {
        val runs=mutableListOf<IntRange>()
        for(i in cols.indices)if(cols[i].isNotEmpty()){
            if(runs.isNotEmpty() && runs.last().last==i-1)runs[runs.lastIndex]=runs.last().first..i
            else runs.add(i..i)
        }
        val dash=runs.singleOrNull { r-> val ys=r.flatMap { cols[it] }; r.count()>=3 && ys.max()-ys.min()<=4 } ?:return null
        fun decode(group:List<IntRange>):Int? {
            if(group.size !in 1..3)return null
            // Adjacent glyphs may occupy every column even when their strokes do not touch.
            val wide=group.singleOrNull { it.count()>17 }
            if(wide!=null){
                if(wide.count()>30 || group.size>2 || group.count { it.count()>17 }!=1)return null
                val index=group.indexOf(wide)
                return (7..15).mapNotNull { width ->
                    if(wide.count()-width !in 7..15)return@mapNotNull null
                    val cut=wide.first+width
                    decode(group.take(index)+listOf(wide.first until cut,cut..wide.last)+group.drop(index+1))
                }.distinct().singleOrNull()
            }
            var number=0
            for(r in group){
                val ys=r.flatMap { cols[it] };val h=ys.max()-ys.min()
                if(h !in 10..21 || r.count() !in 4..17)return null
                val bits=buildString { for(j in 0..14)for(i in 0..9){
                    val x=r.first+((r.last-r.first)*i/9.0).roundToInt()
                    append(if(ys.min()+(h*j/14.0).roundToInt() in cols[x]) '1' else '0')
                } }
                val scores=rank(bits)
                if(scores[0].second>22 || scores[1].second-scores[0].second<5)return null
                number=number*10+scores[0].first
            }
            return number
        }
        val chapter=decode(runs.filter { it.last<dash.first }) ?:return null
        val stage=decode(runs.filter { it.first>dash.last }) ?:return null
        return if(chapter>0 && stage in 1..80) chapter to stage else null
    }

