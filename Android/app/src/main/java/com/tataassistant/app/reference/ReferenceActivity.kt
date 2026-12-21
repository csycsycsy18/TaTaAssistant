package com.tataassistant.app.reference

import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.tataassistant.app.ui.theme.TaTaAssistantTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

class ReferenceActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TaTaAssistantTheme { Screen() } }
    }

    @Composable
    private fun Screen() {
        var sessions by remember { mutableStateOf(emptyList<Pair<String,Int>>()) }
        var session by remember { mutableStateOf("") }
        var rows by remember { mutableStateOf(emptyList<ProfileRow>()) }
        var selected by remember { mutableStateOf<ProfileRow?>(null) }
        var message by remember { mutableStateOf("正在匹配本机扫描资料…") }
        var menu by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            runCatching { withContext(Dispatchers.IO) {
                ReferenceStore.refresh(this@ReferenceActivity)
                ReferenceStore.sessions(this@ReferenceActivity)
            } }.onSuccess {
                sessions = it
                session = it.maxByOrNull { batch -> batch.second }?.first.orEmpty()
                message = if (it.isEmpty()) "暂无已保存扫描" else ""
            }.onFailure { message = "资料库读取失败：" + it.localizedMessage }
        }
        LaunchedEffect(session) {
            if (session.isNotEmpty()) rows = withContext(Dispatchers.IO) { ReferenceStore.rows(this@ReferenceActivity,session) }
        }
        val current = selected
        BackHandler(current != null) { selected = null }
        Scaffold { padding -> Column(Modifier.padding(padding).padding(16.dp)) {
            Text("塔塔资料匹配", style=MaterialTheme.typography.headlineSmall)
            if(message.isNotEmpty()) Text(message)
            if(current == null) {
                Box {
                    TextButton({menu=true},enabled=sessions.isNotEmpty()) {
                        Text("切换扫描批次 · " + session.take(8))
                    }
                    DropdownMenu(menu,{menu=false}) {
                        sessions.forEach { (id,n) -> DropdownMenuItem(text={Text("${id.take(8)} · ${n} 只")},
                            onClick={session=id; menu=false}) }
                    }
                }
                val matched = rows.count { it.formId != null }
                Text("已匹配 $matched 只 · 待确认 ${rows.size-matched} 只")
                LazyColumn { items(rows,key={it.key}) { row ->
                    ListItem(headlineContent={ Text(row.name) },supportingContent={Text(row.status)},
                        modifier=Modifier.clickable { selected=row })
                    HorizontalDivider()
                } }
            } else Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                TextButton({selected=null}) { Text("返回列表") }
                Text(current.name,style=MaterialTheme.typography.titleLarge)
                Text(current.status)
                Text("本次扫描 · ${current.color}\n生命 ${current.health ?: "待确认"}　防御 ${current.defense ?: "待确认"}　伤害 ${current.damage ?: "待确认"}")
                val id=current.formId
                if(id!=null) {
                    val detail by produceState<FormDetail?>(null,id) {
                        value=withContext(Dispatchers.IO){ReferenceStore.detail(this@ReferenceActivity,id)}
                    }
                    detail?.let { f ->
                        val bitmap=remember(id,f){f.image?.let { BitmapFactory.decodeByteArray(it,0,it.size) }}
                        bitmap?.let { Image(it.asImageBitmap(),current.name,Modifier.size(130.dp)) }
                        Text("身份 ${f.species}　形态 $id（第 ${f.stage} 阶）")
                        Text("属性 ${f.element}　定位 ${f.role}")
                        Text("攻击方式 ${f.method ?: "来源未列明"}　攻击范围 ${f.range ?: "来源未列明"}")
                        Text(f.skill ?: "技能待补充",style=MaterialTheme.typography.titleMedium)
                        Text(f.description.orEmpty())
                        val advanced = remember(f.advanced) { JSONArray(f.advanced) }
                        if (advanced.length()>0) Text("臭潮来袭进阶技能",style=MaterialTheme.typography.titleMedium)
                        for (i in 0 until advanced.length()) {
                            val skill=advanced.getJSONObject(i)
                            Text("Lv ${skill.getInt("level")} · ${skill.getString("name")}　${skill.getString("description")}")
                        }
                        Text("资料来源：TataDex\n${f.source}")
                    }
                }
            }
        } }
    }
}
