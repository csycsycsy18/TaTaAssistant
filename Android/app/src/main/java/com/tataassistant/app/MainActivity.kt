package com.tataassistant.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tataassistant.app.campaign.*
import com.tataassistant.app.scan.*
import com.tataassistant.app.ui.theme.TaTaAssistantTheme

private data class DashboardShortcut(val label:String,val hint:String,val art:Int,val page:Class<*>)
class MainActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val entries=listOf(
            DashboardShortcut("自动推关","按攻略布阵",R.drawable.tt_blitzmane,PushActivity::class.java),
            DashboardShortcut("自动钓鱼","收竿与打窝",R.drawable.tt_tideon,FishingActivity::class.java),
            DashboardShortcut("我的塔塔","查看已收录形态",R.drawable.tt_cheerspring,CatalogActivity::class.java),
            DashboardShortcut("臭臭图鉴","普通怪与首领",R.drawable.tt_armorjaw,CampaignActivity::class.java),
            DashboardShortcut("塔塔扫描","收录新形态",R.drawable.tt_firefox,ScanActivity::class.java),
            DashboardShortcut("塔塔资料匹配","核对进化资料",R.drawable.tt_orchitoria,com.tataassistant.app.reference.ReferenceActivity::class.java),
        )
        setContent { TaTaAssistantTheme {
            Scaffold { pad ->
                Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Image(painterResource(R.drawable.tt_firefox),null,Modifier.size(38.dp))
                        Text("塔塔助手",fontWeight=FontWeight.Bold,fontSize=24.sp,modifier=Modifier.padding(start=8.dp))
                    }
                    Surface(onClick={startActivity(Intent(this@MainActivity,CampaignActivity::class.java).putExtra("guides",true))},
                        color=Color(0xff10594d),contentColor=Color.White,shape=RoundedCornerShape(24.dp)){
                        Row(Modifier.fillMaxWidth().padding(18.dp),verticalAlignment=Alignment.CenterVertically){
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                Text("攻略案例库",fontSize=23.sp,fontWeight=FontWeight.Bold)
                                Text("导入录屏 · 核对站位",fontSize=14.sp)
                                Text("查看本机攻略  →",color=Color(0xffffdf8a),fontWeight=FontWeight.Bold)
                            }
                            Image(painterResource(R.drawable.tt_cheerspring),null,Modifier.size(92.dp))
                        }
                    }
                    OutlinedButton(modifier=Modifier.fillMaxWidth(),onClick={startActivity(Intent(this@MainActivity,SharedGuidesActivity::class.java))}){
                        Text("电脑端攻略  ·  同步与纠错")
                    }
                    entries.chunked(2).forEachIndexed { i,pair ->
                        if(i<2)Text(if(i==0)"常用功能" else "图鉴与工具",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            pair.forEach { item ->
                                Surface(onClick={startActivity(Intent(this@MainActivity,item.page))},
                                    shape=RoundedCornerShape(18.dp),color=if(i==0)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                    modifier=Modifier.weight(1f).fillMaxHeight()){
                                    Column(Modifier.padding(14.dp)){
                                        Image(painterResource(item.art),null,Modifier.size(if(i==0)50.dp else 38.dp))
                                        Text(item.label,fontWeight=FontWeight.Bold,fontSize=17.sp)
                                        Text(item.hint,fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            if(pair.size==1)Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        } }
    }
}
