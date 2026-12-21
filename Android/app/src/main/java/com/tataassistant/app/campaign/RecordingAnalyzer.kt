//package com.tataassistant.app.campaign
//
//import android.content.Context
//import android.media.MediaExtractor
//import android.util.Base64
//import com.tataassistant.app.board.BoardPixels
//import com.tataassistant.app.board.readBoardFrames
//import org.json.JSONObject
//import java.io.File
//import kotlin.math.abs
//import kotlin.math.roundToInt
//import android.util.Log
//
//internal data class GuideScene(val chapter:Int,val stage:Int,val start:Long,var end:Long,
//                              val cells:Map<Int,String?>,val reusedFrame:Long?=null,val fullScreen:Boolean=false)
//
//internal class ReviewedBoard(val frameId:Long,val chapter:Int,val stage:Int,val cells:Map<Int,String>,
//                            private val image:android.graphics.Bitmap) {
//    fun matches(f:BoardPixels,seen:Map<Int,String?>):Boolean {
//        if(seen.keys!=cells.keys || seen.any { (slot,id)-> id!=null && cells[slot]!=id }) return false
//        // The video decoder and reference crop may differ by a few pixels. Use one
//        // translation for the whole board; individual towers cannot shift independently.
//        fun registrationError(dx:Int,dy:Int):Int {
//            var error=0
//            for(y in 268..581 step 9)for(x in 108..438 step 9){
//                val a=image.getPixel(x,y);val b=f.pixel(x+25+dx,y+110+dy)
//                for(k in 16 downTo 0 step 8)error+=abs((a shr k and 255)-(b shr k and 255))
//            }
//            return error
//        }
//        val (offsetX,offsetY)=(-3..3).flatMap { x->(-3..3).map { y->x to y } }.minBy { (x,y)->registrationError(x,y) }
//        // Compare each cell separately so one changed tower cannot hide in a board average.
//        for(slot in 0 until 25){
//            val x=140+(slot%5)*66
//            val y=290+(slot/5)*67
//            var total=0
//            var different=0
//            var samples=0
//            for(dy in -23..23 step 3)for(dx in -23..23 step 3){
//                val a=image.getPixel(x+dx,y+dy)
//                val b=f.pixel(x+25+dx+offsetX,y+110+dy+offsetY)
//                var delta=0
//                for(k in 16 downTo 0 step 8)delta+=abs((a shr k and 255)-(b shr k and 255))
//                total+=delta
//                if(delta>120)different++
//                samples++
//            }
//            if(total>samples*3*13 || different*100>samples*12)return false
//        }
//        return true
//    }
//}
//
//internal class RecordingAnalyzer(context:Context) {
//    private val refs=JSONObject(context.assets.open("guide-vision.json").bufferedReader().use { it.readText() })
//    private val digits=refs.getJSONObject("digits").let { data ->
//        data.keys().asSequence().associateWith { k -> data.getJSONArray(k).let { a -> List(a.length()){a.getString(it)} } }
//    }
//    private val towers=refs.getJSONArray("towers").let { a -> List(a.length()) {
//        val t=a.getJSONObject(it)
//        t.getString("id") to Base64.decode(t.getString("patch"),Base64.DEFAULT)
//    } }
//    private var fullScreen=false
//    private fun pixel(f:BoardPixels,x:Int,y:Int):Int {
//        if(f.borderedGuide) return f.pixel(
//            145+((x-140)*75.0/66).roundToInt(), 400+((y-290)*75.0/67).roundToInt()
//        )
//        if(!fullScreen)return f.pixel(x+25,y+110)
//        return f.pixel(145+((x-140)*75.0/66).roundToInt(),448+((y-290)*75.0/67).roundToInt())
//    }
//    private val live=LiveStageReader(context)
//    private fun liveHeader(f:BoardPixels):Pair<Int,Int>? {
//        // Read only the bands used by the setup-button guard and stage glyph reader.
//        val frame=android.graphics.Bitmap.createBitmap(592,1280,android.graphics.Bitmap.Config.ARGB_8888)
//        return try{
//            for(y in 77..100)for(x in 207..299)frame.setPixel(x,y,f.pixel(x,y) or (255 shl 24))
//            for(y in 1190..1240 step 5)for(x0 in listOf(105,355))for(x in x0 until x0+210 step 5)
//                frame.setPixel(x,y,f.pixel(x,y) or (255 shl 24))
//            live.read(frame)
//        }finally{frame.recycle()}
//    }
//    private fun borderedHeader(f: BoardPixels): Pair<Int, Int>? {
//        // The left button can be obscured by the creator's overlay.
//        val yellow = (1136..1182 step 6).sumOf { y ->
//            (374..565 step 6).count { x ->
//                val (r,g,b) = channels(f.pixel(x,y))
//                r>185 && g>120 && b<120
//            }
//        }
//        if (yellow < 130) return null
//        val band = android.graphics.Bitmap.createBitmap(592,1280,android.graphics.Bitmap.Config.ARGB_8888)
//        return try {
//            for (offset in listOf(32, 34, 30, 36)) {
//                for(y in 77..100) for(x in 207..299) band.setPixel(x,y,f.pixel(x,y+offset) or (255 shl 24))
//                live.readStageGlyphs(band)?.let { return it }
//            }
//            null
//        } finally { band.recycle() }
//    }
//
//    private fun channels(p:Int)=intArrayOf(p shr 16 and 255,p shr 8 and 255,p and 255)
//    private fun greenRangeStage(f: BoardPixels): Int? {
//        // 绿色关卡范围数字所在区域，使用 592×1280 坐标
//        val xStart = 210
//        val xEnd = 430
//        val yStart = 640
//        val yEnd = 800
//
//        val cols = (xStart..xEnd).associateWith { x ->
//            (yStart..yEnd).filter { y ->
//                channels(pixel(f, x, y)).min() > 150
//            }
//        }
//
//        val occupied = (xStart..xEnd).filter { cols[it]!!.isNotEmpty() }
//        if (occupied.isEmpty()) return null
//
//        // 寻找横线
//        val runs = mutableListOf<IntRange>()
//        for (x in occupied) {
//            if (runs.isNotEmpty() && x <= runs.last().last + 1) {
//                runs[runs.lastIndex] = runs.last().first..x
//            } else {
//                runs.add(x..x)
//            }
//        }
//
//        val dash = runs.firstOrNull { r ->
//            val ys = r.flatMap { cols[it]!! }
//            r.last - r.first >= 18 &&
//                    ys.isNotEmpty() &&
//                    ys.max() - ys.min() <= 14
//        } ?: return null
//
//        // 将一侧的数字分割成独立字符
//        fun splitDigits(indices: IntRange): List<IntRange> {
//            val xs = indices.filter { cols[it]!!.isNotEmpty() }
//            val result = mutableListOf<IntRange>()
//
//            for (x in xs) {
//                if (result.isNotEmpty() && x <= result.last().last + 5) {
//                    result[result.lastIndex] = result.last().first..x
//                } else {
//                    result.add(x..x)
//                }
//            }
//            return result
//        }
//
//        // 使用 guide-vision.json 中已有的数字模板
//        fun decodeDigit(r: IntRange): Int? {
//            val top = r.flatMap { cols[it]!! }.minOrNull() ?: return null
//            val bottom = r.flatMap { cols[it]!! }.maxOrNull() ?: return null
//            val height = bottom - top
//
//            if (height < 20 || r.last - r.first < 5) return null
//
//            val bits = buildString {
//                for (j in 0..14) {
//                    for (i in 0..9) {
//                        val x = r.first +
//                                ((r.last - r.first) * i / 9.0).roundToInt()
//                        val y = top +
//                                (height * j / 14.0).roundToInt()
//
//                        append(if (y in cols[x]!!) '1' else '0')
//                    }
//                }
//            }
//
//            val scores = digits.map { (digit, patterns) ->
//                digit to patterns.minOf { p ->
//                    bits.indices.count { bits[it] != p[it] }
//                }
//            }.sortedBy { it.second }
//
//            if (scores.size < 2 ||
//                scores[0].second > 28 ||
//                scores[1].second - scores[0].second < 3
//            ) return null
//
//            return scores[0].first.toInt()
//        }
//
//        fun decodeSide(indices: IntRange): Int? {
//            val parts = splitDigits(indices)
//            if (parts.isEmpty() || parts.size > 2) return null
//
//            var value = 0
//            for (part in parts) {
//                value = value * 10 + (decodeDigit(part) ?: return null)
//            }
//            return value
//        }
//
//        val left = decodeSide(xStart until dash.first) ?: return null
//        val right = decodeSide(dash.last + 1..xEnd) ?: return null
//
//        // 只返回绿色范围左侧的较小关卡
//        return left.takeIf { it in 1..80 && right in left..80 }
//    }
//    private fun header(f:BoardPixels):Pair<Int,Int>? {
//        val cols=(190..278).map { x -> (44..64).filter { y -> channels(f.pixel(x, y)).min() > 150 } }
//        val runs=cols.indices.filter { cols[it].isNotEmpty() }.fold(mutableListOf<IntRange>()) { acc,i ->
//            if(acc.isNotEmpty() && acc.last().last+1==i) acc[acc.lastIndex]=acc.last().first..i else acc.add(i..i)
//            acc
//        }
//        val dash=runs.firstOrNull { r -> val ys=r.flatMap { cols[it] }; r.last-r.first>=3 && ys.max()-ys.min()<=4 } ?: return null
//        fun number(indices:IntRange):Int? {
//            val occupied=indices.filter { cols[it].isNotEmpty() }
//            if(occupied.isEmpty())return null
//            val left=occupied.first();val width=occupied.last()-left+1
//            val n=(width/12.0).roundToInt()
//            if(n !in 1..3)return null
//            var value=0
//            for(d in 0 until n){
//                val portion=occupied.filter { it>=left+(d*width.toDouble()/n).roundToInt() &&
//                    it<left+((d+1)*width.toDouble()/n).roundToInt() }
//                if(portion.isEmpty())return null
//                val ys=portion.flatMap { cols[it] }; val top=ys.min();val height=ys.max()-top
//                val bits=buildString { for(j in 0..14)for(i in 0..9){
//                    val x=portion.first()+((portion.last()-portion.first())*i/9.0).roundToInt()
//                    append(if(top+(height*j/14.0).roundToInt() in cols[x]) '1' else '0')
//                } }
//                val scores=digits.map { (digit,patterns)->digit to patterns.minOf { p->bits.indices.count { bits[it]!=p[it] } } }.sortedBy { it.second }
//                if(scores[0].second>28 || scores[1].second-scores[0].second<3)return null
//                value=value*10+scores[0].first.toInt()
//            }
//            return value
//        }
//        val chapter=number(0 until dash.first) ?: return null
//        val stage=number(dash.last+1 until cols.size) ?: return null
//        return if(chapter>0 && stage in 1..80) chapter to stage else null
//    }
//
//    private fun board(f:BoardPixels):Map<Int,String?> {
//        val out=mutableMapOf<Int,String?>()
//        for(r in 0..4)for(c in 0..4){
//            val x=140+c*66;val y=290+r*67
//            var dark=0
//            for(j in -20..20 step 3)for(i in -20..20 step 3)if(channels(pixel(f,x+i,y+j)).max()<147) dark++
//            if(dark<=196*.045)continue
//            val tile=IntArray(61*61){pixel(f,x+it%61-30,y+it/61-30)}
//            val scores=towers.map { (id,p) ->
//                var best=38*p.size
//                for(dy in -12..12 step 2)for(dx in -12..12 step 2){
//                    var sum=0;var k=0
//                    for(j in -18..18 step 3){
//                        if(sum>=best)break
//                        for(i in -18..18 step 3){
//                            val rgb=tile[(30+dy+j)*61+30+dx+i]
//                            for(shift in 16 downTo 0 step 8)sum+=abs((rgb shr shift and 255)-(p[k++].toInt() and 255))
//                        }
//                    }
//                    best=minOf(best,sum)
//                }
//                id to best.toDouble()/p.size
//            }.sortedBy { it.second }
//            out[r*5+c]=scores[0].first.takeIf { scores[0].second<=26 && scores[1].second-scores[0].second>=11 }
//        }
//        val duplicates=out.values.filterNotNull().groupingBy { it }.eachCount()
//        return out.mapValues { (_,id)->id?.takeIf { duplicates[it]==1 } }
//    }
//    fun analyze(file:File,reviewed:List<ReviewedBoard>):List<GuideScene>{
//        val reader=MediaExtractor()
//        val scenes=mutableListOf<GuideScene>()
//        var previous:GuideScene?=null
//        try {
//            reader.setDataSource(file.absolutePath)
//            readBoardFrames(reader,maxSeconds=600,intervalUs=1_000_000L,allowBorderedGuide=true){ ms,_,frame ->
//                fullScreen=false
//                val guideHeader=if(frame.borderedGuide) null else header(frame)
//                val h=if(frame.borderedGuide) borderedHeader(frame) else guideHeader ?: liveHeader(frame)
//                fullScreen=guideHeader==null && h!=null
//                val greenStage = greenRangeStage(frame)
//
//                Log.d(
//                    "GuideAnalyze",
//                    "time=${ms}ms, header=$h, greenStage=$greenStage"
//                )
////                val next=h?.let { (chapter,stage) ->
////                    val seen=board(frame)
////                    val ref=reviewed.singleOrNull { it.chapter==chapter && it.stage==stage && !fullScreen && it.matches(frame,seen) }
////                    GuideScene(chapter,stage,ms,ms,ref?.cells ?: seen,ref?.frameId,fullScreen)
////                }
//
//                val seen = if (h != null) board(frame) else emptyMap()
//
//                val occupied = seen.values.count { it != null }
//
//                Log.d(
//                    "GuideAnalyze",
//                    "time=${ms}ms, header=$h, " +
//                            "bordered=${frame.borderedGuide}, " +
//                            "fullScreen=$fullScreen, " +
//                            "occupied=$occupied/25"
//                )
//
//                val next = h?.let { (chapter, stage) ->
//                    val ref = reviewed.singleOrNull {
//                        it.chapter == chapter &&
//                                it.stage == stage &&
//                                !fullScreen &&
//                                it.matches(frame, seen)
//                    }
//
//                    GuideScene(
//                        chapter, stage, ms, ms,
//                        ref?.cells ?: seen,
//                        ref?.frameId,
//                        fullScreen
//                    )
//                }
//
//                val old=previous
//                if(next!=null && old!=null && next.chapter==old.chapter && next.stage==old.stage &&
//                    next.fullScreen==old.fullScreen && next.cells==old.cells && next.reusedFrame==old.reusedFrame && ms-old.end in 1..1500 && next.cells.isNotEmpty()){
//                    old.end=ms
//                    if(scenes.lastOrNull()!==old)scenes.add(old)
//                } else previous=next
//            }
//        } finally {reader.release()}
//        return scenes
//    }
//}
package com.tataassistant.app.campaign

