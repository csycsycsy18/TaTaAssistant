package com.tataassistant.app.board

import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlin.math.abs

/** A sampled decoder output. Only valid inside the frame callback. */
internal class BoardPixels(image: Image, private val hd: Boolean, private val full: Boolean, allowBorderedGuide: Boolean) {
    private val crop = image.cropRect
    // The edited guide format has a centered game viewport and artwork at both sides.
    val borderedGuide = allowBorderedGuide && abs(crop.width().toDouble()/crop.height()-9.0/16)<.012
    private val contentWidth = if (borderedGuide) crop.height()*590/1280 else crop.width()
    private val contentLeft = crop.left + (crop.width()-contentWidth)/2
    private val planes = image.planes
    private val buffers = planes.map { it.buffer }
    private val bases = buffers.map { it.position() }
    init {
        require(image.format == ImageFormat.YUV_420_888 && planes.size == 3) { "不支持此录像的颜色格式" }
        require(borderedGuide || abs(crop.width().toDouble()/crop.height()-592.0/1280)<.025) { "请选择 Mate 30 竖屏游戏原画面" }
    }
    private fun channel(i: Int, x: Int, y: Int): Int {
        val p=planes[i]
        return buffers[i].get(bases[i]+y*p.rowStride+x*p.pixelStride).toInt() and 255
    }
    fun pixel(x: Int,y: Int): Int {
        val px=contentLeft+x*contentWidth/592
        val py=crop.top+y*crop.height()/1280
        val y8=channel(0,px,py)
        val u=channel(1,px/2,py/2)-128
        val v=channel(2,px/2,py/2)-128
        val l=if(full) 256*y8 else 298*(y8-16)
        val r=l+v*(if(full) (if(hd) 403 else 359) else (if(hd) 459 else 409))
        val g=l-u*(if(full) (if(hd) 48 else 88) else (if(hd) 55 else 100))-
            v*(if(full) (if(hd) 120 else 183) else (if(hd) 136 else 208))
        val b=l+u*(if(full) (if(hd) 475 else 454) else (if(hd) 541 else 516))
        fun clip(n:Int)=((n+128) shr 8).coerceIn(0,255)
        return (clip(r) shl 16) or (clip(g) shl 8) or clip(b)
    }
}

internal fun readBoardFrames(extractor: MediaExtractor, maxSeconds:Int=60, intervalUs:Long=250000L, allowBorderedGuide:Boolean=false, consume:(Long,Int,BoardPixels)->Unit) {
    val track=(0 until extractor.trackCount).firstOrNull {
        extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/")==true
    } ?: error("文件中没有视频轨道")
    extractor.selectTrack(track)
    val format=extractor.getTrackFormat(track)
    val duration=format.getLong(MediaFormat.KEY_DURATION)
    require(duration in 1..maxSeconds*1_000_000L) { "请选择 ${maxSeconds} 秒以内的录像" }
    val mime=requireNotNull(format.getString(MediaFormat.KEY_MIME))
    val codec=MediaCodec.createDecoderByType(mime)
    try {
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        codec.configure(format,null,null,0)
        codec.start()
        var inputDone=false
        var next=0L
        var first=-1L
        var idle=0
        val info=MediaCodec.BufferInfo()
        while(true) {
            if(!inputDone) {
                val i=codec.dequeueInputBuffer(10000)
                if(i>=0) {
                    val buf=requireNotNull(codec.getInputBuffer(i))
                    buf.clear()
                    val n=extractor.readSampleData(buf,0)
                    inputDone=n<0
                    if(inputDone) codec.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    else {
                        codec.queueInputBuffer(i,0,n,extractor.sampleTime,0)
                        extractor.advance()
                    }
                }
            }
            val out=codec.dequeueOutputBuffer(info,10000)
            if(out<0) {
                if(++idle>500) error("视频解码超时")
                continue
            }
            idle=0
            try {
                if(info.size>0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG==0) {
                    if(first<0) first=info.presentationTimeUs
                    val elapsed=info.presentationTimeUs-first
                    if(elapsed>=next) {
                        next=(elapsed/intervalUs+1)*intervalUs
                        val output=codec.outputFormat
                        fun value(key:String, fallback:Int)=when {
                            output.containsKey(key)->output.getInteger(key)
                            format.containsKey(key)->format.getInteger(key)
                            else->fallback
                        }
                        val hd=value(MediaFormat.KEY_COLOR_STANDARD,MediaFormat.COLOR_STANDARD_BT709)==MediaFormat.COLOR_STANDARD_BT709
                        val full=value(MediaFormat.KEY_COLOR_RANGE,MediaFormat.COLOR_RANGE_LIMITED)==MediaFormat.COLOR_RANGE_FULL
                        val image=codec.getOutputImage(out) ?: error("设备无法读取解码画面")
                        image.use { consume(elapsed/1000,(elapsed*100/duration).toInt().coerceIn(0,100),BoardPixels(it,hd,full,allowBorderedGuide)) }
                    }
                }
            } finally { codec.releaseOutputBuffer(out,false) }
            if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0) break
        }
        require(first>=0) { "录像中没有可读取的画面" }
    } finally { codec.release() }
}
