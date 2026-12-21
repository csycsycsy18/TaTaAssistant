package com.tataassistant.app.scan

internal enum class FishTap(val x:Int,val y:Int,val status:String) {
    CAST(296,1090,"抛竿"), HOOK(296,1090,"收竿"), BAG(530,1018,"查看饵料"),
    FEED(468,862,"打窝"), CLOSE(302,766,"关闭饵料面板"), RESULT(296,1100,"收下渔获"), COLLECT(296,1154,"开心收下")
}

internal class FishingLogic {
    // Dark strokes of the fishing title and bright strokes of the luck digit at 296x640.
    private val title=longArrayOf(17944029765304320L,35993878985236716L,24928678521868720L,4662480616032802L,
        5497977436112537L,2542899277417153L,2542621788473986L,1416721978182306L,300037609884388L,
        20002598540019248L,27057180368697804L,15973984101203968L)
    private val eight=intArrayOf(120,508,478,910,398,476,248,508,910,902,910,910,508,248)
    private var until=0L
    private var retryBait=0L
    private var tries=0
    private val feeds=java.util.ArrayDeque<Long>()
    private var panelUntil=0L
    private var unclearSince=-1L
    private var sentAt=0L
    private var unconfirmed=0
    private var pending:IntArray?=null
    private var lastReady=0L
    private var casts=0
    private var resultSince=0L
    private var lastFloat=-1
    private var floatAt=0L
    private var bandAt=-1000L
    private var left=0
    private var right=0
    var hookDelayMs=0L
        private set
    private fun hook(now:Long,wait:Long=0L):FishTap {
        lastFloat=-1
        bandAt=-1000L
        hookDelayMs=wait
        return tap(FishTap.HOOK,now,wait+300)
    }
    var status="等待钓鱼大赛页面"
        private set
    fun nextCaptureMs()=maxOf(350L,hookDelayMs+300L)
    private fun tap(action:FishTap,now:Long,ms:Long):FishTap {
        until=now+ms
        status=action.status
        return action
    }
    private fun maskError(p:IntArray,x:Int,y:Int):Int {
        var errors=0
        for(i in title.indices)for(j in 0..54){
            val c=p[(y+i*2)*296+x+j*2]
            val dark=(c shr 16 and 255)<110 && (c shr 8 and 255)<110 && (c and 255)<110
            if(dark!=(title[i] and (1L shl j)!=0L))errors++
        }
        return errors
    }
    private fun full(p:IntArray):Boolean {
        for(dx in -1..1)for(dy in -2..2){
            var errors=0
            for(i in eight.indices)for(j in 0..10){
                val lit=(p[(506+i+dy)*296+25+j+dx] shr 16 and 255)>180
                if(lit!=(eight[i] and (1 shl j)!=0))errors++
            }
            if(errors<=24)return true
        }
        return false
    }
    private inline fun count(p:IntArray,xs:IntRange,ys:IntRange,test:(Int,Int,Int)->Boolean):Int {
        var hits=0
        for(y in ys)for(x in xs){
            val c=p[y*296+x]
            if(test(c shr 16 and 255,c shr 8 and 255,c and 255))hits++
        }
        return hits
    }
    fun next(p:IntArray,now:Long,bait:Boolean,ageMs:Long=0L):FishTap? {
        hookDelayMs=0
        if(now<until)return null
        status="等待钓鱼大赛页面"
        val header=(-2..2).any { y -> (-1..1).any { x -> maskError(p,108+x,35+y)<108 } }
        if(!header){
            lastFloat=-1
            bandAt=-1000L
            val collect=count(p,83..212,561..592){r,g,b->g>155 && g>r+35 && b<130}>2100 &&
                count(p,77..218,132..168){r,g,b->r>190 && g>155 && b<155}>600 &&
                count(p,113..181,340..363){r,g,b->minOf(r,g,b)>175}>90 &&
                count(p,12..60,235..410){r,g,b->maxOf(r,g,b)<90}>6200
            if(collect){
                if(resultSince==0L)resultSince=now
                if(now-resultSince>=350)return tap(FishTap.COLLECT,now,1100)
                return null
            }
            fun card(xs:IntRange)=count(p,xs,239..380){r,g,b->
                maxOf(r,g,b)>145 && maxOf(r,g,b)-minOf(r,g,b)>55
            }>3000
            if(count(p,108..217,35..57){r,g,b->r<95&&g<95&&b<100}>1900 &&
                count(p,76..218,143..182){r,g,b->g>185&&r>60&&b<185}>500 &&
                count(p,90..206,195..220){r,g,b->minOf(r,g,b)>175}>150 &&
                (count(p,85..210,400..420){r,g,b->minOf(r,g,b)>150}>150 ||
                    (count(p,70..225,430..448){r,g,b->minOf(r,g,b)>170}>200 &&
                     count(p,85..210,400..420){r,g,b->maxOf(r,g,b)<100}>700)) &&
                card(10..54) && card(241..285)){
                if(resultSince==0L)resultSince=now
                if(now-resultSince>=350)return tap(FishTap.RESULT,now,1100)
            } else resultSince=0
            return null
        }
        resultSince=0
        val green=count(p,112..184,508..568){r,g,b->g>145&&g*100>r*122&&b<130}
        val purple=count(p,112..184,508..568){r,g,b->b>154&&r>85&&g<133}
        if(purple>920){
            casts=0
            if(count(p,72..225,429..473){r,g,b->b>160&&r>85&&g<135}>1900 &&
                count(p,99..157,430..448){r,g,b->minOf(r,g,b)>180}>45)
                return hook(now)
            status="等待浮标进入黄色区域"
            var lo=225;var hi=0;var start=225;var end=0
            for(x in 76..229){
                if(count(p,x..x,460..476){r,g,_->r>135&&r*2>g*3&&g<120}>=5){
                    start=minOf(start,x);end=x
                }
                if(count(p,x..x,464..474){r,g,b->r>190&&g>170&&b<150}>=4){
                    lo=minOf(lo,x);hi=x
                }
            }
            if(end-start !in 3..20)return null
            val pos=(start+end)/2
            val elapsed=now-floatAt
            val velocity=if(lastFloat>=0 && elapsed in 180..750)
                (pos-lastFloat).toDouble()/elapsed else 0.0
            lastFloat=pos;floatAt=now
            // The float can cover almost the entire yellow band.
            val covered=now-bandAt in 0..800 && pos in left-10..right+10 &&
                (hi<lo || (lo>=left-2 && hi<=right+2))
            if(!covered){
                if(hi-lo !in 1..100)return null
                left=lo;right=hi;bandAt=now
            }
            // Prefer the middle of the band, including a return from either end.
            val lead=ageMs.coerceIn(0,180)+50
            val center=(left+right)*0.5
            val speed=kotlin.math.abs(velocity)
            if(right-left>=40){
                // A wide bar permits waiting for a safe interior hit.
                val margin=(right-left)/5
                val safe=(left+margin)..(right-margin)
                if(speed in 0.035..0.45){
                    val projected=pos+velocity*lead
                    if(projected>=safe.first && projected<=safe.last && pos in left..right)
                        return hook(now)
                    val aim=center-(right-left)*(if(velocity>0)0.14 else -0.14)
                    val wait=((aim-pos)/velocity).toLong()-lead
                    if(wait in 1..335)return hook(now,wait)
                } else if(pos in safe)return hook(now)
                return null
            }
            if(speed in 0.035..0.45){
                val edge=if(velocity>0)219 else 84
                val direct=(center-pos)/velocity
                val crossing=if(direct>=0)direct else
                    (kotlin.math.abs(edge-pos)+kotlin.math.abs(edge-center))/speed
                val wait=crossing.toLong()-lead
                if(wait in 1..360)return hook(now,wait)
                val predicted=pos+velocity*lead
                val reflected=if((predicted-edge)*velocity>0)2*edge-predicted else predicted
                if(reflected>=left && reflected<=right)return hook(now)
            } else if(pos in left..right)return hook(now)
            return null
        }
        lastFloat=-1
        bandAt=-1000L
        if(green<950){
            status="等待咬钩"
            casts=0
            return null
        }
        if(now-lastReady>5000)tries=0
        lastReady=now
        val panel=count(p,190..278,451..477){r,g,b->r>200&&g>150&&b<110}>1050 &&
            count(p,183..285,375..416){r,g,b->r>195&&g>195&&b>195}>1500
        val bag=count(p,248..280,498..523){r,g,b->r>200&&g>150&&b<110}>38 &&
            count(p,248..280,498..523){r,g,b->b>154&&r>85&&g<133}>55
        val clover=count(p,16..46,501..524){r,g,b->g>130&&g>r&&b<130}>115
        if(!clover)return null
        val inventory=IntArray(10){i->
            var row=0
            for(x in 251..278)if((p[(526+i)*296+x] shr 16 and 255)>155)row=row or (1 shl (x-251))
            row
        }
        // A single zero has two bright sides and an empty centre. Do not
        // mistake the horizontal stroke in an 8 for an empty bag.
        val zero=!bag || (1..7).count { row ->
            val bits=inventory[row]
            bits and (3 shl 11)!=0 && bits and (3 shl 15)!=0 && bits and (3 shl 13)==0
        }>=4 && (3..5).none { inventory[it] and (3 shl 13)==(3 shl 13) } && inventory.none { it and (0x7ff or (0x7ff shl 17))!=0 }
        val stocked=!zero && inventory.sumOf { Integer.bitCount(it) }>=8
        val maxed=full(p)
        while(feeds.isNotEmpty() && now-feeds.first>=600000L)feeds.removeFirst()
        val canFeed=panel && count(p,190..278,418..444){r,g,b->g>145&&g*100>r*122&&b<130}>950
        if(canFeed)panelUntil=0
        if(bait && !canFeed && now<panelUntil){
            status="等待打窝面板"
            return null
        }
        pending?.let { before ->
            val changed=inventory.indices.sumOf { Integer.bitCount(before[it] xor inventory[it]) }
            if(changed>=9 || maxed || zero){
                feeds.addLast(sentAt)
                unconfirmed=0
            } else if(bait && now-sentAt<3500){
                status="等待饵料数量更新"
                return null
            } else if(++unconfirmed>=2){
                retryBait=now+10000
                unconfirmed=0
            }
            pending=null
        }
        if(bait && !maxed && !zero && feeds.size<4 && now>=retryBait){
            if(!stocked || (panel && !canFeed)){
                if(unclearSince<0)unclearSince=now
                if(now-unclearSince<2500){
                    status="等待饵料库存和打窝按钮"
                    return null
                }
            } else unclearSince=-1L
            if(stocked && canFeed){
                sentAt=now
                pending=inventory
                tries=0
                return tap(FishTap.FEED,now,1700)
            }
            if(stocked && !panel && tries++<3){
                panelUntil=now+3200
                return tap(FishTap.BAG,now,450)
            }
            tries=0
            retryBait=now+10000
            unclearSince=-1L
        } else unclearSince=-1L
        if(panel)return tap(FishTap.CLOSE,now,800)
        check(++casts<=3){"连续三次未能抛竿，请检查剩余次数"}
        return tap(FishTap.CAST,now,1300)
    }
}