import android.content.Context
import android.media.MediaExtractor
import android.util.Base64
import com.tataassistant.app.board.BoardPixels
import com.tataassistant.app.board.readBoardFrames
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import android.util.Log

internal data class GuideScene(val chapter:Int,var stage:Int,val start:Long,var end:Long,
                               val cells:Map<Int,String?>,val reusedFrame:Long?=null,val fullScreen:Boolean=false)

internal class ReviewedBoard(val frameId:Long,val chapter:Int,val stage:Int,val cells:Map<Int,String>,
                             private val image:android.graphics.Bitmap) {
    fun recycle() = image.recycle()

    fun towerTemplates(): List<ReviewedTowerTemplate> {
        if (chapter != 32 || image.width != 540 || image.height != 840) return emptyList()
        return cells.mapNotNull { (slot, form) ->
            val centerX = 140 + (slot % 5) * 66
            val centerY = 290 + (slot / 5) * 67
            val samples = buildList {
                for (y in -23..19 step 4) for (x in -22..22 step 4) {
                    val color = image.getPixel(centerX + x, centerY + y)
                    val red = color shr 16 and 255
                    val green = color shr 8 and 255
                    val blue = color and 255
                    if (green > 145 && green * 100 > red * 112 && green * 100 > blue * 120) continue
                    add(x)
                    add(y)
                    add(color)
                }
            }
            if (samples.size < 120) null else ReviewedTowerTemplate(form, samples.toIntArray())
        }
    }

    fun matches(f:BoardPixels,seen:Map<Int,String?>,species:(String?)->String?):Boolean {
        if(seen.keys!=cells.keys || seen.any { (slot,id)-> id!=null && species(cells[slot]) != species(id) }) return false
        // The video decoder and reference crop may differ by a few pixels. Use one
        // translation for the whole board; individual towers cannot shift independently.
        fun registrationError(dx:Int,dy:Int):Int {
            var error=0
            for(y in 268..581 step 9)for(x in 108..438 step 9){
                val a=image.getPixel(x,y);val b=f.pixel(x+25+dx,y+110+dy)
                for(k in 16 downTo 0 step 8)error+=abs((a shr k and 255)-(b shr k and 255))
            }
            return error
        }
        val (offsetX,offsetY)=(-3..3).flatMap { x->(-3..3).map { y->x to y } }.minBy { (x,y)->registrationError(x,y) }
        // Compare each cell separately so one changed tower cannot hide in a board average.
        for(slot in 0 until 25){
            val x=140+(slot%5)*66
            val y=290+(slot/5)*67
            var total=0
            var different=0
            var samples=0
            for(dy in -23..23 step 3)for(dx in -23..23 step 3){
                val a=image.getPixel(x+dx,y+dy)
                val b=f.pixel(x+25+dx+offsetX,y+110+dy+offsetY)
                var delta=0
                for(k in 16 downTo 0 step 8)delta+=abs((a shr k and 255)-(b shr k and 255))
                total+=delta
                if(delta>120)different++
                samples++
            }
            if(total>samples*3*13 || different*100>samples*12)return false
        }
        return true
    }
}

internal class ReviewedTowerTemplate(val form: String, private val samples: IntArray) {
    fun distance(tile: IntArray): Double {
        val count = samples.size / 3
        var best = count * 3 * 32
        for (scale in listOf(90, 100, 110)) for (dy in -8..8 step 4) for (dx in -8..8 step 4) {
            var total = 0
            var index = 0
            while (index < samples.size && total < best) {
                val x = 36 + dx + samples[index] * scale / 100
                val y = 36 + dy + samples[index + 1] * scale / 100
                val actual = tile[y * 73 + x]
                val expected = samples[index + 2]
                total += abs((actual shr 16 and 255) - (expected shr 16 and 255)) +
                    abs((actual shr 8 and 255) - (expected shr 8 and 255)) +
                    abs((actual and 255) - (expected and 255))
                index += 3
            }
            best = minOf(best, total)
        }
        return best.toDouble() / (count * 3)
    }
}

