package com.tataassistant.app

import android.os.Bundle
import android.util.AtomicFile
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tataassistant.app.ui.theme.TaTaAssistantTheme
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private fun request(path:String,body:String?=null):String {
    val c=URL("http://127.0.0.1:8012/api/"+path).openConnection() as HttpURLConnection
    try {
        c.connectTimeout=3500
        c.readTimeout=6000
        c.instanceFollowRedirects=false
        if(body!=null){
            c.requestMethod="POST"
            c.doOutput=true
            c.setRequestProperty("Content-Type","application/json")
            c.outputStream.use{it.write(body.toByteArray())}
        }
        check(c.responseCode==200){"服务返回 "+c.responseCode}
        return c.inputStream.bufferedReader().use { it.readText() }
    } finally { c.disconnect() }
}
private data class Shared(val id:Int,val chapter:Int,val start:Int,val end:Int,val cells:Map<Int,String>)
private fun parse(raw:String):List<Shared>{
    val root=JSONObject(raw)
    val forms=root.getJSONObject("forms")
    val rows=root.getJSONArray("rows")
    return List(rows.length()){ index ->
        val r=rows.getJSONObject(index)
        val cells=r.getJSONArray("cells")
        require(r.getBoolean("published") && cells.length()==25)
        val names=(0..24).filterNot{cells.isNull(it)}.associateWith{
            forms.getJSONArray(cells.getString(it)).getString(0)
        }
        require(names.size in 1..15)
        Shared(r.getInt("id"),r.getInt("chapter"),r.getInt("start"),r.getInt("end"),names)
    }
}
@Composable
internal fun PositionGrid(cells:Map<Int,String>,selected:Int=-1,choose:((Int)->Unit)?=null){
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
        repeat(5){y->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                repeat(5){x->
                    val i=y*5+x
                    val label=cells[i]
                    val scheme=MaterialTheme.colorScheme
                    val bg=when{
                        selected==i -> scheme.primary
                        label==null -> scheme.surfaceVariant
                        label.isBlank() -> scheme.errorContainer
                        else -> scheme.primaryContainer
                    }
                    Surface(color=bg,shape=RoundedCornerShape(9.dp),modifier=Modifier.weight(1f).fillMaxHeight().heightIn(min=50.dp).then(
                        if(choose==null) Modifier else Modifier.clickable{choose(i)})){
                        Box(Modifier.padding(3.dp),contentAlignment=androidx.compose.ui.Alignment.Center){
                            Text(label?.ifBlank{"待核"}?:"·",fontSize=12.sp,lineHeight=15.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}
class SharedGuidesActivity:ComponentActivity(){
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        val file=AtomicFile(File(noBackupFilesDir,"published-v1.json"))
        setContent { TaTaAssistantTheme {
            var rows by remember{mutableStateOf(emptyList<Shared>())}
            var busy by remember{mutableStateOf(true)}
            var msg by remember{mutableStateOf("")}
            var stage by remember{mutableStateOf("")}
            val scope=rememberCoroutineScope()
            LaunchedEffect(Unit){
                rows=withContext(Dispatchers.IO){runCatching{parse(file.readFully().decodeToString())}.getOrDefault(emptyList())}
                busy=false
            }
            fun work(task:suspend ()->String){
                if(busy)return
                busy=true
                msg="正在连接电脑…"
                scope.launch{
                    try{msg=task()}catch(e:Exception){msg="同步或提交未确认，请检查电脑服务和 USB 连接。已保存的攻略仍可查看。"}
                    finally{busy=false}
                }
            }
            Scaffold{pad->
                Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Text("电脑端攻略",style=MaterialTheme.typography.headlineMedium)
                    Text("通过 USB 读取已发布阵容，离线可看。不会覆盖本机录屏或更改自动推关。")
                    Button(enabled=!busy,modifier=Modifier.fillMaxWidth(),onClick={work{
                        rows=withContext(Dispatchers.IO){
                            val raw=JSONObject().put("forms",JSONObject(request("forms"))).put("rows",JSONArray(request("guides"))).toString()
                            val next=parse(raw)
                            val stream=file.startWrite()
                            try{stream.write(raw.toByteArray());file.finishWrite(stream)}
                            catch(e:Exception){file.failWrite(stream);throw e}
                            next
                        }
                        stage=""
                        "同步完成，共 "+rows.size+" 套已发布阵容"
                    }}){Text("同步电脑攻略")}
                    if(msg.isNotBlank())Text(msg)
                    if(rows.isEmpty())Text("暂无已同步攻略。请先在电脑审核台发布，再运行 USB 连接工具。")
                    else OutlinedTextField(stage,{v->if(v.length<=2&&v.all{it.isDigit()})stage=v},label={Text("输入关卡查询")},modifier=Modifier.fillMaxWidth())
                    val visible=rows.filter{stage.isBlank()||(stage.toIntOrNull()?:0) in it.start..it.end}
                    if(rows.isNotEmpty()&&visible.isEmpty())Text("本关暂无已发布攻略")
                    for(g in visible) key(g.id){
                        var slot by remember{mutableIntStateOf(0)}
                        var note by remember{mutableStateOf("")}
                        Card(Modifier.fillMaxWidth()){
                            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                Text("第"+g.chapter+"章  ·  "+g.start+(if(g.start==g.end)"" else "–"+g.end)+"关",style=MaterialTheme.typography.titleMedium)
                                PositionGrid(g.cells,slot){if(!busy)slot=it}
                                val pos="第"+(slot/5+1)+"行第"+(slot%5+1)+"列"
                                OutlinedTextField(note,{if(it.length<=210)note=it},enabled=!busy,label={Text(pos+" · 纠错说明")},modifier=Modifier.fillMaxWidth())
                                Button(enabled=!busy&&note.isNotBlank(),onClick={work{
                                    val payload=JSONObject().put("text",pos+" "+note.trim()).toString()
                                    withContext(Dispatchers.IO){check(JSONObject(request("guides/"+g.id+"/notes",payload)).getBoolean("ok"))}
                                    note=""
                                    "反馈已提交，请在电脑端刷新查看"
                                }}){Text("提交纠错")}
                                if(msg.isNotBlank() && (note.isNotEmpty() || msg.startsWith("反馈")))Text(msg)
                            }
                        }
                    }
                }
            }
        } }
    }
}
