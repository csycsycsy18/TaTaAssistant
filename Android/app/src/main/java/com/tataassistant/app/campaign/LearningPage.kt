package com.tataassistant.app.campaign

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tataassistant.app.PositionGrid
import org.json.JSONObject

@Composable
internal fun LearningPage(store:CampaignStore,push:Boolean=false) {
    var importing by remember {mutableStateOf(false)}
    var importStatus by remember {mutableStateOf("")}
    var recordingsVersion by remember {mutableIntStateOf(0)}
    val recordingScope=rememberCoroutineScope()
    var deleteTarget by remember { mutableStateOf<List<String>?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val recordingBusy = importing || deleting || (push && com.tataassistant.app.scan.ArrowService.reading.value)
    deleteTarget?.let { item ->
        val digest = item[3]
        val size = remember(digest) { store.recordingSize(digest) }
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除录屏和攻略记录？") },
            text = {
                Text("${item[0]}（${item[1].toLong()/1000} 秒）\n\n将永久删除助手内的录像副本（$size）、${item[4]} 段攻略及对应站位。手机原视频会保留。")
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
            confirmButton = {
                TextButton(enabled = !recordingBusy, onClick = {
                    deleteTarget = null
                    deleting = true
                    importStatus = "正在删除录屏…"
                    recordingScope.launch {
                        try {
                            withContext(Dispatchers.IO) { store.deleteRecording(digest) }
                            importStatus = "已删除 ${item[0]} 及对应攻略记录"
                        } catch (e: Exception) {
                            importStatus = "删除失败：${e.localizedMessage}"
                        } finally {
                            deleting = false
                            recordingsVersion++
                        }
                    }
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            }
        )
    }
    var pendingKey by remember { mutableStateOf<String?>(null) }
    var chapterText by remember { mutableStateOf("") }
    suspend fun process(key:String,chapter:Int?=null){
        importStatus="正在分析攻略画面"
        val result=withContext(Dispatchers.IO){store.analyzeRecording(key,chapter)}
        importStatus=result.message
        if(result.needsChapter){chapterText="";pendingKey=key}
    }
    fun retry(key:String,chapter:Int?=null){
        recordingScope.launch {
            importing=true
            try { process(key,chapter) }
            catch(e:Exception){importStatus="分析失败："+e.localizedMessage}
            finally{importing=false;recordingsVersion++}
        }
    }
    pendingKey?.let { key ->
        val number=chapterText.toIntOrNull()?.takeIf { it in 1..999 }
        AlertDialog(onDismissRequest={pendingKey=null},title={Text("确认攻略章节")},
            text={ OutlinedTextField(value=chapterText,onValueChange={ value ->
                if(value.length<=3 && value.all { it in '0'..'9' })chapterText=value
            },singleLine=true,label={Text("章节号，例如 34")},
                supportingText={Text("仅用于这条单章录像，关卡仍从绿色标签读取")}) },
            confirmButton={TextButton(enabled=number!=null && !importing,onClick={
                pendingKey=null;retry(key,number)
            }){Text("继续分析")}},
            dismissButton={TextButton(onClick={pendingKey=null}){Text("稍后再填")}})
    }
    val recordingPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null) recordingScope.launch {
            importing=true
            var saved = false
            try {
                val key=withContext(Dispatchers.IO){store.importRecording(uri)}
                saved = true
                importStatus="正在分析攻略画面"
                process(key)
            } catch(e:Exception){importStatus=(if(saved) "录屏已保存，分析失败：" else "导入失败：")+e.localizedMessage}
            finally {importing=false;recordingsVersion++}
        }
    }
    Button(modifier=Modifier.fillMaxWidth(),enabled=!recordingBusy,onClick={recordingPicker.launch(arrayOf("video/*"))}){
        Text(if(importing)"正在保存录屏…" else "导入攻略录屏")
    }
    if(importing) LinearProgressIndicator(Modifier.fillMaxWidth())
    if(importStatus.isNotBlank())Text(importStatus)
    val recordings=remember(recordingsVersion){store.rows("SELECT title,duration_ms,status,digest,(SELECT COUNT(*) FROM recording_scenes WHERE recording=g.digest) FROM guide_recordings g ORDER BY imported_at DESC")}
    if(push){
        val groups=remember(recordingsVersion){store.rows("SELECT recording,chapter,stage,count(*) FROM recording_scenes GROUP BY recording,chapter,stage ORDER BY chapter,stage").groupBy{it[0]}}
        for(r in recordings)key(r[3]){
            val stages=groups[r[3]].orEmpty()
            val first=stages.firstOrNull()?.get(2)?.toIntOrNull()
            val last=stages.lastOrNull()?.get(2)?.toIntOrNull()
            val title=if(first==null || last==null)"待分析" else "第"+stages.first()[1]+"章  ·  "+first+(if(first==last)"" else "–"+last)+"关"
            var show by remember{mutableStateOf(false)}
            Card(Modifier.fillMaxWidth()){
                Column(Modifier.padding(12.dp)){
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.tataassistant.app.R.drawable.tt_firefox),null,Modifier.size(36.dp))
                        Text(title,modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                        TextButton(onClick={show=!show}){Text(if(show)"收起" else "展开")}
                    }
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Text(r[4]+" 套  ·  "+(r[1].toLong()/1000)+" 秒",Modifier.weight(1f))
                        FilledTonalButton(enabled=!recordingBusy,onClick={retry(r[3])}){Text("分析录像")}
                    }
                    if(show){
                        Text(r[0],style=MaterialTheme.typography.bodySmall)
                        if(stages.isNotEmpty()){
                            Text("换阵起始关",style=MaterialTheme.typography.titleSmall)
                            Text(stages.joinToString("、"){it[2]+if(it[3]=="1")"" else "（"+it[3]+"套）"})
                        }
                        Text(r[2],style=MaterialTheme.typography.bodySmall)
                        TextButton(enabled=!recordingBusy,onClick={chapterText="";pendingKey=r[3]}){Text("指定章节分析")}
                    }
                }
            }
        }
        return
    }
    Text("本机录屏  ·  "+recordings.size+" 条",style=MaterialTheme.typography.titleMedium)
    for(r in recordings) key(r[3]){
        var shown by remember {mutableStateOf(r[3]==recordings.firstOrNull()?.get(3))}
        Card(modifier=Modifier.fillMaxWidth()){
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Text(r[0],style=MaterialTheme.typography.titleSmall)
        Text((r[1].toLong()/1000).toString()+" 秒  ·  "+r[4]+" 段攻略",color=MaterialTheme.colorScheme.primary)
        Text(r[2],maxLines=if(shown)Int.MAX_VALUE else 1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        TextButton(onClick={shown=!shown}){Text(if(shown)"收起详情" else "展开详情与操作")}
        if(shown){
        TextButton(enabled=!recordingBusy,onClick={retry(r[3])}){Text("分析录屏")}
        TextButton(enabled=!recordingBusy,onClick={chapterText="";pendingKey=r[3]}){Text("手动填写章节并分析")}
        TextButton(enabled = !recordingBusy, onClick = { deleteTarget = r }) { Text("删除录屏和记录", color = MaterialTheme.colorScheme.error) }
        for(s in remember(recordingsVersion,r[3]){store.rows("SELECT id,chapter,stage,start_ms,end_ms,reference_frame FROM recording_scenes WHERE recording=? ORDER BY start_ms",r[3])}){
            var expanded by remember(recordingsVersion,s[0]){mutableStateOf(false)}
            TextButton(onClick={expanded=!expanded}){Text("第${s[1]}章第${s[2]}关 · ${s[3].toLong()/1000}～${s[4].toLong()/1000}秒 · 查看站位")}
            if(expanded && s[5].isNotBlank()) Text("站位来源：已核对的攻略原图，25 格画面比对通过")
            if(expanded){
                val cells=remember(s[0],recordingsVersion){store.rows("SELECT slot,forms.name FROM recording_cells LEFT JOIN forms ON forms.id=recording_cells.form WHERE scene=? ORDER BY slot",s[0]).associate{it[0].toInt() to it[1]}}
                Text("上阵 "+cells.size+" / 15   ·   待核 "+cells.values.count{it.isBlank()}+" 格")
                PositionGrid(cells)
            }
        }
        }
        }
        }
    }
    var home by remember {mutableStateOf("https://space.bilibili.com/3707003878771563/lists")}
    var revision by remember {mutableIntStateOf(0)}
    var busy by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf("")}
    var open by remember {mutableStateOf(false)}
    TextButton(onClick={open=!open}){Text(if(open)"收起 B 站攻略采集" else "B 站攻略采集")}
    if(!open)return
    val scope=rememberCoroutineScope()
    fun work(action:()->String){if(busy)return;busy=true;scope.launch {
        try{message=withContext(Dispatchers.IO){action()};revision++}
        catch(e:Exception){message="未完成："+e.localizedMessage}
        finally{busy=false}
    }}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)work{
            val input=store.context.contentResolver.openInputStream(uri)?:error("无法打开报告")
            val report=input.bufferedReader().use {reader->
                val buffer=CharArray(8192);val text=StringBuilder()
                while(true){val n=reader.read(buffer);if(n<0)break;require(text.length+n<=8_000_000){"报告超过 8 MB"};text.append(buffer,0,n)}
                JSONObject(text.toString())
            };store.importLearning(report);"报告已保存"
        }
    }
    OutlinedTextField(home,{home=it},label={Text("UP 主主页或 UID")},singleLine=true)
    TextButton(enabled=!busy,onClick={work{
        val report=BiliDirectory.collect(home);store.importLearning(report);report.getString("directory")
    }}){Text(if(busy)"处理中…" else "检查公开目录")}
    TextButton(enabled=!busy,onClick={picker.launch(arrayOf("application/json","text/*","application/octet-stream"))}){Text("导入电脑分析报告")}
    if(message.isNotEmpty())Text(message)
    key(revision){
        for(r in remember {store.rows("SELECT uid,checked,directory FROM bili_channels ORDER BY checked DESC")})Text("UP "+r[0]+" · "+r[1]+"\n目录 "+r[2])
        for(c in remember {store.rows("SELECT c.name,count(m.bv) FROM bili_collections c LEFT JOIN bili_members m ON m.uid=c.uid AND m.collection=c.id GROUP BY c.uid,c.id")})Text(c[0]+" · "+c[1]+" 条")
        val videos=remember {store.rows("""SELECT v.bv,v.title,v.status,v.media,count(s.id),v.description,v.published,v.duration
            FROM bili_videos v LEFT JOIN bili_scenes s ON s.bv=v.bv GROUP BY v.bv ORDER BY v.priority DESC,v.bv""")}
        for(v in videos){Text(v[1]+" · "+v[2]+"\n"+v[0]+" · "+v[4]+" 个画面片段\n"+v[3].ifBlank{"尚未验证画面"})
            if(v[5].isNotBlank())Text(v[5])
        }
    }
}

