package com.tataassistant.app.scan

import android.graphics.Bitmap
import android.os.SystemClock
import com.tataassistant.app.campaign.Spot
import kotlinx.coroutines.*

internal class FishingSession(private val service:ArrowService){
    private val game="com.lilithgame.pgame.android.cn"
    suspend fun run(){
        val logic=FishingLogic()
        val pixels=IntArray(296*640)
        var failures=0
        var outside=0L
        while(currentCoroutineContext().isActive){
            if(!service.isForeground(game)){
                if(outside==0L)outside=SystemClock.elapsedRealtime()
                check(SystemClock.elapsedRealtime()-outside<120000){"等待游戏超时"}
                ArrowService.liveStatus.value="请切换到游戏的钓鱼大赛页面"
                delay(600)
                continue
            }
            outside=0L
            val captureStart=SystemClock.elapsedRealtime()
            val raw=try{withTimeoutOrNull(3500){service.captureFrame()} ?: error("截图超时")}
                catch(e:IllegalStateException){
                    if(++failures>=4)throw e
                    delay(650);continue
                }
            failures=0
            val w=raw.width;val h=raw.height
            try {
                if(w>=h){delay(600);continue}
                val scaled=Bitmap.createScaledBitmap(raw,296,640,true)
                try{scaled.getPixels(pixels,0,296,0,0,296,640)}
                finally{if(scaled!==raw)scaled.recycle()}
            } finally {raw.recycle()}
            val age=SystemClock.elapsedRealtime()-captureStart
            if(age>250){delay(350);continue}
            val action=logic.next(pixels,captureStart,ArrowService.bait.value,age)
            ArrowService.liveStatus.value=logic.status
            if(logic.hookDelayMs>0)delay((captureStart+age+logic.hookDelayMs-SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            if(action!=null){
                currentCoroutineContext().ensureActive()
                val target=Spot(action.x,action.y)
                service.performPushGesture(game,target,target,w,h)
            }
            delay((logic.nextCaptureMs()-(SystemClock.elapsedRealtime()-captureStart)).coerceAtLeast(15))
        }
    }
}
