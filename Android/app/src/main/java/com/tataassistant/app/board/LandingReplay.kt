package com.tataassistant.app.board


import android.media.MediaExtractor

import android.util.Base64
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.max
import kotlin.math.roundToInt

internal data class Cell(val row: Int, val col: Int) {
    val x get() = 145 + (col - 1) * 75
    val y get() = 448 + (row - 1) * 75
}

internal class LandingReplay(json: String) {
    private val templates = JSONObject(json).let { source ->
        source.keys().asSequence().associateWith { Base64.decode(source.getString(it), Base64.DEFAULT) }
    }
    private lateinit var pixels: BoardPixels
    private fun pixel(x: Int, y: Int) = pixels.pixel(x,y)
    private fun red(p: Int) = p ushr 16 and 255
    private fun green(p: Int) = p ushr 8 and 255
    private fun blue(p: Int) = p and 255

    private fun ratio(x: Int, y: Int, w: Int, h: Int, hit: (Int) -> Boolean): Double {
        var total = 0
        var hits = 0
        for (py in y until y+h step 3) for (px in x until x+w step 3) {
            total++
            if (hit(pixel(px, py))) hits++
        }
        return hits.toDouble() / total
    }

    private fun setup() =
        ratio(105,1190,215,52) { green(it)>155 && red(it)<190 && blue(it)<110 } >= .48 &&
        ratio(355,1190,215,52) { red(it)>185 && green(it)>120 && blue(it)<120 } >= .48 &&
        ratio(100,116,392,170) { minOf(red(it),green(it),blue(it))>182 } >= .4

    private fun empty(c: Cell) = ratio(c.x-16,c.y-19,33,22) {
        maxOf(red(it),green(it),blue(it))<145
    } <= .06

    private fun count(): Int? {
        fun errors(n: Int): Int {
            val pattern = templates.getValue("count$n")
            var i = 0
            var errors = 0
            for (y in 842..865) for (x in 156..211) {
                val p = pixel(x,y)
                if ((minOf(red(p),green(p),blue(p))>153) != (pattern[i++].toInt()==1)) errors++
            }
            return errors
        }
        val a = errors(14)
        val b = errors(15)
        if (min(a,b)>=65 || abs(a-b)<=40) return null
        return if (a<b) 14 else 15
    }

    private fun identify(c: Cell): String? {
        // All shifted templates sample the same 29 x 29 lattice.
        val patch=IntArray(29*29) { i -> pixel(c.x-28+(i%29)*2,c.y-28+(i/29)*2) }
        fun score(key: String): Double {
            val pat = templates.getValue(key)
            var best = 47 * pat.size
            for (dy in -4..4 step 2) for (dx in -4..4 step 2) {
                var diff = 0
                var i = 0
                for (j in -24..24 step 4) {
                    if(diff>=best) break
                    for (k in -24..24 step 4) {
                    val p = patch[((28+dy+j)/2)*29+(28+dx+k)/2]
                    diff += abs(red(p)-(pat[i++].toInt() and 255))
                    diff += abs(green(p)-(pat[i++].toInt() and 255))
                    diff += abs(blue(p)-(pat[i++].toInt() and 255))
                    }
                }
                best = min(best,diff)
            }
            return best.toDouble()/pat.size
        }
        val turtle = score("rockshell")
        val dog = min(score("zapooch"),score("zapoochFirstRow"))
        if (min(turtle,dog)>=31 || abs(turtle-dog)<=15) return null
        return if (turtle<dog) "rockshell" else "zapooch"
    }

    private enum class Grid { VISIBLE, CLEAR, UNCERTAIN }

    // Dashed upper and lower borders of the calibrated Mate 30 placement grid.
    private fun dragGrid():Grid {
        fun border(y:Int):Double {
            var hits=0
            var total=0
            for(x in 112..480 step 2) {
                val above=pixel(x,y-4)
                val below=pixel(x,y+4)
                val base=max(red(above)+green(above)+blue(above),red(below)+green(below)+blue(below))
                val light=(y-1..y+1).maxOf { py -> val p=pixel(x,py); red(p)+green(p)+blue(p) }
                if(light-base>49) hits++
                total++
            }
            return hits.toDouble()/total
        }
        val top=border(421)
        val bottom=border(795)
        return when {
            min(top,bottom)>.24 -> Grid.VISIBLE
            max(top,bottom)<.19 -> Grid.CLEAR
            else -> Grid.UNCERTAIN
        }
    }