@Composable
internal fun LearningEvidence(store:CampaignStore,stage:String) {
    val scenes=remember(stage){store.rows("SELECT id,bv,evidence_sec,begin_sec,end_sec FROM bili_scenes WHERE guide_stage=? ORDER BY begin_sec",stage)}
    if(scenes.isEmpty())return
    var open by remember(stage){mutableStateOf(false)}
    TextButton(onClick={open=!open}){Text(if(open)"收起机器识别结果" else "机器识别结果 · ${scenes.size} 个片段")}
    if(open)for(s in scenes){
        Text(s[1]+" · "+s[3]+"～"+s[4]+" 秒 · 取证 "+s[2]+" 秒")
        val towers=remember(s[0]){store.rows("SELECT r,c,name FROM bili_towers t LEFT JOIN forms f ON f.id=t.candidate WHERE scene=? ORDER BY r,c",s[0])}
        Text("塔塔候选　"+towers.joinToString("、"){it[0]+"行"+it[1]+"列 "+it[2].ifBlank{"待确认"}})
        val foes=remember(s[0]){store.rows("SELECT name,element,kind,count(*) FROM bili_foes b LEFT JOIN enemies e ON e.id=b.candidate WHERE scene=? GROUP BY b.candidate",s[0])}
        Text("图标候选　"+foes.joinToString("、"){it[0].ifBlank{"待确认"}+" "+it[1]+" "+it[2]+" ×"+it[3]})
    }
}