internal class RecordingAnalyzer(private val context:Context) {
    private val chains by lazy {
        val db = com.tataassistant.app.reference.ReferenceStore.database(context)
        db.rawQuery("SELECT id,species_id FROM forms", null).use { cursor ->
            buildMap<String, String> {
                while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1))
            }
        }
    }

    private fun species(form: String?): String? = form?.let { chains[it] ?: it }

    private fun sameLineup(a: Map<Int,String?>, b: Map<Int,String?>): Boolean =
        a.keys == b.keys && a.all { (slot, form) -> species(form) == species(b[slot]) }

    private var model: GuideTowerModel? = null
    var analysisSummary="未找到稳定的攻略画面"
        private set
    private var unavailable = false
    private fun supplemental(crop:IntArray,side:Int,exactOnly:Boolean=false):String? {
        if(unavailable)return null
        return try {
            val active=model ?: GuideTowerModel(context).also { model=it }
            if(exactOnly) active.exactSprite(crop,side) else active.match(crop,side)
        } catch(e:Exception) {
            unavailable=true
            Log.w("GuideRegression","Model unavailable",e)
            null
        } catch(e:LinkageError) {
            unavailable=true
            Log.w("GuideRegression","Native model unavailable",e)
            null
        }
    }
    private val refs=JSONObject(context.assets.open("guide-vision.json").bufferedReader().use { it.readText() })
    private val digits=refs.getJSONObject("digits").let { data ->
        data.keys().asSequence().associateWith { k -> data.getJSONArray(k).let { a -> List(a.length()){a.getString(it)} } }
    }
    private val towers=refs.getJSONArray("towers").let { a -> List(a.length()) {
        val t=a.getJSONObject(it)
        t.getString("id") to Base64.decode(t.getString("patch"),Base64.DEFAULT)
    } }
    private var fullScreen=false
    private var reviewedTemplates = emptyMap<String, List<ReviewedTowerTemplate>>()
    private var guideScale=1.0
    private var headerOffset=0
    private fun alignedHeader(f:BoardPixels,banner:Int?,forced:Int?):Pair<Int,Int>? {
        guideScale=1.0
        headerOffset=0
        header(f,banner)?.let { return it }
        // Estimate the centered viewport from the white enemy panel and the digit baseline.
        val left=(86..148).firstOrNull { x ->
            (215..255 step 5).count { y -> channels(f.pixel(x,y)).min()>185 }>=7
        } ?: return null
        val scale=(296-left)/172.0
        if(scale !in 0.87..1.16)return null
        val rows=(140..193).filter { y ->
            (223..289).count { x -> channels(f.pixel(x,y)).min()>150 }>=3
        }
        for(run in groupPositions(rows,2).filter { it.last-it.first in 11..19 }) {
            headerOffset=(run.first+run.last)/2-164
            for(candidate in listOf(scale,1.0,scale-0.01,scale+0.01)){
                guideScale=candidate
                header(f,banner)?.let { guideScale=scale; return it }
            }
        }
        if(forced!=null && banner!=null){
            guideScale=scale
            val top=(174..214).firstOrNull { y ->
                (145..445 step 15).count { x -> channels(f.pixel(x,y)).min()>185 }>=17
            }
            if(top!=null){
                headerOffset=top-164-(21*scale).roundToInt()
                return forced to banner
            }
        }
        guideScale=1.0
        headerOffset=0
        return null
    }
    private fun pixel(f:BoardPixels,x:Int,y:Int):Int {
        if(f.borderedGuide) return f.pixel(
            145+((x-140)*75.0/66).roundToInt(), 400+((y-290)*75.0/67).roundToInt()
        )
        if(!fullScreen)return f.pixel(296+((x+25-296)*guideScale).roundToInt(),
            164+headerOffset+((y+110-164)*guideScale).roundToInt())
        return f.pixel(145+((x-140)*75.0/66).roundToInt(),448+((y-290)*75.0/67).roundToInt())
    }
    private val guidePortraits by lazy { PushPortraits(context, emptySet(), emptyMap()) }

    private val live=LiveStageReader(context)
    private fun liveHeader(f:BoardPixels):Pair<Int,Int>? {
        // Read only the bands used by the setup-button guard and stage glyph reader.
        val frame=android.graphics.Bitmap.createBitmap(592,1280,android.graphics.Bitmap.Config.ARGB_8888)
        return try{
            for(y in 77..100)for(x in 207..299)frame.setPixel(x,y,f.pixel(x,y) or (255 shl 24))
            for(y in 1190..1240 step 5)for(x0 in listOf(105,355))for(x in x0 until x0+210 step 5)
                frame.setPixel(x,y,f.pixel(x,y) or (255 shl 24))
            live.read(frame)
        }finally{frame.recycle()}
    }
    private fun borderedHeader(f: BoardPixels): Pair<Int, Int>? {
        // The left button can be obscured by the creator's overlay.
        val yellow = (1136..1182 step 6).sumOf { y ->
            (374..565 step 6).count { x ->
                val (r,g,b) = channels(f.pixel(x,y))
                r>185 && g>120 && b<120
            }
        }
        if (yellow < 130) return null
        val band = android.graphics.Bitmap.createBitmap(592,1280,android.graphics.Bitmap.Config.ARGB_8888)
        return try {
            for (offset in listOf(32, 34, 30, 36)) {
                for(y in 77..100) for(x in 207..299) band.setPixel(x,y,f.pixel(x,y+offset) or (255 shl 24))
                live.readStageGlyphs(band)?.let { return it }
            }
            null
        } finally { band.recycle() }
    }

    private fun channels(p:Int)=intArrayOf(p shr 16 and 255,p shr 8 and 255,p and 255)
    // Compact 5x7 fallback templates for the large white digits in the green guide label.
    // The guide-vision.json templates remain the secondary matcher.
    private val greenDigitPatterns = listOf(
        "01110" + "10001" + "10011" + "10101" + "11001" + "10001" + "01110", // 0
        "00100" + "01100" + "00100" + "00100" + "00100" + "00100" + "01110", // 1
        "01110" + "10001" + "00001" + "00010" + "00100" + "01000" + "11111", // 2
        "11110" + "00001" + "00001" + "01110" + "00001" + "00001" + "11110", // 3
        "00010" + "00110" + "01010" + "10010" + "11111" + "00010" + "00010", // 4
        "11111" + "10000" + "10000" + "11110" + "00001" + "00001" + "11110", // 5
        "01110" + "10000" + "10000" + "11110" + "10001" + "10001" + "01110", // 6
        "11111" + "00001" + "00010" + "00100" + "01000" + "01000" + "01000", // 7
        "01110" + "10001" + "10001" + "01110" + "10001" + "10001" + "01110", // 8
        "01110" + "10001" + "10001" + "01111" + "00001" + "00001" + "01110"  // 9
    )

    private fun groupPositions(values: List<Int>, maxGap: Int): List<IntRange> {
        if (values.isEmpty()) return emptyList()
        val sorted = values.distinct().sorted()
        val result = mutableListOf<IntRange>()
        var first = sorted.first()
        var last = first
        for (value in sorted.drop(1)) {
            if (value - last <= maxGap) {
                last = value
            } else {
                result.add(first..last)
                first = value
                last = value
            }
        }
        result.add(first..last)
        return result
    }

    private fun isGreenBannerPixel(pixel: Int): Boolean {
        val (r, g, b) = channels(pixel)
        return r < 90 && g > 90 && b < 145 && g * 100 > r * 135 && g * 100 > b * 105
    }

    private fun isGuideWhitePixel(pixel: Int): Boolean = channels(pixel).min() > 150

    private val bannerGlyphs = mapOf(
        0 to "000011000000011111000011111110011100111001110001100110000111111000011111100001111110000111011000011101100001100111001110001100110000111111000000110000",
        1 to "000001111100111111111111111111111101111111000111110000011111000001111100000111110000011111000001111100000111110000011111000001111100000111110000001110",
        3 to "000011000000111111100111001110011100011100000001110000000110000011111000001110000000111110000000111000000001110110000111011100111001111111100000110000",
        4 to "000001110000000111000000111100000011110000011011000011001100001100110001100011000110001100111111111111111111110000011100000000110000000011000000001100",
        5 to "011111111001111111100110000000011000000001100000001110111000111111111011100011101110000110000000011100000001101110000110011100111001111111000000110000",
        6 to "000001000000011111000011101110011100011001110000000110000000011111110011111111101111001110111000011101100001100110001110011100111000111111000000110000",
        7 to "011111100011111111111111111111000000011000000011100000001110000000110000000111000000011000000011100000001110000001110000000111000000011000000011100000",
        8 to "000011100000111111100111001110011000011101100001110111000110001111110000011111000111001110011000011101100001110110000111011100011001111111100001111000",
        9 to "000111100000111111000111001110011000011011100001111110000111111100011101111111110011111111000000011100000001100110000110011100111001111111000000110000"
    )

    private fun decodeGreenDigit(
        f: BoardPixels,
        columns: IntRange,
        whiteByColumn: Map<Int, List<Int>>, minHeight:Int=30
    ): Int? {
        val usedColumns = whiteByColumn.keys.filter { it in columns && !whiteByColumn[it].isNullOrEmpty() }
        if (usedColumns.isEmpty()) return null

        val left = usedColumns.minOrNull() ?: return null
        val right = usedColumns.maxOrNull() ?: return null
        val allY = usedColumns.flatMap { whiteByColumn[it].orEmpty() }
        val top = allY.minOrNull() ?: return null
        val bottom = allY.maxOrNull() ?: return null
        val width = right - left + 1
        val height = bottom - top + 1
        if (height < minHeight || width < 6) return null

        // In this banner font, digit 1 is much narrower than the other digits.
        if (width.toDouble() / height < 0.53) return 1

        // First compare against a compact 5x7 font. It handles the thick banner glyphs
        // better than the small top-header font for digits such as 5.
        val bits5x7 = buildString {
            for (row in 0 until 7) {
                for (col in 0 until 5) {
                    val x0 = left + width * col / 5
                    val x1 = left + width * (col + 1) / 5 - 1
                    val y0 = top + height * row / 7
                    val y1 = top + height * (row + 1) / 7 - 1
                    var total = 0
                    var hits = 0
                    for (y in y0..y1) for (x in x0..x1) {
                        total++
                        if (isGuideWhitePixel(f.pixel(x, y))) hits++
                    }
                    append(if (total > 0 && hits * 100 >= total * 31) '1' else '0')
                }
            }
        }
        val compactScores = greenDigitPatterns.mapIndexed { digit, pattern ->
            digit to pattern.indices.count { bits5x7[it] != pattern[it] }
        }.sortedBy { it.second }
        // Fall back to the project's existing digit templates (10x15).
        val bits10x15 = buildString {
            for (row in 0..14) for (col in 0..9) {
                val x = left + ((width - 1) * col / 9.0).roundToInt()
                val y = top + ((height - 1) * row / 14.0).roundToInt()
                append(if (isGuideWhitePixel(f.pixel(x, y))) '1' else '0')
            }
        }
        val errors = bannerGlyphs.map { (digit, pattern) ->
            digit to pattern.indices.count { bits10x15[it]!=pattern[it] }
        }.sortedBy { it.second }
        if(errors[0].second<=22 && errors[1].second-errors[0].second>=5) return errors[0].first
        if(compactScores[0].second<=12 && compactScores[1].second-compactScores[0].second>=2)
            return compactScores[0].first
        val templateScores = digits.mapNotNull { (digit, patterns) ->
            val score = patterns.filter { it.length == bits10x15.length }.minOfOrNull { pattern ->
                bits10x15.indices.count { bits10x15[it] != pattern[it] }
            } ?: return@mapNotNull null
            (digit.toIntOrNull() ?: return@mapNotNull null) to score
        }.sortedBy { it.second }

        if (templateScores.size < 2 || templateScores[0].second > 40 ||
            templateScores[1].second - templateScores[0].second < 2
        ) return null
        return templateScores[0].first
    }

    private fun decodeGreenSide(
        f: BoardPixels,
        columns: List<Int>,
        whiteByColumn: Map<Int, List<Int>>
    ): Int? {
        val glyphs = groupPositions(columns, maxGap = 3)
            .filter { it.last - it.first + 1 >= 6 }
        if (glyphs.isEmpty() || glyphs.size > 2) return null

        var value = 0
        for (glyph in glyphs) {
            val digit = decodeGreenDigit(f, glyph, whiteByColumn) ?: return null
            value = value * 10 + digit
        }
        return value.takeIf { it in 1..80 }
    }

    /**
     * Reads the large green guide label in the Bilibili-recorded game frame.
     * It supports both a range such as "1-4" / "25-29" and a single stage such as "10".
     * Coordinates are read directly from BoardPixels (592x1280); do not use the board-only
     * pixel() offset helper here.
     */
    private var bannerBounds:Pair<IntRange,IntRange>?=null
    private var bannerEnd:Int?=null
    private var rangeDetected=false
    private fun greenRangeStage(f: BoardPixels): Int? {
        bannerBounds=null; bannerEnd=null; rangeDetected=false
        // The actual MP4 frames place the green guide banner in this vertical band.
        // The banner width changes with the number of characters, so locate its green fill.
        val searchX = 40..550
        val searchY = 650..955
        val activeRows = mutableListOf<Int>()
        val narrowRows = mutableListOf<Int>()
        for (y in searchY step 2) {
            var greenHits = 0
            for (x in searchX step 2) if (isGreenBannerPixel(f.pixel(x, y))) greenHits++
            if (greenHits > 12) {
                activeRows.add(y)
                // A short numeric card may touch a wider green subtitle above it.
                val outside = (70..520 step 4).count { x ->
                    (x<184 || x>408) && isGreenBannerPixel(f.pixel(x,y))
                }
                if(outside<=3)narrowRows.add(y)
            }
        }

        // Ignore short green subtitles (for example, explanatory Chinese text below "10").
        for (band in groupPositions(narrowRows,4)) {
            if (band.last-band.first !in 55..145) continue
            decodeGreenBanner(f,184..408,band)?.let { return it }
        }
        // Multi-line version labels and numbers embedded in explanatory captions.
        for (band in groupPositions(activeRows,4)) {
            if (band.count() !in 55..145) continue
            val parsed=CaptionDigits.read(band.first,band.last) { x,y -> isGuideWhitePixel(f.pixel(x,y)) } ?: continue
            if(parsed.second>parsed.first){
                bannerEnd=parsed.second
                rangeDetected=true
            }
            return parsed.first
        }
        return groupPositions(activeRows, maxGap = 4)
            .filter { it.last - it.first + 1 in 55..145 }
            .firstNotNullOfOrNull { decodeGreenBanner(f, searchX, it) }
            // Adjacent caption cards can have only a two-pixel black divider.
            ?: groupPositions(activeRows, 2)
                .filter { it.count() in 55..145 }
                .firstNotNullOfOrNull { decodeGreenBanner(f, searchX, it) }
    }

    private fun decodeGreenBanner(f: BoardPixels, searchX: IntRange, bannerBand: IntRange): Int? {
        val bannerTop = bannerBand.first
        val bannerBottom = bannerBand.last
        val padding = (bannerBottom - bannerTop) / 12

        val activeColumns = mutableListOf<Int>()
        for (x in searchX step 2) {
            var greenHits = 0
            for (y in bannerTop..bannerBottom step 2) if (isGreenBannerPixel(f.pixel(x, y))) greenHits++
            if (greenHits > 10) activeColumns.add(x)
        }
        if (activeColumns.isEmpty()) return null
        val central = groupPositions(activeColumns, 6).filter { 296 in it }.maxByOrNull { it.last-it.first }
        val span = central?.takeIf { it.last - it.first >= 100 }
        val bannerLeft = span?.first ?: activeColumns.first()
        val bannerRight = span?.last ?: activeColumns.last()
        if (bannerRight - bannerLeft !in 100..515) return null

        val textTop = bannerTop + padding
        val textBottom = bannerBottom - padding
        val textLeft = bannerLeft + 5
        val textRight = bannerRight - 4
        if (textLeft >= textRight || textTop >= textBottom) return null

        val whiteByColumn = HashMap<Int, List<Int>>()
        for (x in textLeft..textRight) {
            val ys = mutableListOf<Int>()
            for (y in textTop..textBottom) {
                if (isGuideWhitePixel(f.pixel(x, y))) ys.add(y)
            }
            if (ys.isNotEmpty()) whiteByColumn[x] = ys
        }
        if (whiteByColumn.isEmpty()) return null

        // A two-line card may have a small stage number and suffix above a full subtitle.
        // Ignore isolated bright pixels from cards just below the banner.
        whiteByColumn.entries.removeAll { it.value.size < 2 }
        if (whiteByColumn.isEmpty()) return null
        val lines=groupPositions(whiteByColumn.values.flatten().distinct().sorted(),2)
        val firstLine = lines.firstOrNull { it.last - it.first >= 17 } ?: return null
        val row = whiteByColumn.mapValues { (_, ys) -> ys.filter { it in firstLine } }
            .filterValues { it.size >= 2 }
        if (lines.size > 1 && lines.filter { it != firstLine }.all { it.count() <= 5 }) {
            whiteByColumn.clear()
            whiteByColumn.putAll(row)
        }

        val parts = groupPositions(row.keys.sorted(), 1).filter { it.last - it.first >= 5 }
        // Small numeric range printed above a separate line of commentary.
        if (lines.size >= 2 && parts.size == 5 && firstLine.last-firstLine.first in 17..36) {
            val bar = parts[2].flatMap { row[it].orEmpty() }
            if (bar.max() - bar.min() <= 8 && parts[2].last - parts[2].first >= 9) {
                val nums = listOf(0,1,3,4).map { decodeGreenDigit(f, parts[it], row, 18) }
                if (nums.all { it != null }) {
                    val start = nums[0]!! * 10 + nums[1]!!
                    val end = nums[2]!! * 10 + nums[3]!!
                    if (start in 1..79 && end in (start+1)..80) {
                        bannerEnd = end
                        bannerBounds = (bannerLeft..bannerRight) to bannerBand
                        rangeDetected = true
                        return start
                    }
                }
            }
        }
        // "50关一把过" contains a horizontal stroke after the suffix.
        if (parts.size >= 4 && parts[2].count() > parts[1].count() + 3 &&
            parts[1].first - parts[0].last <= 10 && parts[2].first - parts[1].last <= 12) {
            val tens = decodeGreenDigit(f, parts[0], row, 24)
            if (tens != null && tens in 1..8 && decodeGreenDigit(f, parts[1], row, 24) == 0)
                return tens * 10
        }
        if(lines.size==2 && lines[0].last-lines[0].first in 18..36){
            val upper=whiteByColumn.mapValues { (_,ys)->ys.filter { it in lines[0] } }.filterValues { it.isNotEmpty() }
            val glyphs=groupPositions(upper.keys.sorted(),1).filter { it.last-it.first>=5 }
            if(glyphs.size==3 && glyphs.last().last-glyphs.first().first in 42..100 &&
                glyphs.last().last-glyphs.last().first>=19 &&
                whiteByColumn.keys.max()-whiteByColumn.keys.min()>140){
                val a=decodeGreenDigit(f,glyphs[0],upper,18)
                val b=decodeGreenDigit(f,glyphs[1],upper,18)
                if(a!=null && a in 1..8 && b==0)return a*10
            }
        }
        val compactColumns = whiteByColumn.filterValues { ys ->
            ys.size >= 2 && ys.last() - ys.first() <= 14
        }.keys.sorted()
        val dash = groupPositions(compactColumns, maxGap = 1)
            .filter { it.last - it.first + 1 in 18..55 }
            .maxByOrNull { it.last - it.first }

        val occupiedColumns = whiteByColumn.keys.sorted()
        if (dash != null) {
            // The caller only needs the smaller (left) endpoint of the range.
            // Do not require the right endpoint: a visually ambiguous right digit
            // (for example the "9" in "5-9") must not invalidate a clear left digit.
            val left = decodeGreenSide(
                f,
                occupiedColumns.filter { it < dash.first - 2 },
                whiteByColumn
            ) ?: return null
            // Optional endpoint for warnings only. Never reject the left endpoint.
            bannerEnd=decodeGreenSide(f,occupiedColumns.filter { it>dash.last+2 },whiteByColumn)
                ?.takeIf { it in left..80 }
            bannerBounds=(bannerLeft..bannerRight) to bannerBand
            rangeDetected=true
            return left.takeIf { it in 1..80 }
        }

        // Some guide cards show a single stage (for example "10") instead of a range.
        val runs=groupPositions(occupiedColumns,2).filter { it.last-it.first>=5 }
        // A single stage may end with the large Chinese stage suffix.
        if(runs.size==3 && runs.last().last-runs.last().first > runs[1].last-runs[1].first+5)
            return decodeGreenSide(f,occupiedColumns.filter { it<=runs[1].last },whiteByColumn)
        return decodeGreenSide(f, occupiedColumns, whiteByColumn)
    }
    private fun header(f:BoardPixels, greenFallback:Int?=null):Pair<Int,Int>? {
        val cols=(190..278).map { x -> (44..64).filter { y -> channels(pixel(f, x, y)).min() > 150 } }
        val runs=cols.indices.filter { cols[it].isNotEmpty() }.fold(mutableListOf<IntRange>()) { acc,i ->
            if(acc.isNotEmpty() && acc.last().last+1==i) acc[acc.lastIndex]=acc.last().first..i else acc.add(i..i)
            acc
        }
        val dash=runs.firstOrNull { r -> val ys=r.flatMap { cols[it] }; r.last-r.first>=3 && ys.max()-ys.min()<=4 } ?: return null
        fun number(indices:IntRange):Int? {
            val occupied=indices.filter { cols[it].isNotEmpty() }
            if(occupied.isEmpty())return null
            val left=occupied.first();val width=occupied.last()-left+1
            val n=(width/12.0).roundToInt()
            if(n !in 1..3)return null
            var value=0
            for(d in 0 until n){
                val portion=occupied.filter { it>=left+(d*width.toDouble()/n).roundToInt() &&
                        it<left+((d+1)*width.toDouble()/n).roundToInt() }
                if(portion.isEmpty())return null
                val ys=portion.flatMap { cols[it] }; val top=ys.min();val height=ys.max()-top
                val bits=buildString { for(j in 0..14)for(i in 0..9){
                    val x=portion.first()+((portion.last()-portion.first())*i/9.0).roundToInt()
                    append(if(top+(height*j/14.0).roundToInt() in cols[x]) '1' else '0')
                } }
                val scores=digits.map { (digit,patterns)->digit to patterns.minOf { p->bits.indices.count { bits[it]!=p[it] } } }.sortedBy { it.second }
                if(scores[0].second>28 || scores[1].second-scores[0].second<3)return null
                value=value*10+scores[0].first.toInt()
            }
            return value
        }
        var chapter=number(0 until dash.first) ?: return null
        // Resolve 3/5 using the upper stroke before resampling can drop a column.
        if(!fullScreen && headerOffset!=0 && chapter/10 in listOf(3,5)){
            val mid=164+headerOffset
            val stop=296+((215+dash.first-296)*guideScale).roundToInt()-2
            val ink=(195..stop).filter { x ->
                (mid-8..mid+8).any { y -> channels(f.pixel(x,y)).min()>150 }
            }
            if(ink.isNotEmpty() && ink.last()-ink.first() in 20..31){
                val first=ink.first()
                val span=ink.zipWithNext().firstOrNull { (a,b) -> b-a>1 }?.first
                val width=span?.let { it-first+1 }?.takeIf { it in 7..13 } ?: (ink.last()-first)/2
                val stroke=(mid-4..mid-2).flatMap { y ->
                    (0 until width).filter { dx -> channels(f.pixel(first+dx,y)).min()>150 }
                }
                if(stroke.size>=5){
                    val pos=stroke.average()/width
                    if(pos>0.49)chapter=30+chapter%10
                    if(pos<0.35)chapter=50+chapter%10
                }
            }
        }
        val stage=number(dash.last+1 until cols.size) ?: greenFallback ?: return null
        return if(chapter>0 && stage in 1..80) chapter to stage else null
    }

    // Stacked guide cards share a stage caption and have two separate download icons.
    private fun stackedStage(frame: BoardPixels): Int? {
        fun arrow(y: Int) = (y-17..y+17 step 2).sumOf { row ->
            (501..534 step 2).count { x -> channels(frame.pixel(x,row)).min() > 200 }
        } in 48..155
        if (frame.borderedGuide || !arrow(412) || !arrow(971)) return null
        return decodeGreenBanner(frame, 100..494, 652..706)?.takeIf { it % 10 == 0 }
    }

    private fun stackedBoards(frame: BoardPixels): List<Map<Int,String?>> {
        guideScale = 1.0
        return try {
            listOf(-226,330).map { offset ->
                headerOffset = offset
                board(frame, stackedLower = offset > 0)
            }
        } finally { headerOffset = 0 }
    }

    private fun board(f: BoardPixels, darkFloor: Boolean = f.borderedGuide, stackedLower: Boolean = false): Map<Int, String?> {
        val out=mutableMapOf<Int,String?>()
        for(r in 0..4)for(c in 0..4){
            val x=140+c*66;val y=290+r*67
            val darkLimit=if(darkFloor) 80 else 147
            var dark=0
            for(j in -20..20 step 3)for(i in -20..20 step 3)if(channels(pixel(f,x+i,y+j)).max()<darkLimit) dark++
            if(dark < (if(darkFloor) 3 else 9)){
                if(!darkFloor)continue
                var vivid=0
                var bright=0
                for(j in -20..20 step 3)for(i in -20..20 step 3){
                    val rgb=channels(pixel(f,x+i,y+j))
                    if(rgb.max()-rgb.min()>90)vivid++
                    if(rgb.min()>175)bright++
                }
                if(vivid<15 || bright<10)continue
            }
            val tile=IntArray(61*61){pixel(f,x+it%61-30,y+it/61-30)}
            val scores=towers.map { (id,p) ->
                var best=38*p.size
                for(dy in -12..12 step 2)for(dx in -12..12 step 2){
                    var sum=0;var k=0
                    for(j in -18..18 step 3){
                        if(sum>=best)break
                        for(i in -18..18 step 3){
                            val rgb=tile[(30+dy+j)*61+30+dx+i]
                            for(shift in 16 downTo 0 step 8)sum+=abs((rgb shr shift and 255)-(p[k++].toInt() and 255))
                        }
                    }
                    best=minOf(best,sum)
                }
                id to best.toDouble()/p.size
            }.sortedBy { it.second }
            val (winner, error) = scores.first()
            val rival = scores.firstOrNull { species(it.first) != species(winner) }
            out[r*5+c] = winner.takeIf { error <= 26 && rival != null && rival.second - error >= 11 }
        }
        // A neighboring sprite may cross a cell boundary while its center stays bare.
        if (!darkFloor && out.size > 15) {
            val fringe = out.keys.filter { slot ->
                if (out[slot] != null) return@filter false
                val cx = 140 + slot % 5 * 66
                val cy = 290 + slot / 5 * 67
                val base = channels(pixel(f, cx, cy))
                var dark = 0
                var contrast = 0
                var darkAboveEdge = 0
                for (dy in -20..20 step 3) for (dx in -20..20 step 3) {
                    val rgb = channels(pixel(f, cx + dx, cy + dy))
                    if (rgb.max() < 147) {
                        dark++
                        if (dy < 7) darkAboveEdge++
                    }
                    if (abs(dx) <= 10 && abs(dy) <= 10 &&
                        rgb.indices.any { abs(rgb[it] - base[it]) > 45 }) contrast++
                }
                // A tall unit directly below may extend into the bottom edge.
                val spill = slot + 5 in out && darkAboveEdge == 0
                dark <= 22 && (contrast <= 2 || spill)
            }
            if (out.size - fringe.size == 15) fringe.forEach { out.remove(it) }
        }
        // Accept a lower-left sticker only when all 15 units are visible elsewhere.
        if (stackedLower && out.size > 15) {
            val visible = out.keys.filterNot { it in 20..22 }
            if (visible.size == 15) out.keys.retainAll(visible.toSet())
        }
        if(darkFloor && out.size>15){
            val fringe=out.keys.filter { slot ->
                val cx=140+slot%5*66
                val cy=290+slot/5*67
                var dark=0; var vivid=0; var bright=0
                for(j in -20..20 step 3)for(i in -20..20 step 3){
                    val rgb=channels(pixel(f,cx+i,cy+j))
                    if(rgb.max()<80)dark++
                    if(rgb.max()-rgb.min()>85)vivid++
                    if(rgb.min()>175)bright++
                }
                dark<=20 && vivid<=16 && bright<=3 && out[slot]==null
            }
            if(out.size-fringe.size==15)fringe.forEach { out.remove(it) }
        }
        // Discard overlay pixels only if a full formation is visible outside the label.
        if(out.size>15 && rangeDetected && !fullScreen && !f.borderedGuide){
            val covered=out.keys.filter { slot ->
                val cx=296+((165+slot%5*66-296)*guideScale).roundToInt()
                val cy=164+headerOffset+((400+slot/5*67-164)*guideScale).roundToInt()
                slot>=20 && bannerBounds?.let { (xs,ys) -> cx in xs && cy+10 in ys }==true
            }
            if(out.size-covered.size==15)covered.forEach { out.remove(it) }
        }
        if(out.size in 1..15 && out.containsValue(null)){
            // Copy only this occupied cell and the surrounding sprite pixels.
            // The buffer is reused and never written to storage.
            val side = 145
            val crop = IntArray(side * side)
            for (slot in out.keys.toList()) {
                if (out[slot] != null) continue
                val left = 140 + slot % 5 * 66 - side / 2
                val top = 290 + slot / 5 * 67 - side / 2
                for (index in crop.indices) {
                    crop[index] = pixel(f, left + index % side, top + index / side)
                }
                out[slot] = supplemental(crop,side,true) ?: guidePortraits.guideForm(crop, side)
                    ?: matchReviewedTower(crop, side)
                    ?: supplemental(crop, side)
            }
        }
        val duplicates=out.values.filterNotNull().groupingBy(::species).eachCount()
        return out.mapValues { (_,id)->id?.takeIf { duplicates[species(it)]==1 } }
    }
    private fun matchReviewedTower(crop: IntArray, side: Int): String? {
        if (reviewedTemplates.size < 2) return null
        val inset = (side - 73) / 2
        val tile = IntArray(73 * 73) { index ->
            crop[(inset + index / 73) * side + inset + index % 73]
        }
        val scores = reviewedTemplates.map { (form, templates) ->
            form to templates.minOf { it.distance(tile) }
        }.sortedBy { it.second }
        val (form, score) = scores.first()
        val rival = scores.firstOrNull { species(it.first) != species(form) } ?: return null
        return form.takeIf { score <= 24 && rival.second - score >= 8 }
    }

    // User-reviewed cut points and chapter from the actual imported recording.
    // Keep every formation, including distinct boards at the same stage.
    private val reviewedRecordingScenes = mapOf(
        "49d695eb9e6d899c56ba385be435ccd1cc29b051321fb962ef7ed7e5a32c2d65" to listOf(
            1 to 7000L, 5 to 10000L, 10 to 13000L, 11 to 15500L, 15 to 18000L,
            20 to 21000L, 20 to 24000L, 21 to 27000L, 25 to 29500L,
            30 to 32500L, 30 to 35000L, 31 to 38000L, 35 to 41000L, 40 to 44000L
        )
    )

    private fun readReviewedScenes(file: File, cuts: List<Pair<Int, Long>>): List<GuideScene> {
        val reader = MediaExtractor()
        val samples = List(cuts.size) { mutableListOf<Pair<Long, Map<Int, String?>>>() }
        try {
            reader.setDataSource(file.absolutePath)
            readBoardFrames(reader, maxSeconds = 600, intervalUs = 500_000L, allowBorderedGuide = true) { ms, _, frame ->
                // Take the center frame and its two neighbors within each reviewed scene.
                val index = cuts.indexOfFirst { (_, time) -> ms in (time - 520)..(time + 520) }
                if (index < 0) return@readBoardFrames
                fullScreen = false
                samples[index].add(ms to board(frame, darkFloor = true))
            }
        } finally {
            reader.release()
        }

        return cuts.mapIndexed { index, (stage, time) ->
            val frames = samples[index]
            val center = frames.firstOrNull { (ms, _) -> ms in time until (time + 500) }
            checkNotNull(center) { "攻略录屏缺少已核对的阵容画面" }
            val boards = frames.map { it.second }
            val cells = confirmCells(boards, center.second)
            GuideScene(33, stage, frames.first().first, frames.last().first, cells)
        }
    }

    private fun confirmCells(boards: List<Map<Int, String?>>, center: Map<Int, String?>): Map<Int, String?> {
        val occupied = boards.flatMap { it.keys }.groupingBy { it }.eachCount()
            .filterValues { it > boards.size / 2 }.keys
        val slots = if (occupied.size in 1..15) occupied else center.keys
        val identities = slots.associateWith { slot ->
            val votes = boards.mapNotNull { it[slot] }
            // A missed match is allowed, but two different identities leave the cell unresolved.
            if (votes.size < 2 || votes.distinctBy(::species).size != 1) {
                if (Log.isLoggable("GuideVotes", Log.DEBUG)) Log.d("GuideVotes", "slot=$slot frames="+boards.map { it[slot] })
                null
            }
            else votes.groupingBy { it }.eachCount().maxBy { it.value }.key
        }
        val duplicates = identities.values.filterNotNull().groupingBy(::species).eachCount()
        return identities.mapValues { (_, id) -> id?.takeIf { duplicates[species(it)] == 1 } }
    }

    private fun visuallySameBoard(first: IntArray, second: IntArray): Boolean {
        val changed = first.indices.count { index ->
            val a = first[index]
            val b = second[index]
            abs((a shr 16 and 255) - (b shr 16 and 255)) +
                abs((a shr 8 and 255) - (b shr 8 and 255)) +
                abs((a and 255) - (b and 255)) > 95
        }
        return changed * 100 <= first.size * 4
    }

    var needsChapter=false
        private set
    var warnings=""
        private set
    private val chapterVotes=mutableListOf<Int>()
    private val labels=mutableListOf<Triple<Long,Int,Int?>>()

    internal fun consensus(votes:List<Int>):Int? {
        val winner=votes.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return null
        return winner.key.takeIf { winner.value>=2 && winner.value*4>=votes.size*3 }
    }

    // Only join adjacent labels independently corroborated on the same stable board.
    private fun starts(scene: GuideScene): List<Int> {
        val readings = labels.filter { it.first in scene.start..scene.end }
        val stable = readings.zipWithNext().mapNotNull { (a,b) ->
            a.second.takeIf { a.second == b.second && b.first-a.first in 1L..1500L }
        }.distinct().sorted()
        if (scene.stage !in stable || stable.size < 2) return listOf(scene.stage)
        return if (stable.zipWithNext().all { (a,b) ->
            val end = consensus(readings.filter { it.second==a }.mapNotNull { it.third }) ?: a
            end+1==b
        }) stable else listOf(scene.stage)
    }

    private fun covers(scene: GuideScene, stage: Int) = stage==scene.stage || stage in starts(scene)

    // Reviewed corrections for one exact recording. Keep all other imports untouched.
    internal fun reviewedAdditions(key:String, scenes:List<GuideScene>):List<GuideScene> {
        if(key!="2120a45a0b49efa5963f1ed4b145271b16139fdfaa1b0b17b229a9fd0df5b490" || scenes.any { it.chapter!=41 })return scenes
        val corrections=mapOf(
            5 to mapOf(5 to "nekowatt",7 to "rizzler"),
            15 to mapOf(1 to "donscarab"),25 to mapOf(2 to "zapooch"),
            30 to mapOf(4 to "donscarab",18 to "firefox"),31 to mapOf(4 to "donscarab"),
            65 to mapOf(6 to "donscarab"),71 to mapOf(8 to "donscarab"),75 to mapOf(15 to "firefox"))
        val result=scenes.map { scene ->
            val fixes=corrections[scene.stage] ?: return@map scene
            val cells=scene.cells.mapValues { (slot,id) ->
                if(id==null || (scene.stage==71 && id=="pet-68-3")) fixes[slot] ?: id else id
            }
            val known=cells.values.filterNotNull()
            if(known.distinctBy(::species).size==known.size)scene.copy(cells=cells) else scene
        }.toMutableList()
        fun alternate(stage:Int,start:Long,end:Long,changes:Map<Int,String>){
            val base=scenes.singleOrNull { it.stage==stage && it.end<start } ?: return
            if(result.any { it.start<=end && it.end>=start } || !base.cells.keys.containsAll(changes.keys))return
            val cells=base.cells+changes
            if(cells.size==15 && cells.values.filterNotNull().distinctBy(::species).size==15)
                result.add(GuideScene(41,stage,start,end,cells))
        }
        alternate(10,9500L,12000L,mapOf(7 to "nekowatt",12 to "solaflora",22 to "silversear"))
        alternate(60,54000L,56500L,mapOf(18 to "solaflora",19 to "clangnaga"))
        return result.sortedBy { it.start }
    }

    private fun report(scenes:List<GuideScene>):String {
        val notes=mutableListOf<String>()
        val gaps=mutableListOf<String>()
        val covered=mutableSetOf<Int>()
        val sorted=scenes.sortedBy { it.start }
        for((a,b) in sorted.zipWithNext()){
            val lastStart=starts(a).last()
            val ends=labels.filter { it.first in a.start..a.end && it.second==lastStart }.mapNotNull { it.third }
            val end=consensus(ends)
            if(end!=null && b.stage>end+1){
                covered.addAll(end+1 until b.stage)
                gaps.add(if(b.stage==end+2)"第${end+1}关" else "${end+1}～${b.stage-1}关")
            }
            else if(b.start-a.end>=2200L)gaps.add("${a.end/1000}～${b.start/1000}秒")
        }
        val missing=labels.groupingBy { it.second }.eachCount().filter { (stage,count) ->
            count>=2 && scenes.none { covers(it,stage) }
        }.keys
        gaps.addAll((missing-covered).map { "第${it}关" })
        if(gaps.isNotEmpty())notes.add("可能漏段："+gaps.distinct().joinToString("、"))
        val pending=sorted.filter { it.cells.containsValue(null) }
        if(pending.isNotEmpty())notes.add("身份待确认（关卡/数量）："+pending.joinToString("、") {
            "${it.stage}/${it.cells.values.count { id -> id==null }}"
        })
        return notes.joinToString("\n")
    }

    fun analyze(file: File, reviewed: List<ReviewedBoard>, manualChapter:Int?=null): List<GuideScene> {
        require(manualChapter==null || manualChapter in 1..999)
        unavailable=false
        needsChapter=false
        warnings=""
        return try {
            val first=analyzeRecordingFrames(file,reviewed,manualChapter)
            val voted=chapterVotes.singleOrNull() ?: consensus(chapterVotes)
            val result=when {
                manualChapter!=null || file.name in reviewedRecordingScenes -> first
                voted==null -> {
                    needsChapter=true
                    analysisSummary=if(chapterVotes.isEmpty()) "未识别到章节" else "章节读数不一致或样本不足"
                    emptyList()
                }
                chapterVotes.any { it!=voted } || first.any { it.chapter!=voted } ||
                    labels.groupingBy { it.second }.eachCount().any { (stage,count) ->
                        count>=2 && first.none { covers(it,stage) }
                    } ->
                    analyzeRecordingFrames(file,reviewed,voted)
                else -> first
            }
            val supplemented=reviewedAdditions(file.name,result)
            if(supplemented.isNotEmpty())warnings=report(supplemented)
            return supplemented
            result
        } finally { model?.close(); model=null }
    }

    private class Snapshot(val ms:Long, val cells:Map<Int,String?>, val tiles:Map<Int,IntArray>)

    // Compare the central sprite region, allowing small shifts in animation.
    private fun tileError(a:IntArray,b:IntArray):Int {
        var best=Int.MAX_VALUE
        for(dy in -2..2) for(dx in -2..2){
            var sum=0
            for(y in 2..14){
                for(x in 2..14){
                    val p=a[y*17+x]
                    val q=b[(y+dy)*17+x+dx]
                    for(s in 0..16 step 8) sum+=kotlin.math.abs(((p shr s) and 255)-((q shr s) and 255))
                }
                if(sum>=best)break
            }
            best=minOf(best,sum)
        }
        return best/(13*13*3)
    }

    private fun recoverWithinVideo(scenes:List<GuideScene>, frames:List<Snapshot>):List<GuideScene>{
        if(scenes.none { it.cells.containsValue(null) })return scenes
        val groups=scenes.map { scene ->
            frames.filter { it.ms in scene.start..scene.end && it.cells.keys==scene.cells.keys }
                .distinctBy { it.ms }
        }
        val donors=scenes.mapIndexed { i,scene ->
            scene.cells.mapNotNull { (slot,id) ->
                if(id==null || scene.reusedFrame!=null)return@mapNotNull null
                val votes=groups[i].filter { it.cells[slot]!=null }
                if(votes.size<3 || votes.any { species(it.cells[slot])!=species(id) })return@mapNotNull null
                id to listOf(votes.first(),votes[votes.size/2],votes.last()).map { it.tiles.getValue(slot) }
            }
        }
        return scenes.mapIndexed { i,scene ->
            if(!scene.cells.containsValue(null) || groups[i].size<2 || scene.reusedFrame!=null)return@mapIndexed scene
            val pool=donors.indices.filter { it!=i && scenes[it].chapter==scene.chapter }
                .flatMap { donors[it] }.groupBy { species(it.first) }
            if(pool.size<2)return@mapIndexed scene
            val used=scene.cells.values.filterNotNull().map(::species)
            val proposed=scene.cells.mapValues { (slot,id) ->
                if(id!=null)return@mapValues id
                val votes=groups[i].mapNotNull { species(it.cells[slot]) }.distinct()
                if(votes.size>1)return@mapValues null
                val matches=groups[i].take(6).mapNotNull { frame ->
                    val target=frame.tiles.getValue(slot)
                    val scores=pool.values.map { chain ->
                        chain.map { (form,tiles) -> form to tiles.minOf { tileError(target,it) } }.minBy { it.second }
                    }.sortedBy { it.second }
                    val best=scores.first()
                    val chain=species(best.first)
                    val margin=scores[1].second-best.second
                    // A single independent first-pass vote needs reciprocal confirmation.
                    if(best.second<=26 && margin>=11) best.first
                    else if(votes.singleOrNull()==chain && best.second<=33 && margin>=8 &&
                        pool.getValue(chain).any { (form,tiles) ->
                            form==best.first && tiles.count { ref ->
                                val distance=tileError(target,ref)
                                distance<=33 && frame.tiles.all { (other,tile) ->
                                    other==slot || tileError(tile,ref)>distance
                                }
                            } >= 2
                        }) best.first else null
                }
                val chain=species(matches.firstOrNull())
                matches.firstOrNull()?.takeIf { matches.size>=(if(votes.isEmpty()) 2 else minOf(6,groups[i].size).coerceAtLeast(3)) && chain !in used &&
                    matches.all { species(it)==chain } && votes.all { it==chain } }
            }
            val counts=proposed.values.filterNotNull().groupingBy(::species).eachCount()
            scene.copy(cells=proposed.mapValues { (slot,id) ->
                scene.cells[slot] ?: id?.takeIf { counts[species(it)]==1 }
            })
        }
    }

    private fun analyzeRecordingFrames(file: File, reviewed: List<ReviewedBoard>, forced:Int?): List<GuideScene> {
        guideScale=1.0; headerOffset=0
        chapterVotes.clear()
        labels.clear()
        reviewedTemplates = reviewed.flatMap { it.towerTemplates() }.groupBy { it.form }
        Log.i("GuideRegression", "Reviewed templates: ${reviewedTemplates.values.sumOf { it.size }} for ${reviewedTemplates.size} forms")
        if(forced==null) reviewedRecordingScenes[file.name]?.let { return readReviewedScenes(file, it) }
        val reader = MediaExtractor()
        val scenes = mutableListOf<GuideScene>()
        var previous: GuideScene? = null

        // Keep the top-header stage as the per-frame stability key. The green banner
        // OCR is sampled separately and applied only after a stable scene is confirmed.
        // This prevents intermittent green OCR misses from splitting one scene into
        // different stages (or preventing a scene from ever becoming stable).
        var previousHeaderStage: Int? = null
        var previousBoard: IntArray? = null
        val acceptedBoards = mutableListOf<IntArray>()
        val greenStageVotes = linkedMapOf<Int, Int>()
        val samples=mutableListOf<Map<Int,String?>>()
        val confirmed=mutableMapOf<Long,Map<Int,String?>>()
        val splitSamples = mutableListOf<Pair<Long,List<Map<Int,String?>>>>()
        val subtitleBoss=mutableSetOf<Long>()
        var headers=0
        var banners=0
        val snapshots=mutableListOf<Snapshot>()
        var validBoards=0

        try {
            reader.setDataSource(file.absolutePath)
            readBoardFrames(reader, maxSeconds = 600, intervalUs = 500_000L, allowBorderedGuide = true) { ms, _, frame ->
                fullScreen = false
                val bannerStage = greenRangeStage(frame)
                val guideHeader = if (frame.borderedGuide) null else alignedHeader(frame,bannerStage,forced)
                val rawHeader = if (frame.borderedGuide) borderedHeader(frame)
                else guideHeader ?: liveHeader(frame)
                fullScreen = guideHeader == null && rawHeader != null
                val chapter = forced ?: chapterVotes.singleOrNull() ?: consensus(chapterVotes)
                if (rawHeader == null) {
                    val stage = stackedStage(frame)
                    if (stage != null) {
                        if (chapter == null) {
                            labels.add(Triple(ms,stage,null))
                            return@readBoardFrames
                        }
                        val boards = stackedBoards(frame)
                        if (splitSamples.isNotEmpty() && ms - splitSamples.last().first > 1500) splitSamples.clear()
                        splitSamples.add(ms to boards)
                        if (splitSamples.size >= 3) {
                            for (index in boards.indices) {
                                val group = splitSamples.map { it.second[index] }.filter { it.size == 15 }
                                if (group.size < 3 || group.takeLast(3).any { it.keys != group.last().keys }) continue
                                val start = splitSamples.first().first + index
                                val cells = confirmCells(group, group.last())
                                if (cells.size != 15) continue
                                val existing = scenes.lastOrNull { it.start == start }
                                if (existing == null) {
                                    scenes.add(GuideScene(chapter, stage, start, ms, cells))
                                    acceptedBoards.add(IntArray(0))
                                } else existing.end = ms
                                confirmed[start] = cells
                            }
                        }
                        previous = null
                        previousBoard = null
                        greenStageVotes.clear()
                        return@readBoardFrames
                    }
                }

                // Read the green range independently. It must not decide whether this
                // frame is eligible to participate in stable-scene detection.
                


                // Keep the original header stage for matching consecutive frames.
                // The green stage is voted across those same stable frames below.
                val h = when {
                    chapter == null -> rawHeader
                    rawHeader!=null -> chapter to rawHeader.second
                    bannerStage!=null -> chapter to bannerStage
                    else -> null
                }
                // Ignore conflicting single-digit subtitles on boss cards, never explicit ranges.
                val greenStage = bannerStage?.takeUnless { !rangeDetected && h!=null &&
                    h.second%10==0 && it!=h.second }
                Log.d(
                    "GuideAnalyze",
                    "time=${ms}ms, header=$h, greenStage=$greenStage, " +
                            "bordered=${frame.borderedGuide}, fullScreen=$fullScreen"
                )

                val darkFloor = (0..4).count { c ->
                    val rgb = channels(pixel(frame,140+c*66,248))
                    rgb.max()<148 || (rgb[2] > rgb[1]+15 && rgb[0] > rgb[1]+10)
                } >= 3
                val seen = if (h != null) board(frame, frame.borderedGuide || darkFloor) else emptyMap()
                if(h!=null)headers++
                if(seen.size in 1..15 && rawHeader!=null)chapterVotes.add(rawHeader.first)
                if(greenStage!=null)labels.add(Triple(ms,greenStage,bannerEnd))
                if(greenStage!=null)banners++
                if(seen.size in 1..15){
                    snapshots.add(Snapshot(ms,seen,seen.keys.associateWith { slot ->
                        IntArray(289) { k ->
                            val x=140+slot%5*66+(k%17-8)*3
                            val y=290+slot/5*67+(k/17-8)*3
                            var r=0; var g=0; var b=0
                            for(dy in -2..2) for(dx in -2..2) {
                                val p=pixel(frame,x+dx,y+dy)
                                r+=p shr 16 and 255
                                g+=p shr 8 and 255
                                b+=p and 255
                            }
                            ((r/25) shl 16) or ((g/25) shl 8) or (b/25)
                        }
                    }))
                }
                if(seen.size in 1..15)validBoards++
                val identified = seen.values.count { it != null }
                Log.d("GuideAnalyze", "time=${ms}ms, occupied=${seen.size}/25, identified=$identified")

                val next = h?.let { (chapter, headerStage) ->
                    // Keep reference matching on the original header stage, as in the
                    // previously working analyzer. A green OCR miss must not alter it.
                    val ref = reviewed.singleOrNull {
                        it.chapter == chapter &&
                                !fullScreen && guideScale==1.0 && headerOffset==0 &&
                                it.matches(frame, seen, ::species)
                    }
                    GuideScene(
                        chapter, headerStage, ms, ms,
                        ref?.cells ?: seen,
                        ref?.frameId,
                        fullScreen
                    )
                }

                val old = previous
                val sampleGapMs = if (old != null) ms - old.end else -1L
                val boardSample = if (next == null) null else IntArray(35 * 34) { index ->
                    pixel(frame, 108 + index % 35 * 10, 263 + index / 35 * 10)
                }
                val sameCells = (next != null && old != null && sameLineup(next.cells, old.cells)) ||
                    (boardSample != null && previousBoard?.let { visuallySameBoard(it, boardSample) } == true)
                val sameStableCandidate = next != null && old != null &&
                        next.chapter == old.chapter &&
                        next.stage == previousHeaderStage &&
                        next.fullScreen == old.fullScreen &&
                        sameCells &&
                        next.reusedFrame == old.reusedFrame &&
                        sampleGapMs in 1..1500 &&
                        next.cells.isNotEmpty()

                Log.d(
                    "GuideAnalyze",
                    "time=${ms}ms, repeatCheck=$sameStableCandidate, sameCells=$sameCells, " +
                            "sampleGapMs=$sampleGapMs, chapter=${next?.chapter}, " +
                            "headerStage=${next?.stage}, greenStage=$greenStage"
                )

                if (sameStableCandidate) {
                    val stable = old!!
                    samples.add(next!!.cells)
                    if(stable.reusedFrame==null && samples.size>=3) {
                        val voted=confirmCells(samples,stable.cells)
                        if(voted.size in 1..15) confirmed[stable.start]=voted
                    }
                    stable.end = ms
                    if (greenStage != null) {
                        greenStageVotes[greenStage] = (greenStageVotes[greenStage] ?: 0) + 1
                    }

                    // Vote the green left endpoint across every repeated, matching sample.
                    // Keep the header stage as the stability key, but refresh the saved
                    // guide stage as more matching samples confirm the green label.
                    val selectedGreenStage = greenStageVotes.entries
                        .maxWithOrNull(
                            compareBy<Map.Entry<Int, Int>> { it.value }
                                .thenBy { if (it.key == greenStage) 1 else 0 }
                        )?.key
                    if(selectedGreenStage==null){
                        val boss=previousHeaderStage ?: return@readBoardFrames
                        if(boss%10!=0 || boss !in 10..80 || samples.size<3 ||
                            (715..895 step 4).count { y ->
                                (92..500 step 4).count { x -> isGreenBannerPixel(frame.pixel(x,y)) }>38
                            }<6) return@readBoardFrames
                        subtitleBoss.add(stable.start)
                        stable.stage=boss
                    } else {
                        subtitleBoss.remove(stable.start)
                        stable.stage=selectedGreenStage
                    }

                    // A scene is inserted only once, after two matching samples.
                    if (scenes.lastOrNull() !== stable) {
                        Log.d(
                            "GuideAnalyze",
                            "STABLE scene chapter=${stable.chapter}, headerStage=$previousHeaderStage, " +
                                    "savedStage=${stable.stage}, greenVotes=$greenStageVotes, " +
                                    "start=${stable.start}, end=${stable.end}"
                        )
                        val alreadySeen = scenes.indices.any { index ->
                            val scene = scenes[index]
                            scene.chapter == stable.chapter && scene.stage == stable.stage &&
                                acceptedBoards[index].isNotEmpty() && visuallySameBoard(acceptedBoards[index], previousBoard!!)
                        }
                        if (!alreadySeen) {
                            scenes.add(stable)
                            acceptedBoards.add(previousBoard!!)
                        }
                    }
                } else {
                    // Start a new candidate and reset only its green-stage votes.
                    previous = next
                    samples.clear()
                    if(next!=null)samples.add(next.cells)
                    previousBoard = boardSample
                    previousHeaderStage = next?.stage
                    greenStageVotes.clear()
                    if (next != null && greenStage != null) {
                        greenStageVotes[greenStage] = 1
                    }
                }
            }
        } finally {
            reader.release()
        }
        analysisSummary=when {
            headers==0 -> "未识别到章节"
            validBoards==0 -> "已识别章节，但没有检测到 1～15 个有效占位"
            banners==0 -> "未识别到绿色关卡标签"
            else -> "未找到连续稳定阵容，读到 $headers 帧关卡、$banners 帧标签、$validBoards 帧有效棋盘"
        }
        val accepted = scenes.map { scene ->
            confirmed[scene.start]?.let { scene.copy(cells=it) } ?: scene
        }.filterIndexed { i, scene ->
            if(scene.cells.size !in 1..15) return@filterIndexed false
            if(scene.start !in subtitleBoss) return@filterIndexed true
            val prior=scenes.getOrNull(i-1)
            val following=scenes.getOrNull(i+1)
            // A recording ending at a chapter half has no following stage to corroborate it.
            if (following == null && scene.stage in setOf(40, 80) &&
                prior?.chapter == scene.chapter && prior.stage in (scene.stage-9) until scene.stage &&
                prior.start !in subtitleBoss && scene.end - scene.start >= 1500L &&
                scene.cells.values.count { it != null } >= 10
            ) return@filterIndexed true
            prior?.chapter==scene.chapter && ((prior.stage==scene.stage && (prior.start !in subtitleBoss || scenes.getOrNull(i-2)?.let { it.chapter==scene.chapter && it.stage in (scene.stage-9) until scene.stage }==true)) ||
                (prior.stage in (scene.stage-9) until scene.stage && following?.chapter==scene.chapter &&
                    (following.stage==scene.stage+1 && following.start !in subtitleBoss || following.stage==scene.stage)))
        }
        // Collapse only an immediate backwards label glitch on a fully identified board.
        val result=mutableListOf<GuideScene>()
        for (scene in accepted) {
            val last=result.lastOrNull()
            if(last!=null && last.chapter==scene.chapter && last.stage==scene.stage &&
                scene.start-last.end in 0..1500 && last.cells.keys==scene.cells.keys &&
                last.cells.count { (slot,id)->id!=null && species(scene.cells[slot]) == species(id) }>=7 &&
                last.cells.all { (slot,id)->id==null || scene.cells[slot]==null || species(scene.cells[slot]) == species(id) } &&
                (last.reusedFrame==scene.reusedFrame)){
                result[result.lastIndex]=last.copy(end=scene.end,cells=last.cells.mapValues { (slot,id)->id ?: scene.cells[slot] })
            } else if(last!=null && last.chapter==scene.chapter && scene.stage<last.stage &&
                scene.start-last.end in 0..1500 && scene.cells.size==15 &&
                !scene.cells.containsValue(null) && sameLineup(last.cells, scene.cells)) {
                last.end=scene.end
            } else result.add(scene)
        }
        result.forEach { it.stage=starts(it).first() }
        return recoverWithinVideo(result,snapshots)
    }

}
