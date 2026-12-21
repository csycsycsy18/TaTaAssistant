package com.tataassistant.app.campaign

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

internal class GuideTowerModel(context: Context) : AutoCloseable {
    private class Example(val group: Int, val id: String, val vector: FloatArray)
    private val mean: FloatArray
    private val head: Array<FloatArray>
    private val examples: List<Example>
    private val patches:List<Pair<Example,ByteArray>>
    private val extra:List<Pair<Example,ByteArray>>
    private val engine: Interpreter
    private val input = ByteBuffer.allocateDirect(224*224*12).order(ByteOrder.nativeOrder())
    private val pixels = IntArray(224*224)
    private val output = ByteBuffer.allocateDirect(1024*4).order(ByteOrder.nativeOrder())
    init {
        DataInputStream(context.assets.open("guide-head.bin").buffered()).use { stream ->
            require(stream.readInt()==1 && stream.readInt()==1024)
            val classes=stream.readInt()
            val count=stream.readInt()
            fun vector()=FloatArray(1024){stream.readFloat()}
            mean=vector()
            head=Array(classes){vector()}
            examples=List(count){
                val group=stream.readInt()
                stream.readInt()
                Example(group,stream.readUTF(),vector())
            }
            val n=stream.readInt()
            patches=examples.takeLast(n).map { it to ByteArray(363).also(stream::readFully) }
        }
        extra=DataInputStream(context.assets.open("guide-extra.bin").buffered()).use { stream ->
            buildList {
                while(stream.available()>0) {
                    val id=stream.readUTF()
                    add(examples.first { it.id==id } to ByteArray(363).also(stream::readFully))
                }
            }
        }
        val bytes=context.assets.open("mobilenet_v3_small.tflite").use { it.readBytes() }
        val model=ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        model.put(bytes)
        model.rewind()
        engine=Interpreter(model,Interpreter.Options().setNumThreads(2))
    }

    // Strict match before inference for previously verified individual sprites.
    fun exactSprite(tile:IntArray,side:Int):String? {
        val start=side/2
        var winner: Example? = null
        var best=363*22
        var runner=best
        for((sample,patch) in extra){
            var err=0
            var k=0
            for(y in -20..20 step 4){
                if(err>=363*22)break
                for(x in -20..20 step 4){
                    val rgb=tile[(start-5+y)*side+start+x]
                    for(shift in 16 downTo 0 step 8)
                        err+=kotlin.math.abs((rgb shr shift and 255)-(patch[k++].toInt() and 255))
                }
            }
            if(err<best){
                if(winner?.group != sample.group) runner = best
                winner = sample
                best=err
            }else if(sample.group != winner?.group && err<runner)runner=err
        }
        return winner?.id?.takeIf { best<=363*10 && runner-best>=363*10 }
    }

    private class Action(val group:Int,val embedding:FloatArray,val outline:FloatArray)
    private class ActionBank(val mean:FloatArray,val head:Array<FloatArray>,val samples:List<Action>)
    private fun readBank(context:Context,file:String):ActionBank =
        DataInputStream(context.assets.open(file).buffered()).use { stream ->
            require(stream.readInt()==1 && stream.readInt()==head.size)
            val count=stream.readInt()
            fun vector(n:Int)=FloatArray(n){stream.readFloat()}
            val mean=vector(1024)
            val weights=Array(head.size){vector(1024)}
            val samples=List(count){
                val group=stream.readInt()
                require(group in head.indices)
                Action(group,vector(1024),vector(256))
            }
            ActionBank(mean,weights,samples)
        }
    private val originalBank=readBank(context,"guide-actions.bin")
    private val expandedBank by lazy { readBank(context,"guide-actions-extra.bin") }

    // Compare chains, keeping a form from the best matching original exemplar.
    private fun actionMatch(v:FloatArray, rgb:IntArray, candidates:List<Pair<Example,Float>>):String? {
        fun dotProduct(a:FloatArray,b:FloatArray):Float {
            var value=0f
            for(i in a.indices)value+=a[i]*b[i]
            return value
        }
        val outline=FloatArray(256){i ->
            val x=(i%16+2)*3.2f
            val y=(i/16+2)*3.2f
            var sum=0f
            for(dy in 0..2)for(dx in 0..2){
                val p=rgb[(y.toInt()+dy)*64+x.toInt()+dx]
                sum+=(p shr 16 and 255)*.299f+(p shr 8 and 255)*.587f+(p and 255)*.114f
            }
            sum/9f
        }
        val avg=outline.average().toFloat()
        for(i in outline.indices)outline[i]-=avg
        val length=sqrt(dotProduct(outline,outline)).coerceAtLeast(1f)
        for(i in outline.indices)outline[i]/=length
        val near=FloatArray(head.size){-1f}
        for((e,score) in candidates)near[e.group]=score
        val shape=FloatArray(head.size){-1f}
        // The second bank contains only new exemplars. Keep the original maxima.
        fun classify(bank:ActionBank):String? {
            val centered=FloatArray(v.size){v[it]-bank.mean[it]}
            val logits=bank.head.map { dotProduct(centered,it) }
            val top=logits.indices.sortedByDescending { logits[it] }.take(3)
            for(a in bank.samples){
                near[a.group]=maxOf(near[a.group],dotProduct(v,a.embedding))
                shape[a.group]=maxOf(shape[a.group],dotProduct(outline,a.outline))
            }
            val scores=near.indices.map { near[it]+.35f*shape[it] }
            val ranked=top.sortedByDescending { scores[it] }
            val g=ranked.first()
            if(scores[g]<.8f || scores[g]-scores[ranked[1]]<.04f || scores.max()-scores[g]>.02f)return null
            return candidates.firstOrNull { it.first.group==g }?.first?.id
        }
        return classify(originalBank) ?: classify(expandedBank)
    }

