package com.tataassistant.app.board

import android.media.MediaExtractor
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tataassistant.app.ui.theme.TaTaAssistantTheme
import kotlinx.coroutines.*

class LandingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TaTaAssistantTheme { ReplayPage() } }
    }

    @Composable
    private fun ReplayPage() {
        var dog by remember { mutableStateOf(true) }
        var manual by remember { mutableStateOf(false) }
        var from by remember { mutableStateOf<Cell?>(null) }
        var to by remember { mutableStateOf<Cell?>(null) }
        var job by remember { mutableStateOf<Job?>(null) }
        var status by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val start=from
            val end=to
            if(uri!=null && (!manual || (start!=null && end!=null))) {
                val id=if(dog) "zapooch" else "rockshell"
                job=scope.launch {
                    try {
                        status="正在读取录像"
                        status=withContext(Dispatchers.IO) {
                            val context=currentCoroutineContext()
                            val replay=LandingReplay(assets.open("live-board-templates.json").bufferedReader().use { it.readText() })
                            val reader=MediaExtractor()
                            try {
                                reader.setDataSource(this@LandingActivity,uri,null)
                                val progress:(Int)->Unit = { percent ->
                                    context.ensureActive()
                                    if(percent%5==0) scope.launch { status="正在核验 $percent%" }
                                }
                                if(manual) replay.analyze(reader,id,requireNotNull(start),requireNotNull(end),progress)
                                else replay.locate(reader,id,progress)
                            } finally { reader.release() }
                        }
                    } catch(e: CancellationException) { throw e }
                    catch(e: Exception) { status="无法核验：${e.localizedMessage ?: "录像读取失败"}" }
                    finally { job=null }
                }
            }
        }
        val enabled=job==null
        Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("录像换位核验",style=MaterialTheme.typography.headlineSmall)
            Text(if(manual) "按顺序点起点和落点。第一行是可放置区域最上面一行。" else "选择移动的塔塔和录像，助手会在 25 个格子里查找起点和落点。")
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                for ((isDog,name) in listOf(true to "电猛犬",false to "岩背龟")) {
                    FilterChip(selected=dog==isDog,onClick={ dog=isDog; status="" },label={ Text(name) },enabled=enabled)
                }
            }
            FilterChip(selected=manual,onClick={manual=!manual; status=""},enabled=enabled,label={Text("手动指定格子")})
            if(manual) for(r in 1..5) Row(Modifier.fillMaxWidth()) {
                for(c in 1..5) {
                    val cell=Cell(r,c)
                    OutlinedButton(modifier=Modifier.weight(1f),contentPadding=PaddingValues(0.dp),enabled=enabled,onClick={
                        if(from==null || to!=null || from==cell) { from=cell; to=null } else to=cell
                        status=""
                    }) { Text(when(cell) { from->"起"; to->"终"; else->"$r,$c" }) }
                }
            }
            Button(enabled=enabled && (!manual || to!=null),onClick={ picker.launch(arrayOf("video/*")) }) { Text("选择本地录像并核验") }
            if(!enabled) TextButton(onClick={ job?.cancel(); status="已取消" }) { Text("取消核验") }
            if(status.isNotEmpty()) Text(status)
        }
    }
}
