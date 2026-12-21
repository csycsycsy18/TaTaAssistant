package com.tataassistant.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tataassistant.app.campaign.CampaignStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun FeatureHeader(title:String,subtitle:String,art:Int,sea:Boolean=false){
    Surface(shape=RoundedCornerShape(22.dp),color=Color(if(sea)0xff135671 else 0xff10594d),contentColor=Color.White){
        Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(title,fontWeight=FontWeight.Bold,fontSize=23.sp)
                Text(subtitle,fontSize=13.sp,color=Color(0xffffdf98))
            }
            Image(painterResource(art),null,Modifier.size(72.dp))
        }
    }
}

@Composable
internal fun Portrait(path:String,asset:Boolean=false){
    val ctx=LocalContext.current
    val bitmap by produceState<Bitmap?>(null,path){
        value=withContext(Dispatchers.IO){
            runCatching {
                if(asset) ctx.assets.open(path).use{BitmapFactory.decodeStream(it)}
                else {
                    val source=BitmapFactory.decodeFile(path,BitmapFactory.Options().apply{inSampleSize=4})
                    val size=minOf((source.width*.60f).toInt(),source.height)
                    Bitmap.createBitmap(source,(source.width-size)/2,((source.height*.364f).toInt()-size/2).coerceIn(0,source.height-size),size,size)
                }
            }.getOrNull()
        }
    }
    Surface(shape=RoundedCornerShape(16.dp),color=MaterialTheme.colorScheme.secondaryContainer,modifier=Modifier.size(60.dp)){
        bitmap?.let {Image(it.asImageBitmap(),null,contentScale=ContentScale.Fit)}
    }
}

@Composable
internal fun FishingBanner(){
    FeatureHeader("自动钓鱼","等待咬钩  ·  拉钩  ·  收获",R.drawable.tt_tideon,true)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        for((id,label) in listOf(R.drawable.tt_lake to "等待上钩",R.drawable.tt_armorjaw to "精准收竿",R.drawable.tt_tideon to "领取渔获")){
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                Image(painterResource(id),label,Modifier.fillMaxWidth().height(86.dp).clip(RoundedCornerShape(16.dp)),contentScale=ContentScale.Fit)
                Text(label,fontSize=13.sp)
            }
        }
    }
}

@Composable
internal fun PushShelf(){
    val ctx=LocalContext.current
    val store by produceState<CampaignStore?>(null){
        value=withContext(Dispatchers.IO){runCatching{CampaignStore(ctx.applicationContext)}.getOrNull()}
    }
    val db=store?:return
    Text("换阵计划",style=MaterialTheme.typography.titleLarge)
    Text("同关多套阵容会合并标注。范围按已识别的换阵起点推算。",style=MaterialTheme.typography.bodySmall)
    com.tataassistant.app.campaign.LearningPage(db,true)
}