    // Sample only visible board below the enemy panel. Obscured cells remain unknown.
    private fun yellowCells():List<Cell> {
        val found=mutableListOf<Cell>()
        for(r in -1..5) for(c in 1..5) {
            val x=145+(c-1)*75
            val y=458+(r-1)*75
            val top=max(313,y-27)
            val bottom=y+27
            if(bottom-top<15) continue
            val cover=ratio(x-26,top,53,bottom-top+1) {
                red(it) in 185..246 && green(it) in 202..253 &&
                    green(it)-red(it) in -3..32 && blue(it)<90
            }
            if(cover>.55) found.add(Cell(r,c))
        }
        return found
    }

    // The four animated corner marks pulse around a cell independently of its yellow fill.
    private val cornerPoints=listOf(2 to 18,18 to 2,10 to 12,12 to 3,5 to 8,2 to 21,
        7 to 23,13 to 23,15 to 18,20 to 14,24 to 8)
    private val corners=(31..55).map { radius -> cornerPoints.map { (x,y) ->
        (radius-x*radius/54.0).roundToInt() to (radius-y*radius/54.0).roundToInt()
    } }
    private fun bracketCell(cells:List<Cell>):Cell? {
        val w=420
        val dark=BooleanArray(w*430) { i ->
            val p=pixel(88+i%w,395+i/w)
            maxOf(red(p),green(p),blue(p))<125
        }
        fun cornersAt(c:Cell):Int {
            var best=0
            for(points in corners) for(dx in -2..2) for(dy in -2..2) {
                val x=c.x+dx-88
                val y=c.y+10+dy-395
                var marks=0
                for(sx in listOf(-1,1)) for(sy in listOf(-1,1)) {
                    fun sample(i:Int):Boolean {
                        val (a,b)=points[i]
                        return dark[(y+sy*b)*w+x+sx*a]
                    }
                    if(sample(0) && sample(1) && !sample(2) && (3..10).count(::sample)>=5) marks++
                }
                best=max(best,marks)
            }
            return best
        }
        val scores=cells.map { it to cornersAt(it) }
        val best=scores.maxOf { it.second }
        return if(best<2) null else scores.singleOrNull { it.second==best }?.first
    }

    private data class Observation(val ms:Long,val count:Int?,val match:Cell?,val other:Cell?,val empty:Set<Cell>,
                                   val grid:Grid,val yellow:List<Cell>,val bracket:Cell?)

    private fun translation(frames:List<Observation>):String? {
        val samples=frames.filterIndexed { i,f ->
            val c=f.bracket
            c!=null && f.yellow.size>=2 && f.count!=null && (f.match==c ||
                (f.match==null && frames.getOrNull(i+1)?.let { next ->
                    next.match==c && next.grid==Grid.CLEAR && next.count==f.count
                }==true))
        }
        for((i,a) in samples.withIndex()) for(b in samples.drop(i+1)) {
            val first=requireNotNull(a.bracket)
            val second=requireNotNull(b.bracket)
            val dc=second.col-first.col
            if(dc==0 || first.row!=second.row || a.count!=b.count) continue
            if(a.yellow.map { Cell(it.row,it.col+dc) }.toSet()!=b.yellow.toSet()) continue
            return "可见范围平移对照：${a.ms/1000.0} 秒 → ${b.ms/1000.0} 秒。选中格从第${first.row}行第${first.col}列移到第${second.row}行第${second.col}列，${a.yellow.size} 个可见黄色格同步向${if(dc>0) "右" else "左"}移动 ${abs(dc)} 列。"
        }
        return null
    }

    private fun timeline(frames:List<Observation>,id:String):List<String> {
        val lines=mutableListOf<String>()
        val name=if(id=="rockshell") "岩背龟" else "电猛犬"
        val otherName=if(id=="rockshell") "电猛犬" else "岩背龟"
        var i=0
        while(i<frames.size) {
            val first=frames[i]
            val cell=first.match
            var j=i+1
            while(j<frames.size && frames[j].match==cell && frames[j].count==first.count &&
                frames[j].grid==first.grid && frames[j].yellow==first.yellow) j++
            if(cell!=null) {
                val gap=frames.subList(0,i).asReversed().takeWhile {
                    it.count==first.count && first.ms-it.ms<=1500 && it.match==null
                }
                val prior=gap.dropWhile { it.other==null }.takeWhile { it.other==cell }
                val where="第${cell.row}行第${cell.col}列"
                if(j-i>=2 && prior.size>=2 && first.other==null)
                    lines.add("${first.ms/1000.0} 秒　$where 先见$otherName，后见$name（疑似替换）")
                val last=frames[j-1].ms
                val time=if(i+1==j) "${first.ms/1000.0}" else "${first.ms/1000.0}～${last/1000.0}"
                val note=when(first.grid) {
                    Grid.VISIBLE -> "拖动中"
                    Grid.UNCERTAIN -> "网格状态待确认"
                    Grid.CLEAR -> if(j-i>=5) "网格已收起，持续可见" else "短暂可见，落位待确认"
                }
                lines.add("$time 秒　$where　$note")
            }
            if(first.grid==Grid.VISIBLE) {
                val range=first.yellow.joinToString("、") { (r,c) -> if(r>0) "第${r}行第${c}列" else "可放置区上方第${1-r}格·第${c}列" }.ifEmpty { "清晰覆盖格不足" }
                lines.add("${first.ms/1000.0} 秒　拖动网格可见；画面黄色范围：$range")
            }
            i=j
        }
        return lines
    }

