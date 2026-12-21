package com.tataassistant.app.scan

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tataassistant.app.ui.theme.TaTaAssistantTheme

class FishingActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val prefs=getSharedPreferences("fishing",MODE_PRIVATE)
        ArrowService.bait.value=prefs.getBoolean("bait",false)
        setContent { TaTaAssistantTheme {
            Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement=Arrangement.spacedBy(16.dp)){
                val running=ArrowService.fishing.value
                TextButton(onClick={finish()}){Text("‹  返回首页")}
                com.tataassistant.app.FishingBanner()
                Text("运行状态",style=MaterialTheme.typography.titleMedium)
                Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.primaryContainer,modifier=Modifier.fillMaxWidth()){
                    Column(Modifier.padding(16.dp)){Text(if(!running && ArrowService.reading.value)"请先停止自动推关" else ArrowService.liveStatus.value)}
                }
                Text("开始后切换到钓鱼大赛，保持游戏在前台。助手会按当前倍率抛竿，等待咬钩并尝试在黄色区域收竿。返回这里可停止。")
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
                    verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Text("自动打窝")
                    Switch(checked=ArrowService.bait.value,onCheckedChange={
                        ArrowService.bait.value=it
                        prefs.edit().putBoolean("bait",it).apply()
                    })
                }
                Text("开启后会消耗已有饵料，满级鱼竿幸运达到 8 级时停止补饵。每次打窝持续 10 分钟，全队最多叠加 4 次。不会购买饵料或通知队友。")

                Button(modifier=Modifier.fillMaxWidth().heightIn(min=54.dp),enabled=running || !ArrowService.reading.value,onClick={
                    val service=ArrowService.connected
                    if(running)service?.stopReading()
                    else if(service!=null)service.startReading(true)
                    else ArrowService.liveStatus.value="请先开启「塔塔翻页」无障碍服务"
                }){Text(if(running)"停止自动钓鱼" else "开始自动钓鱼")}
                TextButton(onClick={startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}){Text("打开无障碍设置")}
                
            }
        } } }
    }
}