    internal fun embedding(opaque:IntArray,width:Int):FloatArray? {
        val small=Bitmap.createBitmap(opaque,width,width,Bitmap.Config.ARGB_8888)
        small.setHasAlpha(false)
        val large=Bitmap.createScaledBitmap(small,224,224,true)
        large.getPixels(pixels,0,224,0,0,224,224)
        large.recycle()
        small.recycle()
        input.clear()
        for(p in pixels){
            input.putFloat((p shr 16 and 255)/255f)
            input.putFloat((p shr 8 and 255)/255f)
            input.putFloat((p and 255)/255f)
        }
        input.rewind()
        output.clear()
        engine.run(input,output)
        output.rewind()
        val v=FloatArray(1024){output.float}
        val norm=sqrt(v.sumOf { (it*it).toDouble() }).toFloat()
        if(!norm.isFinite() || norm<=0f)return null
        for(i in v.indices)v[i]/=norm
        return v
    }

    fun match(tile:IntArray,side:Int):String? {
        val start=side/2
        val opaque=IntArray(4096){ tile[(start-37+it/64)*side+start-32+it%64] or (255 shl 24) }
        val v=embedding(opaque,64) ?: return null
        fun dot(a:FloatArray,b:FloatArray):Float {
            var t=0f
            for(i in a.indices)t+=a[i]*b[i]
            return t
        }
        val centered=FloatArray(v.size){v[it]-mean[it]}
        val logits=head.map { dot(centered,it).toDouble() }
        val best=logits.max()
        val group=logits.indexOf(best)
        val weights=logits.map { exp((it-best)*8) }
        val margin=(1.0-weights.sortedDescending()[1])/weights.sum()
        // Never choose a form solely because it belongs to the winning species.
        val candidates=examples.groupBy { it.group }.values.map { list ->
            list.map { it to dot(v, it.vector) }.maxBy { it.second }
        }.sortedByDescending { it.second }
        val (first,score)=candidates.first()
        if(margin>=0.05 && score>=0.70f && score-candidates[1].second>=0.05f && first.group==group)
            return first.id
        fun rank(pool:List<Pair<Example,ByteArray>>):List<Pair<Example,Int>> {
            // Independent evidence from the central 41x41 pixels. Exclude nearby slots.
            return pool.map { (sample,patch) ->
                var bestError=363*40
                for(dy in -4..4 step 2)for(dx in -4..4 step 2){
                    var err=0
                    var k=0
                    for(y in -20..20 step 4){
                        if(err>=bestError)break
                        for(x in -20..20 step 4){
                            val rgb=tile[(start-5+y+dy)*side+start+x+dx]
                            for(shift in 16 downTo 0 step 8)
                                err+=kotlin.math.abs((rgb shr shift and 255)-(patch[k++].toInt() and 255))
                        }
                    }
                    bestError=minOf(bestError,err)
                }
                sample to bestError
            }.sortedBy { it.second }
        }
        val ranked=rank(patches)
        val (sample,error)=ranked.first()
        val rival=ranked.first { it.first.group != sample.group }.second
        if(sample.group==group && first.group == sample.group && error<=363*24 && rival-error>=363*8)
            return sample.id
        val combined=(ranked+rank(extra)).sortedBy { it.second }
        val (candidate,distance)=combined.first()
        val other=combined.first { it.first.group != candidate.group }.second
        return candidate.id.takeIf { distance<=363*20 && other-distance>=363*10 &&
            (candidate.group==group || candidate.group == first.group || distance<=363*12) } ?: matchingGrid(tile, side) ?: actionMatch(v,opaque,candidates)
    }
    // A few background pixels can dominate the mean error for thin sprites.
    // Require spatial agreement across most of the grid and a distinct runner-up.
    private fun matchingGrid(tile: IntArray, side: Int): String? {
        val center = side / 2
        val scores = mutableMapOf<Int, Pair<String, Int>>()
        for ((sample, patch) in extra) {
            for (dy in -4..4 step 2) for (dx in -4..4 step 2) {
                var hits = 0
                var k = 0
                for (y in -20..20 step 4) for (x in -20..20 step 4) {
                    val rgb = tile[(center - 5 + y + dy) * side + center + x + dx]
                    val error = abs((rgb shr 16 and 255) - (patch[k++].toInt() and 255)) +
                        abs((rgb shr 8 and 255) - (patch[k++].toInt() and 255)) +
                        abs((rgb and 255) - (patch[k++].toInt() and 255))
                    if (error <= 105) hits++
                }
                if (hits > (scores[sample.group]?.second ?: 0)) scores[sample.group] = sample.id to hits
            }
        }
        val ranked = scores.values.sortedByDescending { it.second }
        if (ranked.size < 2) return null
        val best = ranked.first()
        return best.first.takeIf { best.second >= 76 && best.second - ranked[1].second >= 26 }
    }
    override fun close()=engine.close()
}
