package com.tataassistant.app.scan

import android.Manifest
import androidx.compose.foundation.selection.toggleable
import android.app.NotificationManager
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.media.projection.MediaProjectionConfig
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.tataassistant.app.ui.theme.TaTaAssistantTheme

class ScanActivity : ComponentActivity() {
    private var message by mutableStateOf("")
    private var automatic = false
    private var continuous = false
    private var endOnReturn = false
    private var target = ""
    private var arrowX = 0f
    private var arrowY = 0f
    private val capture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val token = result.data
        if (result.resultCode != RESULT_OK || token == null) {
            message = "录屏授权未完成"
        } else {
            startForegroundService(Intent(this, ScanService::class.java).apply {
                action = "start"
                putExtra("token", token)
                putExtra("endOnReturn", endOnReturn)
                putExtra("continuous", automatic && continuous)
                putExtra("target", if (automatic) target else "")
                putExtra("x", arrowX)
                putExtra("y", arrowY)
            })
        }
    }
    private val notification = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        message = if (it) "通知已允许，请再次点击授权并开始" else "请允许扫描通知，以便在游戏中操作"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        endOnReturn = savedInstanceState?.getBoolean("endOnReturn") ?: false
        continuous = savedInstanceState?.getBoolean("continuous") ?: false
        automatic = savedInstanceState?.getBoolean("automatic") ?: false
        target = savedInstanceState?.getString("target").orEmpty()
        arrowX = savedInstanceState?.getFloat("x") ?: 0f
        arrowY = savedInstanceState?.getFloat("y") ?: 0f
        setContent {
            TaTaAssistantTheme {
                Scaffold { padding ->
                    Column(Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        var auto by rememberSaveable { mutableStateOf(false) }
                        var autoEnd by rememberSaveable { mutableStateOf(true) }
                        var autoSave by rememberSaveable { mutableStateOf(false) }
                        val prefs=remember{getSharedPreferences("scan-calibration",MODE_PRIVATE)}
                        var custom by rememberSaveable {mutableStateOf(false)}
                        var pkg by rememberSaveable { mutableStateOf(prefs.getString("pkg","com.lilithgame.pgame.android.cn").orEmpty()) }
                        var x by rememberSaveable { mutableStateOf(prefs.getString("x","").orEmpty()) }
                        var y by rememberSaveable { mutableStateOf(prefs.getString("y","").orEmpty()) }
                        com.tataassistant.app.FeatureHeader("塔塔扫描","详情识别  ·  自动定位箭头",com.tataassistant.app.R.drawable.tt_firefox)
                        Text(ScanService.status)
                        Text("本轮已保存 ${ScanService.count} 只")
                        Text("授权后手动返回游戏，打开已拥有的第一只塔塔详情。展开扫描通知，点击「截取当前页」。提示页会自动关闭，拍好后会收到结果提醒。")
                        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(value=auto,enabled=!ScanService.active,onValueChange={auto=it}),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(auto,null,modifier=Modifier.padding(10.dp));Text("允许本轮辅助点击右箭头")}
                        if (auto) {
                            Row {
                                Checkbox(autoSave, { autoSave = it }, enabled = !ScanService.active)
                                Text("连续自动保存（点击截取首只后开始翻页）")
                            }
                            if (autoSave) {
                                Row {
                                    Checkbox(autoEnd, { autoEnd = it }, enabled = !ScanService.active)
                                    Text("返回首只时自动结束")
                                }
                            }
                            Button({ startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("打开无障碍设置") }
                            Text("自动核对游戏前台，识别成对的左右箭头。未匹配时停止翻页。")
                            TextButton(enabled=!ScanService.active,onClick={custom=!custom}){Text(if(custom)"恢复自动识别" else "手动校准（可选）")}
                            if(custom){
                            OutlinedTextField(pkg, { pkg = it }, label = { Text("游戏包名") }, singleLine = true)
                            OutlinedTextField(x, { x = it }, label = { Text("右箭头 X（屏幕宽度比例 0–1）") }, singleLine = true)
                            OutlinedTextField(y, { y = it }, label = { Text("右箭头 Y（屏幕高度比例 0–1）") }, singleLine = true)
                            }
                        }
                        Button(enabled = !ScanService.active, onClick = {
                            val parsedX = x.toFloatOrNull()
                            val parsedY = y.toFloatOrNull()
                            val manager = getSystemService(NotificationManager::class.java)
                            message = when {
                                Build.VERSION.SDK_INT < 26 -> "扫描需要 Android 8 或更新版本"
                                auto && custom && (pkg.isBlank() || parsedX == null || parsedX !in 0f..1f ||
                                    parsedY == null || parsedY !in 0f..1f) -> "请填写实测包名和箭头坐标"
                                auto && ArrowService.connected == null -> "请先开启塔塔翻页无障碍服务"
                                !manager.areNotificationsEnabled() -> {
                                    if (Build.VERSION.SDK_INT >= 33) notification.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    "需要启用通知以使用游戏内控制"
                                }
                                else -> {
                                    endOnReturn = auto && autoSave && autoEnd
                                    continuous = auto && autoSave
                                    automatic = auto
                                    target = if(custom)pkg.trim() else "com.lilithgame.pgame.android.cn"
                                    arrowX = if(custom)parsedX ?: 0f else -1f
                                    arrowY = if(custom)parsedY ?: 0f else -1f
                                    if(auto && custom)prefs.edit().putString("pkg",target).putString("x",x).putString("y",y).apply()
                                    val projection = getSystemService(MediaProjectionManager::class.java)
                                    val request = if (Build.VERSION.SDK_INT >= 34) {
                                        projection.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                                    } else projection.createScreenCaptureIntent()
                                    capture.launch(request)
                                    ""
                                }
                            }
                        }) { Text("授权并开始") }
                        if (ScanService.active) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button({ command(if (ScanService.paused) "resume" else "pause") }) {
                                    Text(if (ScanService.paused) "继续" else "暂停")
                                }
                                Button({ command("stop") }) { Text("停止") }
                            }
                        }
                        ScanService.preview?.let { frame ->
                            Text("待保存截图")
                            Image(frame.asImageBitmap(), "本轮待确认截图", Modifier.fillMaxWidth().heightIn(max = 320.dp))
                            Text("请返回游戏，通过扫描通知确认保存、重拍或标记回到起点。")
                        }
                        if (message.isNotEmpty()) Text(message)
                        Text("回到首只时，在通知中选择「已回起点」。截图保存在应用私有目录。")
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("automatic", automatic)
        outState.putBoolean("endOnReturn", endOnReturn)
        outState.putBoolean("continuous", continuous)
        outState.putString("target", target)
        outState.putFloat("x", arrowX)
        outState.putFloat("y", arrowY)
    }

    private fun command(action: String) {
        startService(Intent(this, ScanService::class.java).setAction(action))
    }
}





