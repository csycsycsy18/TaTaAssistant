package com.tataassistant.app.scan

import android.app.*
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.content.res.Configuration
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.UUID

@Suppress("DEPRECATION")
class ScanService : Service() {
    companion object {
        var status by mutableStateOf("等待开始")
            private set
        var count by mutableStateOf(0)
            private set
        var active by mutableStateOf(false)
            private set
        var preview by mutableStateOf<Bitmap?>(null)
            private set
        var paused by mutableStateOf(false)
            private set
    }

    private enum class Phase { CHOOSE_PAGE, CAPTURING, REVIEW, TURNING, PAUSED, ENDED }
    private val handler = Handler(Looper.getMainLooper())
    private val notificationId = 17
    private val channel = "tata_scan"
    private val resultChannel = "tata_capture_result"
    private val resultId = 18
    private var phase = Phase.ENDED
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var candidate: Bitmap? = null
    private var first: ScanRecord? = null
    private var continuous = false
    private var endOnReturn = false
    private val savedSignatures = mutableListOf<PageSignature>()
    private var candidateSignature: PageSignature? = null
    private val loopDetector = LoopDetector { _, _ -> LoopHint.UNKNOWN }
    private val recognizer = FrameRecognizer { it }
    private var target = ""
    private var detectPair=false
    private var x = 0f
    private var y = 0f
    private var width = 0
    private var height = 0
    private var rotation = 0
    private lateinit var directory: File
    private val screen get() = getSystemService(WindowManager::class.java).defaultDisplay

