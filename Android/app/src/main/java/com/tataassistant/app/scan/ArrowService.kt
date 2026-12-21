package com.tataassistant.app.scan

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import androidx.compose.runtime.mutableStateOf
import com.tataassistant.app.campaign.CampaignStore
import com.tataassistant.app.campaign.LiveStageReader
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ArrowService : AccessibilityService() {
    private var placement:GuidePlacement?=null
    fun prepareGuide(target:String,slots:List<GuideSlot>){
        placement?.stop()
        placement=GuidePlacement(this,target,slots)
    }
    companion object {
        val liveStatus=mutableStateOf("等待开始")
        val reading=mutableStateOf(false)
        val fishing=mutableStateOf(false)
        val bait=mutableStateOf(false)
        private val boundInstance = mutableStateOf<ArrowService?>(null)
        var connected: ArrowService?
            get() = boundInstance.value
            private set(value) { boundInstance.value = value }

    }
    internal data class VerifiedFormation(val stage: Pair<Int, Int>, val plan: com.tataassistant.app.campaign.PushBoard)
    internal var lastVerifiedFormation: VerifiedFormation? = null
    private var readJob:Job?=null
    fun stopReading(){
        readJob?.cancel()
    }
    fun startReading(fish:Boolean=false){
        if(readJob?.isCompleted==false)return
        if(Build.VERSION.SDK_INT<30){liveStatus.value="当前系统不支持无障碍截屏";return}
        placement?.stop()
        readJob=CoroutineScope(Dispatchers.Main.immediate).launch {
            reading.value=true
            fishing.value=fish
            try { if(fish) FishingSession(this@ArrowService).run() else PushSession(this@ArrowService).run() }
            catch(e:CancellationException){liveStatus.value="已停止读取"}
            catch(e:Exception){liveStatus.value="已暂停："+e.localizedMessage}
            finally {fishing.value=false;reading.value=false}
        }
    }

    internal suspend fun captureFrame():Bitmap = suspendCancellableCoroutine<Bitmap> { cont ->
                            takeScreenshot(Display.DEFAULT_DISPLAY,mainExecutor,object:TakeScreenshotCallback {
                                override fun onSuccess(result:ScreenshotResult){
                                    result.hardwareBuffer.use { buffer->
                                        if(!cont.isActive)return
                                        try{
                                            val wrapped=requireNotNull(Bitmap.wrapHardwareBuffer(buffer,result.colorSpace))
                                            val copy=try{requireNotNull(wrapped.copy(Bitmap.Config.ARGB_8888,false))}finally{wrapped.recycle()}
                                            cont.resume(copy)
                                        }catch(e:Exception){cont.resumeWithException(e)}
                                    }
                                }
                                override fun onFailure(code:Int){if(cont.isActive)cont.resumeWithException(IllegalStateException("屏幕读取失败（$code），请检查无障碍授权"))}
                            })
                        }

    internal suspend fun performPushGesture(game:String,from:com.tataassistant.app.campaign.Spot,to:com.tataassistant.app.campaign.Spot,w:Int,h:Int,retry:Int=0):Boolean {
        if(!isForeground(game))return false
        val exit=trayExit(from,to,retry)
        val path=Path().apply {
            moveTo(from.x*w/592f,from.y*h/1280f)
            if(exit!=null)lineTo(exit.x*w/592f,exit.y*h/1280f)
            if(from!=to)lineTo(to.x*w/592f,to.y*h/1280f)
        }
        val g=GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path,0,if(from==to)60L else if(exit==null)600L else if(retry==0)780L else 950L)).build()
        return suspendCancellableCoroutine { cont->
            val ok=dispatchGesture(g,object:GestureResultCallback(){
                override fun onCompleted(gestureDescription:GestureDescription?){if(cont.isActive)cont.resume(true)}
                override fun onCancelled(gestureDescription:GestureDescription?){if(cont.isActive)cont.resume(false)}
            },null)
            if(!ok && cont.isActive)cont.resume(false)
        }
    }

    override fun onServiceConnected() { connected = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { placement?.refresh() }
    override fun onInterrupt() { placement?.stop(); stopReading() }
    override fun onDestroy() {
        stopReading()
        placement?.stop()
        if (connected === this) connected = null
        super.onDestroy()
    }

    fun isForeground(packageName: String) = rootInActiveWindow?.packageName?.toString() == packageName

    fun click(packageName: String, x: Float, y: Float, finished: (Boolean) -> Unit): Boolean {
        if (!isForeground(packageName)) return false
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        return dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = finished(true)
            override fun onCancelled(gestureDescription: GestureDescription?) = finished(false)
        }, null)
    }
}


// Only placement gestures start in the tray and end on the board.
internal fun trayExit(from:com.tataassistant.app.campaign.Spot,
                      to:com.tataassistant.app.campaign.Spot,
                      retry:Int):com.tataassistant.app.campaign.Spot? {
    if(from.y !in 880..1095 || to.y !in 420..780 || to.x !in 120..470)return null
    if(retry==0 && kotlin.math.abs(from.x-to.x)*4 < (from.y-to.y)*3)return null
    return com.tataassistant.app.campaign.Spot(from.x,if(retry==0) 820 else 800)
}
