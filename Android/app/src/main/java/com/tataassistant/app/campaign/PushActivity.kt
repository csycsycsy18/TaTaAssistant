package com.tataassistant.app.campaign

import android.os.Bundle
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tataassistant.app.scan.ArrowService
import com.tataassistant.app.ui.theme.TaTaAssistantTheme

class PushActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        setContent { TaTaAssistantTheme {
            Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)){
                TextButton(onClick={finish()}){Text("‹  返回首页")}
                com.tataassistant.app.FeatureHeader("自动推关","按攻略换阵  ·  逐关挑战",com.tataassistant.app.R.drawable.tt_blitzmane)
                
                Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.primaryContainer,modifier=Modifier.fillMaxWidth()){
                    Column(Modifier.padding(16.dp)){Text(if (ArrowService.connected != null && ArrowService.liveStatus.value.startsWith("「塔塔翻页」已开启")) "无障碍服务已连接，可以开始自动推关" else ArrowService.liveStatus.value)}
                }
                Text("启动后请切到游戏布阵页。",style=MaterialTheme.typography.bodySmall)
                Button(modifier=Modifier.fillMaxWidth().heightIn(min=54.dp),enabled=!ArrowService.reading.value,onClick={
                    val service=ArrowService.connected
                    if(service!=null) {
                        service.startReading()
                    } else {
                        val component = ComponentName(this@PushActivity, ArrowService::class.java)
                        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == component }
                        ArrowService.liveStatus.value = if (enabled) {
                            "「塔塔翻页」已开启，但系统尚未连接服务。连接成功后本页会自动更新。"
                        } else {
                            "请在已安装的服务里开启「塔塔翻页」。"
                        }
                    }
                }){Text("开始自动推关")}
                if(ArrowService.reading.value) TextButton(onClick={ArrowService.connected?.stopReading()}){Text("停止自动推关")}
                TextButton(onClick={startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}){Text("打开无障碍设置")}
                com.tataassistant.app.PushShelf()
                Text("多套攻略按顺序各试两场，胜利即继续。单套攻略同一关连续失败四次后停止。")
                
            }
        } } }
    }
}