    private val callback = object : MediaProjection.Callback() {
        override fun onStop() { end("系统已结束屏幕捕获，请重新授权开始") }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "start" -> if (!active) startSession(intent)
            "stop" -> if (active) end("已停止，本轮截图已保留")
            "pause" -> if (active) pause("已暂停，请确认游戏当前页后继续")
            "resume" -> if (phase == Phase.PAUSED) {
                continuous = false
                target = ""
                show(Phase.CHOOSE_PAGE, "已继续，使用手动翻页，请核对当前页")
            }
            "capture" -> if (phase == Phase.CHOOSE_PAGE || phase == Phase.REVIEW) queueCapture()
            "save" -> if (phase == Phase.REVIEW) saveCurrent()
            "loop" -> if (phase == Phase.REVIEW && first != null) end("已人工确认回到首只，扫描完成")
        }
        return START_NOT_STICKY
    }

    private fun startSession(intent: Intent) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channel, "塔塔扫描", NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(NotificationChannel(resultChannel, "拍摄结果提醒", NotificationManager.IMPORTANCE_HIGH))
        count = 0
        active = true
        first = null
        target = intent.getStringExtra("target").orEmpty()
        continuous = intent.getBooleanExtra("continuous", false) && target.isNotEmpty()
        endOnReturn = intent.getBooleanExtra("endOnReturn", false)
        savedSignatures.clear()
        candidateSignature = null
        x = intent.getFloatExtra("x", 0f)
        y = intent.getFloatExtra("y", 0f)
        detectPair=target.isNotEmpty() && x<0 && y<0
        phase = Phase.CHOOSE_PAGE
        status = "返回游戏，进入首只塔塔详情后截取当前页"
        try {
            startForeground(notificationId, notification())
            check(manager.areNotificationsEnabled() && manager.getNotificationChannel(channel).importance != NotificationManager.IMPORTANCE_NONE)
            directory = File(noBackupFilesDir, "scans/${UUID.randomUUID()}")
            check(directory.mkdirs())
            val token = checkNotNull(intent.getParcelableExtra<Intent>("token"))
            projection = checkNotNull(getSystemService(MediaProjectionManager::class.java)
                .getMediaProjection(Activity.RESULT_OK, token))
            projection?.registerCallback(callback, handler)
            val size = Point().also { screen.getRealSize(it) }
            width = size.x
            height = size.y
            rotation = screen.rotation
            val captureReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
            reader = captureReader
            listen(captureReader)
            display = checkNotNull(projection?.createVirtualDisplay("TaTaScan", width, height,
                resources.displayMetrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                captureReader.surface, null, handler))
        } catch (_: Exception) {
            end("无法启动屏幕捕获，请检查系统授权及扫描通知")
        }
    }

    private fun listen(captureReader: ImageReader) {
            captureReader.setOnImageAvailableListener({ source ->
                // Always drain the producer. Only inspect frames during a requested capture.
                if (source !== reader) return@setOnImageAvailableListener
                try {
                    source.acquireLatestImage()?.use { frame ->
                        if (phase == Phase.CAPTURING && sampling) {
                            check(screen.rotation == rotation)
                            if (target.isNotEmpty()) check(ArrowService.connected?.isForeground(target) == true)
                            val plane = frame.planes[0]
                            val sample = DetailFrame.titleMask(plane.buffer, width, height, plane.rowStride, plane.pixelStride)
                            if (DetailFrame.stableTitle(sample, previous)) {
                                if (android.os.SystemClock.uptimeMillis() - stableSince >= 450) {
                                    val pixels = java.nio.ByteBuffer.allocate(width * height * 4)
                                    val rowBytes = ByteArray(width * 4)
                                    val buffer = plane.buffer
                                    for (row in 0 until height) {
                                        buffer.position(row * plane.rowStride)
                                        buffer.get(rowBytes)
                                        pixels.put(rowBytes)
                                    }
                                    pixels.rewind()
                                    candidate = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                                        .apply { copyPixelsFromBuffer(pixels) }
                                    val frame = checkNotNull(candidate)
                                    if(detectPair && target.isNotEmpty()){
                                        val pair=ArrowPair.locate(width,height){i,j->frame.getPixel(i,j)}
                                        if(pair==null){
                                            pause("未确认左右箭头，请打开塔塔详情并收起遮挡后继续")
                                            return@use
                                        }
                                        x=pair[0]
                                        y=pair[1]
                                    }
                                    val previewWidth = minOf(width, 480)
                                    val previewHeight = (height.toLong() * previewWidth / width).toInt().coerceAtLeast(1)
                                    val scaled = Bitmap.createScaledBitmap(frame, previewWidth, previewHeight, true)
                                    preview = if (scaled === frame) frame.copy(Bitmap.Config.ARGB_8888, false) else scaled
                                    handler.removeCallbacksAndMessages(null)
                                    val hint = first?.let { loopDetector.compare(it, checkNotNull(candidate)) }
                                    val prompt = when {
                                        first == null -> "请确认游戏仍在第一只塔塔详情，再保存"
                                        hint == LoopHint.POSSIBLE_START -> "可能已回到首只，请人工确认"
                                        else -> "请核对当前详情，保存新页或确认已回到首只"
                                    }
                                    val color = DetailFrame.background(frame) ?: "待确认"
                                    val signature = if (continuous) DetailFrame.loopSignature(frame) else null
                                    candidateSignature = signature
                                    val repeat = if (signature == null) -1 else
                                        savedSignatures.indexOfFirst { signature.compare(it) != PageSignature.Match.DIFFERENT }
                                    if (endOnReturn && count >= 2 && repeat == 0 && signature != null &&
                                        signature.compare(savedSignatures.first()) == PageSignature.Match.SAME &&
                                        savedSignatures.drop(1).none { signature.compare(it) != PageSignature.Match.DIFFERENT } &&
                                        color == (first?.evolutionColorCandidate ?: "待确认")) {
                                        end("已自动确认回到首只，本轮已保存 ${count} 只")
                                        return@use
                                    }
                                    if (continuous && target.isNotEmpty() &&
                                        repeat < 0 && hint != LoopHint.POSSIBLE_START) {
                                        saveCurrent()
                                    } else {
                                        val message = when {
                                            repeat == 0 -> "疑似回到首只，请核对后选择「已回起点」或确认保存"
                                            repeat > 0 -> "与第 ${repeat + 1} 只的名字相似，三项属性未能明确区分，请核对详情"
                                            continuous && first == null -> "请核对当前详情页"
                                            else -> prompt
                                        }
                                        show(Phase.REVIEW, "背景颜色推测：$color。$message")
                                    }
                                }
                            } else {
                                previous = sample
                                stableSince = android.os.SystemClock.uptimeMillis()
                            }
                        }
                    }
                } catch (_: Exception) {
                    pause("读取画面失败或前台已变化，请检查当前页")
                }
            }, handler)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!active || screen.rotation == rotation) return
        try {
            if (phase != Phase.CHOOSE_PAGE || first != null) {
                continuous = false
                target = ""
                pause("屏幕方向已变化，请核对当前页，继续后手动翻页")
            }
            val size = Point().also { screen.getRealSize(it) }
            val replacement = ImageReader.newInstance(size.x, size.y, PixelFormat.RGBA_8888, 3)
            val oldReader = reader
            reader = replacement
            width = size.x
            height = size.y
            rotation = screen.rotation
            display?.surface = null
            oldReader?.close()
            display?.resize(width, height, resources.displayMetrics.densityDpi)
            listen(replacement)
            display?.surface = replacement.surface
        } catch (_: Exception) {
            end("无法调整捕获尺寸，请重新授权")
        }
    }

    private var sampling = false
    private var previous: IntArray? = null
    private var stableSince = 0L

    private fun queueCapture() {
        candidate?.recycle()
        candidate = null
        preview = null
        sampling = false
        previous = null
        show(Phase.CAPTURING, "正在等待画面稳定，拍好后会通知你")
        handler.postDelayed({ sampling = true }, 3000)
        handler.postDelayed({ pause("未取得清晰稳定的名字栏，请确认详情页上方无遮挡后重试") }, 10000)
    }

    private fun saveCurrent() {
        val bitmap = candidate ?: return
        var folder: File? = null
        val record = try {
            val entry = File(directory, UUID.randomUUID().toString())
            check(entry.mkdir())
            folder = entry
            val png = File(entry, "frame.png")
            png.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            recognizer.recognize(ScanRecord(png.path, System.currentTimeMillis(), evolutionColorCandidate = DetailFrame.background(bitmap))).also {
                val pending = File(entry, "record.tmp")
                it.writeMetadata(pending)
                check(pending.renameTo(File(entry, "record.json")))
            }
        } catch (_: Exception) {
            folder?.let { File(it, "frame.png").delete(); File(it, "record.tmp").delete(); it.delete() }
            pause("保存失败，请检查可用存储空间")
            return
        }
        bitmap.recycle()
        candidate = null
        preview = null
        if (first == null) first = record
        candidateSignature?.let { savedSignatures.add(it) }
        candidateSignature = null
        count++
        if (target.isEmpty()) {
            show(Phase.CHOOSE_PAGE, "请手动点右箭头，再截取当前页")
            return
        }
        show(Phase.TURNING, "已保存，3 秒后点击右箭头，请收起通知栏")
        handler.postDelayed({
            val service = ArrowService.connected
            val accepted = try {
                screen.rotation == rotation && service?.click(target,
                    x * (width - 1), y * (height - 1)) { ok ->
                    if (phase == Phase.TURNING) {
                        if (ok) {
                            handler.removeCallbacksAndMessages(null)
                            queueCapture()
                        } else pause("右箭头点击被取消，请核对当前详情页")
                    }
                } == true
            } catch (_: Exception) { false }
            if (!accepted) pause("无法执行右箭头点击，请核对权限、游戏前台和屏幕方向")
        }, 3000)
        handler.postDelayed({ pause("右箭头点击超时，请核对当前详情页") }, 6000)
    }

    private fun pause(reason: String) {
        if (!active) return
        handler.removeCallbacksAndMessages(null)
        candidate?.recycle()
        candidate = null
        preview = null
        show(Phase.PAUSED, reason)
    }

    private fun end(reason: String) {
        com.tataassistant.app.reference.ReferenceStore.refreshLater(this)
        status = reason
        release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun release() {
        getSystemService(NotificationManager::class.java).cancel(resultId)
        active = false
        paused = false
        phase = Phase.ENDED
        handler.removeCallbacksAndMessages(null)
        candidate?.recycle()
        candidate = null
        preview = null
        display?.release()
        display = null
        reader?.close()
        reader = null
        projection?.unregisterCallback(callback)
        projection?.stop()
        projection = null
    }

    override fun onDestroy() {
        if (active) {
            status = "扫描服务已终止"
            release()
        }
        super.onDestroy()
    }

    private fun show(next: Phase, reason: String) {
        phase = next
        paused = next == Phase.PAUSED
        status = reason
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(notificationId, notification())
        if (next == Phase.REVIEW || next == Phase.PAUSED) {
            manager.notify(resultId, notification(true))
        } else {
            manager.cancel(resultId)
        }
    }

    private fun notification(alert: Boolean = false): Notification {
        val builder = Notification.Builder(this, if (alert) resultChannel else channel)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("塔塔扫描 · 已保存 $count 只")
            .setContentText(status)
            .setStyle(Notification.BigTextStyle().bigText(status))
            .setOnlyAlertOnce(true)
            .setOngoing(!alert)
        if (alert) {
            builder.setContentTitle(if (phase == Phase.REVIEW) "拍好了，点此查看截图" else "扫描已暂停")
            preview?.let { builder.setStyle(Notification.BigPictureStyle().bigPicture(it).setSummaryText(status)) }
        }
        fun action(id: Int, label: String, command: String) {
            val pending = if (command == "capture" || command == "save") {
                val intent = Intent(this, CaptureActionActivity::class.java).setAction(command)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                PendingIntent.getActivity(this, id, intent, PendingIntent.FLAG_IMMUTABLE)
            } else {
                val intent = Intent(this, ScanService::class.java).setAction(command)
                PendingIntent.getService(this, id, intent, PendingIntent.FLAG_IMMUTABLE)
            }
            builder.addAction(Notification.Action.Builder(null, label,
                pending).build())
        }
        when (phase) {
            Phase.CHOOSE_PAGE -> action(1, "截取当前页", "capture")
            Phase.REVIEW -> {
                action(2, "确认保存", "save")
                if (first != null) action(3, "已回起点", "loop")
                action(4, "重拍", "capture")
            }
            Phase.PAUSED -> action(5, "继续", "resume")
            else -> Unit
        }
        if (phase != Phase.REVIEW) {
            if (phase != Phase.PAUSED) action(6, "暂停", "pause")
            action(7, "停止", "stop")
        }
        builder.setContentIntent(PendingIntent.getActivity(this, 8, Intent(this, ScanActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE))
        return builder.build()
    }
}









