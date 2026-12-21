package com.tataassistant.app.campaign

import android.graphics.Bitmap
import kotlin.math.abs

internal data class Spot(val x:Int,val y:Int)
internal data class Move(val from:Spot,val to:Spot,val slot:Int,val species:String)
internal data class CardSample(val species: String, val pixels: IntArray, val atRightEdge: Boolean)
internal fun center(slot:Int)=Spot(145+75*(slot%5),448+75*(slot/5))

internal class PushBoard(val target:Map<Int,String>, private val portraits:PushPortraits,
                         private val trayAppearance:TrayAppearance, private val cardSamples:List<CardSample>, private val names:Map<String,String>){
    fun missingNames(slots: Set<Int>): String = target.filterKeys { it !in slots }.values
        .joinToString("、") { names[it] ?: it }
    private val pixels=IntArray(592*1280)

    fun nextCard(frame: Bitmap, missing: Map<Int, String>, cnn:TrayCnn?=null): Move? {
        val cards = recognizedCards(frame)
        val normal=cards.firstNotNullOfOrNull { (spot, species) ->
            val destination = missing.entries.firstOrNull { it.value == species } ?: return@firstNotNullOfOrNull null
            Move(spot, center(destination.key), destination.key, species)
        }
        if(normal!=null || cnn==null)return normal
        for(y in listOf(935,1043))for(x in cardCenters(frame,y)){
            val spot=Spot(x,y)
            if(isCheckedCard(frame,spot) || cards.any { it.first.y==y && abs(it.first.x-x)<36 })continue
            val chain=trayAppearance.review(pixels,spot,cnn) ?: continue
            val slot=missing.entries.firstOrNull { it.value==chain }?.key ?: continue
            android.util.Log.i("TataPush","CNN 复查匹配 $chain 位置 $spot")
            return Move(spot,center(slot),slot,chain)
        }
        return null
    }

    internal fun recognizedCards(frame: Bitmap): List<Pair<Spot,String>> {
        frame.getPixels(pixels, 0, 592, 0, 0, 592, 1280)
        val recognized = mutableListOf<Pair<Spot,String>>()
        for (y in listOf(935, 1043)) {
            // Actual in-game card artwork can differ substantially from a catalog portrait.
            // Search the whole row for calibrated cards, including those between guessed centers.
            val visibleCenters = cardCenters(frame, y)
            val classified = visibleCenters.mapNotNull { x ->
                val spot=Spot(x,y)
                if(isCheckedCard(frame,spot)) null else trayAppearance.identify(pixels,x,y)?.let { spot to it }
            }
            val candidates = cardSamples.flatMap { sample ->
                val range = if (sample.atRightEdge) 523..550 else 36..550
                val threshold = if (sample.atRightEdge) 18 else 22
                range.mapNotNull { x ->
                    val spot = Spot(x, y)
                    val error = (-3..3).minOf { dy -> cardError(sample, x, y + dy, threshold) }
                    if (error <= threshold) Triple(spot, sample.species, error) else null
                }
            }.sortedBy { it.third }
            val row = classified.toMutableList()
            for ((spot, id, error) in candidates) {
                if (row.any { abs(it.first.x - spot.x) < 45 }) continue
                if (candidates.any { it.second!=id && abs(it.first.x-spot.x)<32 && it.third-error<7 }) continue
                row.add(spot to id)
            }
            for (x in visibleCenters) {
                if (row.any { abs(it.first.x-x)<36 }) continue
                val source = Spot(x, y)
                if (isCheckedCard(frame, source)) continue
                val species = portraits.identify(pixels, source, true) ?: continue
                row.add(source to species)
            }
            recognized.addAll(row.sortedBy { it.first.x })
        }
        return recognized.sortedWith(compareBy({ it.first.x / 40 }, { it.first.y }, { it.first.x }))
    }

    private fun cardError(sample: CardSample,x:Int,y:Int,threshold:Int):Int {
        val columns = if (sample.atRightEdge) 7 else 13
        val denominator = 13 * columns * 3
        var sum=0
        for (row in 0..12) for (column in 0 until columns) {
            val reference=sample.pixels[row * 13 + column]
            val pixel=pixels[(y+(row-6)*3)*592+x+(column-6)*3]
            sum+=abs((reference shr 16 and 255)-(pixel shr 16 and 255)) +
                abs((reference shr 8 and 255)-(pixel shr 8 and 255)) +
                abs((reference and 255)-(pixel and 255))
            if(sum>denominator*threshold)return 255
        }
        return sum/denominator
    }

    private fun cardCenters(frame: Bitmap, y: Int): List<Int> {
        val edges = mutableListOf<IntRange>()
        for (x in 10..565) {
            val dark = (y - 32..y + 32 step 4).count { yy ->
                val color = frame.getPixel(x, yy)
                maxOf(color shr 16 and 255, color shr 8 and 255, color and 255) < 62
            }
            if (dark < 13) continue
            val previous = edges.lastOrNull()
            if (previous != null && previous.last == x - 1) {
                edges[edges.lastIndex] = previous.first..x
            } else edges.add(x..x)
        }
        return edges.zipWithNext().mapNotNull { (left, right) ->
            val width = right.first - left.last
            if (width in 74..91) (left.last + right.first) / 2 else null
        }
    }

    fun isCheckedCard(frame: Bitmap, source: Spot): Boolean {
        var green = 0
        var centerGreen = 0
        for (y in source.y - 4..source.y + 26 step 2) for (x in source.x - 17..source.x + 17 step 2) {
            val pixel = frame.getPixel(x, y)
            val red = pixel shr 16 and 255
            val g = pixel shr 8 and 255
            val blue = pixel and 255
            if (g > 135 && g > red + 55 && g > blue + 60) {
                green++
                // The check crosses the center. Leaves below the portrait do not.
                if (y <= source.y + 6) centerGreen++
            }
        }
        return green >= 24 && centerGreen >= 8
    }

    fun cardBrightness(frame: Bitmap, source: Spot): Int {
        var total = 0
        var count = 0
        for (y in source.y - 17..source.y + 17 step 3) for (x in source.x - 18..source.x + 18 step 3) {
            val p = frame.getPixel(x, y)
            total += (p shr 16 and 255) + (p shr 8 and 255) + (p and 255)
            count += 3
        }
        return total / count
    }

    // Sample the clear strip between the enemy panel and the first playable row.
    private fun floorColor(frame: Bitmap): Int {
        val samples = IntArray(45)
        var index = 0
        for (y in 320..360 step 10) for (x in 196..396 step 25) {
            samples[index++] = frame.getPixel(x, y)
        }
        fun median(shift: Int): Int {
            val values = IntArray(samples.size) { (samples[it] shr shift) and 255 }
            values.sort()
            return values[values.size / 2]
        }
        return android.graphics.Color.rgb(median(16), median(8), median(0))
    }

    fun slotInk(frame: Bitmap, slot: Int): Int {
        val point = center(slot)
        val floor = floorColor(frame)
        val red = floor shr 16 and 255
        val green = floor shr 8 and 255
        val blue = floor and 255
        var ink = 0
        // Stay near the center to exclude the shoreline and neighboring sprites.
        for (y in point.y - 8..point.y + 12 step 2) for (x in point.x - 12..point.x + 12 step 2) {
            val pixel = frame.getPixel(x, y)
            val contrast = maxOf(
                abs((pixel shr 16 and 255) - red),
                abs((pixel shr 8 and 255) - green),
                abs((pixel and 255) - blue)
            )
            if (contrast > 48) ink++
        }
        return ink
    }

}

