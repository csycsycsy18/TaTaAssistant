package com.tataassistant.app.scan

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

class CaptureActionActivity : Activity() {
    private lateinit var notice: TextView
    private val returnToGame = Runnable {
        if (hasWindowFocus() && !isFinishing && ScanService.active) {
            startService(Intent(this, ScanService::class.java).setAction(intent.action))
            finishAndRemoveTask()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!ScanService.active || intent.action !in setOf("capture", "save")) {
            finish()
            return
        }
        notice = TextView(this).apply {
            gravity = Gravity.CENTER
            text = if (intent.action == "save") "确认保存，正在返回游戏…" else "正在返回游戏，拍好后会通知你"
            textSize = 20f
        }
        setContentView(notice)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!::notice.isInitialized) return
        notice.removeCallbacks(returnToGame)
        if (hasFocus) notice.postDelayed(returnToGame, 650)
    }

    override fun onDestroy() {
        if (::notice.isInitialized) notice.removeCallbacks(returnToGame)
        super.onDestroy()
    }
}
