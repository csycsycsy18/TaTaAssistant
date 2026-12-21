package com.tataassistant.app.campaign

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tataassistant.app.reference.ReferenceStore
import kotlin.math.abs
import kotlin.math.roundToInt

// Compare only opaque pixels: ranks and element colors behind the character vary by account.
internal class PushPortraits(context:android.content.Context,private val targets:Set<String>, private val ownedForms:Map<String,String>){
    constructor(store:CampaignStore, targets:Set<String>, ownedForms:Map<String,String>):this(store.context,targets,ownedForms)
    private class Portrait(val species:String,val form:String,val points:IntArray)
    private val portraits=buildList{
        ReferenceStore.database(context).rawQuery("SELECT species_id,portrait,id FROM forms WHERE portrait IS NOT NULL",null).use{c->
            while(c.moveToNext()){
                val bytes=c.getBlob(1)
                val b=BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply{inSampleSize=4})?:continue
                try{
                    var left=b.width;var right=0;var top=b.height;var bottom=0
                    for(y in 0 until b.height step 2)for(x in 0 until b.width step 2)if(b.getPixel(x,y) ushr 24>200){
                        left=minOf(left,x);right=maxOf(right,x);top=minOf(top,y);bottom=maxOf(bottom,y)
                    }
                    val span=maxOf(right-left,bottom-top)
                    if(span<8)continue
                    val points=ArrayList<Int>()
                    for(j in 1..9)for(i in 1..9){
                        val x=left+(right-left)*i/10;val y=top+(bottom-top)*j/10
                        val color=b.getPixel(x,y)
                        if(color ushr 24<245)continue
                        points+=((x-(right+left)/2.0)*100/span).roundToInt()
                        points+=((y-(bottom+top)/2.0)*100/span).roundToInt()
                        points+=color
                    }
                    if(points.size>=72)add(Portrait(c.getString(0),c.getString(2),points.toIntArray()))
                }finally{b.recycle()}
            }
        }
    }
    private fun error(
        p: Portrait, pixels: IntArray, width: Int, height: Int,
        x: Int, y: Int, size: Int, stride: Int, ceiling: Int = 255
    ): Int {
        var total = 0
        val count = ((p.points.size / 3 + stride - 1) / stride) * 3
        val limit = ceiling * count
        var i=0
        while(i<p.points.size){
            val column=x+p.points[i]*size/100;val row=y+p.points[i+1]*size/100
            if(column !in 0 until width || row !in 0 until height)return 255
            val a=p.points[i+2];val b=pixels[row*width+column]
            total += abs((a and 255) - (b and 255)) +
                abs((a shr 8 and 255) - (b shr 8 and 255)) +
                abs((a shr 16 and 255) - (b shr 16 and 255))
            if (total >= limit) return ceiling
            i += 3 * stride
        }
        return total/count
    }
    fun identify(pixels:IntArray,center:Spot,card:Boolean):String? = match(pixels,592,1280,center,card,false)
    fun guideForm(pixels: IntArray, size: Int): String? =
        match(pixels, size, size, Spot(size / 2, size / 2), card = false, formRequired = true)

    private fun match(
        pixels: IntArray,
        width: Int,
        height: Int,
        center: Spot,
        card: Boolean,
        formRequired: Boolean
    ): String? {
        val sizes = if (card) intArrayOf(62, 80, 98, 116) else intArrayOf(52, 70, 86)
        data class Fit(val p:Portrait,val x:Int,val y:Int,val size:Int,val err:Int)
        val best=portraits.map { p->
            var fit=Fit(p,0,0,0,256)
            for(s in sizes)for(dy in -24..12 step 6)for(dx in -16..16 step 8){
                val x=center.x+dx;val y=center.y+dy
                val err=error(p,pixels,width,height,x,y,s,4)
                if(err<fit.err)fit=Fit(p,x,y,s,err)
            }
            fit
        }
        val finalists = if (formRequired) best else best
            .sortedBy { it.err - if (ownedForms[it.p.species]==it.p.form) 3 else 0 }
            .groupBy { it.p.species }.values.flatMap { it.take(2) }
            .sortedBy { it.err - if (ownedForms[it.p.species]==it.p.form) 3 else 0 }.take(18)
        val matches=finalists.map { f->
            // Scores at or above 43 cannot defeat a qualifying score of 30
            // or invalidate the required 13-point margin.
            var score = if (formRequired) 43 else 255
            for(s in f.size-8..f.size+8 step 4)for(y in f.y-4..f.y+4 step 2)for(x in f.x-4..f.x+4 step 2)
                score=minOf(score,error(f.p,pixels,width,height,x,y,s,1,score))
            f.p to score
        }.sortedBy { it.second }.distinctBy { it.first.species }
        val winner=matches.firstOrNull()?:return null
        val result = if (formRequired) winner.first.form else winner.first.species
        return result.takeIf { (formRequired || it in targets) && winner.second<=30 &&
            (matches.getOrNull(1)?.second?:255)-winner.second>=13 }
    }
}