internal fun CampaignStore.loadPushBoard(ch:Int,stage:Int, failures:Map<Map<Int,String>,Int> = emptyMap(), totalFailures:Int=0):PushBoard {
    val start = formationStart(ch,stage) ?: stage
    val guideFrames = guideFramesFor(ch,start)
    val scenes = guideFrames.sortedBy { it[0].toLong() }.map { listOf("",it[0]) } +
        rows("""SELECT id,'' FROM recording_scenes WHERE chapter=? AND stage=?
            ORDER BY id""",ch.toString(),start.toString())
    val forms = rows("SELECT id,species_id,name FROM forms").associateBy { it[0] }
    // Latest confirmed scan record per species. Older or absent records never
    // prevent using another confidently recognized form of the same species.
    val owned = rows("""SELECT f.species_id,f.id,f.name FROM observations o
        JOIN forms f ON f.id=o.form_id WHERE o.status='已匹配'
        ORDER BY o.time_ms DESC,o.id DESC""").distinctBy { it[0] }.associateBy { it[0] }
    val candidates = scenes.mapNotNull { scene ->
        val (id, frame) = scene
        if (frame.isNotEmpty()) {
            val slots = rows("SELECT board_row,board_col,form FROM frame_candidates WHERE frame=?",frame)
            if (slots.size!=15 || slots.any { it[0].toIntOrNull() !in 1..5 || it[1].toIntOrNull() !in 1..5 || it[2] !in forms })
                return@mapNotNull null
            slots.associate { (it[0].toInt()-1)*5+it[1].toInt()-1 to it[2] }
        } else {
            val slots = rows("SELECT slot,form FROM recording_cells WHERE scene=?",id)
            if (slots.size!=15 || slots.any { it[0].toIntOrNull() !in 0..24 || it[1] !in forms }) return@mapNotNull null
            slots.associate { it[0].toInt() to it[1] }
        }
    }
    val options = candidates.associateWith { candidate -> candidate.mapValues { forms.getValue(it.value)[1] } }
        .filterValues { it.size==15 && it.values.toSet().size==15 }.entries.distinctBy { it.value }
    check(options.isNotEmpty()) { "第${ch}章第${stage}关缺少身份明确的完整录屏阵容" }
    if(options.size==1) check(totalFailures<4) { "同一关连续失败 4 次，已停止" }
    val selected=if(options.size==1) options.first() else options.firstOrNull { (failures[it.value] ?: 0)<2 }
    checkNotNull(selected) { "第${ch}章第${stage}关的 ${options.size} 套攻略阵容各失败 2 场，已停止" }
    val guideForms=selected.key
    val cells=selected.value
    val samples = context.assets.open("push-card-samples.json").bufferedReader().use {
        org.json.JSONObject(it.readText().trimStart('\uFEFF'))
    }
    val cards = samples.keys().asSequence().mapNotNull { id ->
        val species = forms[id.substringBefore('#')]?.get(1) ?: return@mapNotNull null
        val values = samples.getJSONArray(id)
        if (values.length()!=169) return@mapNotNull null
        CardSample(species, IntArray(values.length()) { values.getInt(it) }, id.endsWith("#right-edge"))
    }.toList()
    val names = guideForms.values.associate { formId ->
        val form = forms.getValue(formId)
        form[1] to (owned[form[1]]?.get(2) ?: form[2])
    }
    return PushBoard(cells,PushPortraits(this,cells.values.toSet(),owned.mapValues { it.value[1] }),TrayAppearance(context,forms),cards,names)
}
