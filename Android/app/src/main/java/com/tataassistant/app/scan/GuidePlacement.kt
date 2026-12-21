package com.tataassistant.app.scan

import android.accessibilityservice.GestureDescription
import android.accessibilityservice.AccessibilityService
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.PointF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

data class GuideSlot(val name:String,val row:Int,val col:Int)

internal class GuidePlacement(private val service:ArrowService,private val target:String,private val slots:List<GuideSlot>){
    private val wm=service.getSystemService(WindowManager::class.java)
    private var overlay:View?=null
    private var first:PointF?=null
    private var last:PointF?=null
    private var index=0
    private var stopped=false
    private var busy=false
    private var message=""
    private var size=Point()
    private fun screen()=Point().also { wm.defaultDisplay.getRealSize(it) }
    private fun clear(){overlay?.let { wm.removeViewImmediate(it) }; overlay=null}
    fun stop(){stopped=true; clear()}
    fun refresh(){
        if(stopped || busy)return
        if(!service.isForeground(target)){clear();return}
        if(size!=screen()){size=screen();first=null;last=null;clear()}
        if(overlay==null)panel()
    }
    private fun attach(view:View,width:Int,height:Int){
        val p=WindowManager.LayoutParams(width,height,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT)
        p.gravity=Gravity.TOP or Gravity.START
        overlay=view;wm.addView(view,p)
    }
    private fun panel(){
        clear()
        if(stopped || !service.isForeground(target))return
        val slot=slots[index]
        val box=LinearLayout(service).apply { orientation=LinearLayout.VERTICAL;setBackgroundColor(0xee263238.toInt()) }
        box.addView(TextView(service).apply {setTextColor(-1);text="${index+1}/${slots.size}　${slot.name} → 第${slot.row}行第${slot.col}列\n$message"})
        fun button(title:String,action:()->Unit){box.addView(Button(service).apply{text=title;setOnClickListener{action()}})}
        button(when {first==null->"标定左上格中心";last==null->"标定右下格中心";else->"点选该塔塔并拖放"}){pick()}
        if(last!=null) button("已核对就位，下一只"){if(++index==slots.size)stop() else {message="";panel()}}
        button("停止布阵"){stop()}
        attach(box,-2,-2)
    }
    private fun pick(){
        clear()
        val capture=TextView(service).apply {
            setTextColor(-1);setBackgroundColor(0x20202020);text=when {
                first==null->"点可放置区域第1行第1列中心"
                last==null->"点可放置区域第5行第5列中心"
                else->"请核对名称后点卡牌或场上塔塔中心，将立即拖到攻略格"
            }
        }
        capture.setOnTouchListener { _,e ->
            if(e.actionMasked==MotionEvent.ACTION_UP){
                val p=PointF(e.rawX,e.rawY)
                clear()
                if(service.isForeground(target) && screen()==size){
                    val a=first
                    val b=last
                    when {
                        a==null -> first=p
                        b==null -> if(p.x>a.x && p.y>a.y) last=p else message="右下格须在左上格右下方，请重选"
                        else -> {
                            val slot=slots[index]
                            val x=a.x+(b.x-a.x)*(slot.col-1)/4
                            val y=a.y+(b.y-a.y)*(slot.row-1)/4
                            val path=Path().apply {moveTo(p.x,p.y);lineTo(x,y)}
                            val gesture=GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path,0,600)).build()
                            busy=true
                            fun finish(note:String){busy=false;message=note;refresh()}
                            if(!service.dispatchGesture(gesture,object:AccessibilityService.GestureResultCallback(){
                                override fun onCompleted(g:GestureDescription?){finish("请看游戏画面核对落点")}
                                override fun onCancelled(g:GestureDescription?){finish("拖动被取消，请重试")}
                            },null))finish("拖动未发出，请重试")
                        }
                    }
                }
                refresh()
            };true
        }
        attach(capture,-1,-1)
    }
}
