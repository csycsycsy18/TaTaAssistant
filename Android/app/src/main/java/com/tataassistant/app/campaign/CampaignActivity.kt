package com.tataassistant.app.campaign

import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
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

class CampaignActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TaTaAssistantTheme {
            var db by remember { mutableStateOf<CampaignStore?>(null) }
            var message by remember { mutableStateOf("正在打开资料库…") }
            LaunchedEffect(Unit) {
                runCatching { withContext(Dispatchers.IO) { CampaignStore(this@CampaignActivity) } }
                    .onSuccess { db=it }.onFailure { message="资料库打开失败：" + it.localizedMessage }
            }
            Scaffold { p -> Column(Modifier.padding(p).padding(12.dp)) {
                db?.let { Library(it,intent.getBooleanExtra("guides",false)) } ?: Text(message)
            } }
        } }
    }
}

@Composable
private fun Action(label:String, click:()->Unit) { TextButton(onClick=click) { Text(label) } }

private data class Editor(val title:String,val labels:List<String>,val initial:List<String>,val save:(List<String>)->Unit)

@Composable
private fun Library(db:CampaignStore,guides:Boolean) {
    var enemy by remember { mutableStateOf("") }
    var guide by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("普通") }
    var revision by remember { mutableIntStateOf(0) }
    var edit by remember { mutableStateOf<Editor?>(null) }
    fun form(title:String,labels:List<String>,initial:List<String> = emptyList(),save:(List<String>)->Unit) {
        edit=Editor(title,labels,initial,save)
    }
    fun back() { when { stage!="" -> stage=""; guide!="" -> guide=""; else -> enemy="" } }
    BackHandler(enemy!="" || guide!="") { back() }
    key(enemy,guide,stage,filter,revision) {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            if(enemy!="" || guide!="") Action("返回上一级") { back() }
            when {
                enemy!="" -> {
                    val e=remember { db.rows("SELECT e.name,e.kind,e.element,e.portrait,e.range_rating,e.speed_rating,e.mechanism,s.label,s.url,s.status FROM enemies e JOIN campaign_sources s ON e.source=s.id WHERE e.id=?",enemy).single() }
                    Text(e[0],style=MaterialTheme.typography.headlineSmall)
                    val image=remember { db.context.assets.open(e[3]).use { BitmapFactory.decodeStream(it) } }
                    image?.let { Image(it.asImageBitmap(),e[0],Modifier.size(128.dp)) }
                    Text("${e[1]} · ${e[2]}　射程评级 ${e[4].ifBlank{"未知"}}　移速评级 ${e[5].ifBlank{"未知"}}")
                    for(s in remember { db.rows("SELECT name,description,initial_cooldown,cooldown,verified_period_seconds FROM enemy_skills WHERE enemy=?",enemy) }) {
                        Text(s[0],style=MaterialTheme.typography.titleMedium); Text(s[1])
                        Text("初始冷却 ${s[2].ifBlank{"未知"}}　冷却 ${s[3].ifBlank{"未知"}}　实测周期 ${s[4].ifBlank{"待确认"}}")
                    }
                    Text("特殊机制　"+e[6].ifBlank{"待实战核对"})
                    Text(e[7]+" · "+e[9]+"\n"+e[8])
                    Action("添加实战观察") { form("实战观察",listOf("观察到的机制或行为","来源","视频链接或时间点（选填）")) { db.note(enemy,it) } }
                    for(n in remember { db.rows("SELECT observation,b.status,label,url FROM battle_notes b JOIN campaign_sources s ON s.id=b.source WHERE enemy=?",enemy) }) Text(n.filter(String::isNotBlank).joinToString(" · "))
                    Text("出现于攻略")
                    for(g in remember { db.rows("SELECT g.id,g.title,gs.id,gs.stage FROM stage_enemies se JOIN guide_stages gs ON gs.id=se.stage JOIN guides g ON g.id=gs.guide WHERE se.enemy=?",enemy) }) {
                        Action(g[1]+" · 第"+g[3]+"关") { guide=g[0]; stage=g[2]; enemy="" }
                    }
                }
                stage!="" -> {
                    val r=remember { db.rows("SELECT stage,result,tactics FROM guide_stages WHERE id=?",stage).single() }
                    Text("第"+r[0]+"关",style=MaterialTheme.typography.headlineSmall)
                    Text("结果　"+r[1].ifBlank{"待确认"}+"\n操作与首领应对　"+r[2].ifBlank{"待确认"})
                    Action("编辑结果与操作") { form("编辑关卡",listOf("结果（成功 / 失败）","特殊操作或首领技巧"),r.drop(1)) { db.outcome(stage,it[0],it[1]) } }
                    val foes=remember { db.rows("SELECT name FROM enemies JOIN stage_enemies ON enemy=enemies.id WHERE stage=?",stage) }
                    Text("敌人组合　"+foes.joinToString("、"){it[0]}.ifBlank{"待确认"})
                    Action("关联已核对的敌人") { form("关联敌人",listOf("图鉴中的敌人全名")) { db.enemy(stage,it[0]) } }
                    val members=remember { db.rows("SELECT seen_name,position_note,m.role,replacement,observed_build,m.status,a.attack_name,m.id FROM formation_members m JOIN guide_stages s ON m.formation=s.formation LEFT JOIN campaign_attacks a ON a.id=m.form WHERE s.id=?",stage) }
                    LearningEvidence(db,stage)
                    GuideFrames(db,stage)
                    Text("手动核对的阵容",style=MaterialTheme.typography.titleMedium)
                    if(members.isEmpty()) Text("暂无人工确认成员")
                    for(m in members) Text(m[0]+" · "+m[5]+"\n站位 "+m[1].ifBlank{"待确认"}+"　定位 "+m[2].ifBlank{"待确认"}+"\n推图攻击 "+m[6].ifBlank{"待确认"}+"　攻略养成 "+m[4].ifBlank{"未知"}+"\n替换建议 "+m[3].ifBlank{"待补充"})
                    for(m in members) Action("核对或修改 · "+m[0]) {
                        form("核对成员",listOf("塔塔名称","站位或格号","战术作用","替换建议","视频中的养成","确认身份后填「已核对」"),
                            m.take(5)+if(m[5]=="身份已核对") "已核对" else "") { db.member(stage,it,m[7]) }
                    }
                    Action("添加阵容成员") { form("添加成员",listOf("画面中的塔塔名称","站位或格号（选填）","战术作用","替换条件或建议","视频中的等级、品质或进化形态","确认身份后填「已核对」")) { db.member(stage,it) } }
                }
                guide!="" -> {
                    val g=remember { db.rows("SELECT title,chapter,first_stage,last_stage,conditions,g.status,label,url,s.status FROM guides g JOIN campaign_sources s ON s.id=g.source WHERE g.id=?",guide).single() }
                    Text(g[0],style=MaterialTheme.typography.headlineSmall); Text("第${g[1]}章 · ${g[2]}～${g[3]}关　${g[5]}")
                    Text(g[6]+" · "+g[8]+"\n"+g[7]); Text("适用条件　"+g[4].ifBlank{"待确认"})
                    Action("编辑适用条件与核验状态") { form("核对攻略",listOf("适用条件","状态（待确认 / 部分核对 / 已核对）"),g.slice(4..5)) { db.review(guide,it[0],it[1]) } }
                    Action("编辑攻略来源") { form("攻略来源",listOf("来源","视频链接"),g.slice(6..7)) { db.source(guide,it[0],it[1]) } }
                    for(s in remember { db.rows("SELECT id,stage,result FROM guide_stages WHERE guide=? ORDER BY stage",guide) }) Action("第"+s[1]+"关 · "+s[2].ifBlank{"待确认"}) { stage=s[0] }
                }
                guides -> {
                    val host=androidx.compose.ui.platform.LocalContext.current
                    TextButton(onClick={(host as? android.app.Activity)?.finish()}){Text("‹  返回首页")}
                    com.tataassistant.app.FeatureHeader("攻略案例库","录屏管理  ·  站位核对",com.tataassistant.app.R.drawable.tt_cheerspring)
                    LearningPage(db)
                    Action("添加新攻略") { form("新攻略",listOf("标题","来源或作者","章节","起始关","结束关","视频链接","适用条件")) { db.guide(it) } }
                    for(g in remember { db.rows("SELECT id,title FROM guides ORDER BY id DESC") }) Action(g[1]) { guide=g[0] }
                }
                else -> {
                    com.tataassistant.app.FeatureHeader("臭臭图鉴","技能与实战观察",com.tataassistant.app.R.drawable.tt_armorjaw)
                    Row { for(k in listOf("普通","首领")) Action(k) { filter=k } }
                    for(e in remember { db.rows("SELECT id,name,element,portrait FROM enemies WHERE kind=? ORDER BY name",filter) }) {
                        Card(onClick={enemy=e[0]},modifier=Modifier.fillMaxWidth()){
                            Row(Modifier.padding(10.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                com.tataassistant.app.Portrait(e[3],true)
                                Column(Modifier.weight(1f).padding(start=12.dp)){
                                    Text(e[1]+" · "+e[2],style=MaterialTheme.typography.titleMedium)
                                    Text(filter,style=MaterialTheme.typography.bodySmall)
                                }
                                Text("详情 ›")
                            }
                        }
                    }
                }
            }
        }
    }
    edit?.let { d ->
        val fields=remember(d) { mutableStateListOf<String>().also { f -> d.labels.indices.forEach { f.add(d.initial.getOrElse(it){""}) } } }
        var error by remember(d) { mutableStateOf("") }
        AlertDialog(onDismissRequest={edit=null},title={Text(d.title)},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for(i in d.labels.indices) OutlinedTextField(fields[i],{fields[i]=it},label={Text(d.labels[i])})
                if(error.isNotBlank()) Text(error)
            }
        },confirmButton={Action("保存") { runCatching {d.save(fields.map(String::trim))}.onSuccess {revision++;edit=null}.onFailure {error=it.localizedMessage ?: "保存失败"} }},dismissButton={Action("取消"){edit=null}})
    }
}