    fun locate(reader:MediaExtractor,id:String,progress:(Int)->Unit):String {
        val cells=(1..5).flatMap { r -> (1..5).map { c -> Cell(r,c) } }
        val observations=mutableListOf<Observation>()
        val earlier=mutableListOf<String>()
        var outside=true
        var lastBucket=-1L
        readBoardFrames(reader) { ms,percent,frame ->
            progress(percent)
            pixels=frame
            if(!setup()) { outside=true; return@readBoardFrames }
            if(outside || lastBucket+1!=ms/250) {
                earlier.addAll(timeline(observations,id))
                observations.clear()
            }
            outside=false
            lastBucket=ms/250
            val n=count()
            val known=if(n==null) emptyList() else cells.mapNotNull { c -> identify(c)?.let { c to it } }
            val match=known.filter { it.second==id }.singleOrNull()?.first
            val other=known.filter { it.second!=id }.singleOrNull()?.first
            val grid=dragGrid()
            observations.add(Observation(ms,n,match,other,cells.filter(::empty).toSet(),grid,
                if(grid==Grid.VISIBLE) yellowCells() else emptyList(),if(grid==Grid.VISIBLE) bracketCell(cells) else null))
        }
        val steps=earlier+timeline(observations,id)
        val summary=landingSummary(observations)+"\n"+(translation(observations) ?: "可见范围平移待确认：缺少可对应的两处拖动位置。")
        return if(steps.isEmpty()) summary else summary+"\n\n位置记录（按时间）\n"+steps.joinToString("\n")
    }

    private fun landingSummary(observations:List<Observation>):String {
        val final=observations.lastOrNull()
        val dest=final?.match ?: return "待确认：最后的布阵画面没有唯一可辨认的位置"
        val end=observations.takeLastWhile { it.match==dest && it.count==final.count && it.grid==Grid.CLEAR }
        if(end.size<5) return "待确认：最终位置停留时间不足"
        val before=observations.dropLast(end.size).takeLastWhile { it.count==final.count }
        val candidates=before.windowed(3).mapNotNull { run ->
            val cell=run.first().match
            cell?.takeIf { it!=dest && run.all { f -> f.match==cell && f.grid==Grid.CLEAR && dest in f.empty } &&
                end.all { f -> cell in f.empty } }
        }.distinct()
        val where="第${dest.row}行第${dest.col}列"
        val time=end.first().ms/1000.0
        val from=candidates.singleOrNull()
        return if(from!=null) "换位已核验：第${from.row}行第${from.col}列 → $where。落点从 $time 秒起稳定。"
            else "仅确认落点：$where，从 $time 秒起稳定。起点证据不足或不唯一。"
    }

    fun analyze(reader: MediaExtractor, id: String, from: Cell, to: Cell, progress: (Int)->Unit): String {
        var previous = ""
        var streak = 0
        var originCount: Int? = null
        var origin: Long? = null
        var landing: Long? = null
        var outside = true
        var lastBucket = -1L
        var start = 0L
        readBoardFrames(reader) { ms, percent, frame ->
            progress(percent)
            pixels = frame
            val bucket = ms/250
            if (bucket != lastBucket+1) outside = true
            lastBucket = bucket
            if (!setup()) {
                outside=true
                return@readBoardFrames
            }
            if (outside) {
                origin=null
                originCount=null
                streak=0
                previous=""
                outside=false
            }
            landing=null
            val n=count()
            if(n!=null && originCount!=n) origin=null
            val state=when {
                n==null || dragGrid()!=Grid.CLEAR -> ""
                empty(to) && identify(from)==id -> "origin"
                empty(from) && identify(to)==id -> "destination"
                else -> ""
            }
            val key="$state/$n"
            streak=if(key==previous) streak+1 else 1
            previous=key
            if(streak==1) start=ms
            if(state=="origin" && streak>=3) { origin=start; originCount=n }
            if(state=="destination" && streak>=5) landing=start
        }
        val dest=landing ?: return "待确认：没有观察到稳定的最终落点"
        return if(origin==null) "仅确认落点：第${to.row}行第${to.col}列，从 ${dest/1000.0} 秒起稳定。起点证据不足。"
               else "换位已核验：第${from.row}行第${from.col}列 → 第${to.row}行第${to.col}列。落点从 ${dest/1000.0} 秒起稳定。"
    }
}