@Composable
private fun GuideFrames(db:CampaignStore,stage:String) {
    val frames=remember(stage) {
        db.rows("SELECT f.id,f.seconds,f.asset,f.note FROM guide_frames f JOIN guide_stages s ON s.guide=f.guide AND s.stage BETWEEN f.first_stage AND f.last_stage WHERE s.id=? ORDER BY f.seconds",stage)
    }
    for(frame in frames) {
        Text("视频布阵 · "+frame[1]+"秒",style=MaterialTheme.typography.titleMedium)
        Text(frame[3])
        var configure by remember(frame[0]) { mutableStateOf(false) }
        Action("按这张攻略布阵") { configure=true }
        if(configure) {
            val rows=remember(frame[0]) { db.rows("""SELECT f.name,c.board_row,c.board_col FROM frame_candidates c
                JOIN forms f ON f.id=c.form WHERE c.frame=? ORDER BY c.board_row,c.board_col""",frame[0]) }
            val plan=rows.mapNotNull { row ->
                val r=row[1].toIntOrNull();val c=row[2].toIntOrNull()
                if(r!=null && c!=null && r in 1..5 && c in 1..5) com.tataassistant.app.scan.GuideSlot(row[0],r,c) else null
            }
            val prefs=db.context.getSharedPreferences("guide_placement",0)
            var target by remember { mutableStateOf(prefs.getString("target","").orEmpty()) }
            var note by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest={configure=false},title={Text("核对攻略站位")},text={
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("请核对以下攻略候选。进入游戏布阵页后标定棋盘，点选对应卡牌，由助手拖到指定格。")
                    for(slot in plan) Text("第${slot.row}行第${slot.col}列　${slot.name}")
                    if(rows.size>plan.size) Text("另有 ${rows.size-plan.size} 个候选缺少坐标")
                    OutlinedTextField(target,{target=it},label={Text("游戏包名")},singleLine=true)
                    Action("打开无障碍设置"){db.context.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))}
                    Text(note)
                }
            },confirmButton={Action("确认并启用本次布阵"){
                val service=com.tataassistant.app.scan.ArrowService.connected
                when {
                    plan.isEmpty()->note="该画面暂无明确站位"
                    !target.trim().matches(Regex("""[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+""")) || target.trim()==db.context.packageName->note="请填写游戏包名"
                    service==null->note="请先开启助手无障碍服务"
                    else->{prefs.edit().putString("target",target.trim()).apply();service.prepareGuide(target.trim(),plan);configure=false}
                }
            }},dismissButton={Action("取消"){configure=false}})
        }
        val picture=remember(frame[2]) { db.context.assets.open(frame[2]).use { BitmapFactory.decodeStream(it) } }
        picture?.let { Image(it.asImageBitmap(),"攻略画面，含敌人组合及站位",Modifier.fillMaxWidth().height(360.dp)) }
        var expanded by remember(frame[0]) { mutableStateOf(false) }
        Action(if(expanded) "收起图鉴对照" else "查看图鉴候选与账号形态") { expanded = !expanded }
        if(expanded) {
            val candidates=remember(frame[0]) {
                db.rows("""SELECT CASE WHEN c.board_row IS NULL THEN c.position ELSE '第' || c.board_row || '行第' || c.board_col || '列' END,f.name,f.stage,
                    (SELECT p.name || '（第' || p.stage || '阶，批次 ' || substr(p.session,1,8) || '）' FROM player_profiles p WHERE p.species_id=f.species_id ORDER BY p.time_ms DESC LIMIT 1),
                    (SELECT description FROM form_attack_reach WHERE form=f.id AND status='已核对' ORDER BY id DESC LIMIT 1)
                    FROM frame_candidates c JOIN forms f ON c.form=f.id WHERE c.frame=? ORDER BY c.board_row,c.board_col,c.rowid""",frame[0])
            }
            for(c in candidates) Text(c[0]+" · 候选 "+c[1]+"（第"+c[2]+"阶）\n同进化线最近匹配："+c[3].ifBlank{"暂无记录"}+"\n该攻略形态普通攻击范围："+c[4].ifBlank{"待核对"})
        }
    }
}
