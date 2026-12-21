package com.tataassistant.app

import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.AtomicFile
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.tataassistant.app.ui.theme.TaTaAssistantTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.math.BigDecimal

private data class Entry(val file: File, val data: JSONObject) {
    fun label(key: String): String = if (data.isNull(key)) "" else data.optString(key)
    fun number(key: String): String {
        val value = data.optLong(key, -1)
        if (value < 0) return ""
        if (value < 10000) return value.toString()
        return BigDecimal.valueOf(value, 4).stripTrailingZeros().toPlainString() + "万"
    }
}

private fun loadCatalog(root: File): List<Entry> {
    // Prefer the latest reviewed scan over short calibration or incomplete sessions.
    val sessions = root.listFiles().orEmpty().map { session ->
        session.listFiles().orEmpty().mapNotNull { folder ->
            val record = File(folder, "record.json")
            if (!record.isFile) return@mapNotNull null
            val base = JSONObject(record.readText())
            val verified = AtomicFile(File(folder, "catalog.json"))
            val data = try { JSONObject(String(verified.readFully(), Charsets.UTF_8)) }
                catch (_: java.io.FileNotFoundException) { base }
            Entry(record, data)
        }.sortedBy { it.data.getLong("timestamp") }
    }.filter { it.isNotEmpty() }
    val reviewed = sessions.filter { group -> group.any { it.label("identity").isNotEmpty() } }
    return reviewed.ifEmpty { sessions }.maxByOrNull { it.last().data.getLong("timestamp") }.orEmpty()
}

class CatalogActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TaTaAssistantTheme {
                var entries by remember { mutableStateOf(emptyList<Entry>()) }
                var selected by rememberSaveable { mutableStateOf<String?>(null) }
                var error by remember { mutableStateOf("") }
                var loading by remember { mutableStateOf(true) }
                LaunchedEffect(Unit) {
                    runCatching { withContext(Dispatchers.IO) { loadCatalog(File(noBackupFilesDir, "scans")) } }
                        .onSuccess { entries = it }.onFailure { error = "读取图鉴失败" }
                    loading = false
                }
                val item = entries.find { it.file.path == selected }
                BackHandler(item != null) { selected = null }
                Scaffold { padding ->
                    Column(Modifier.padding(padding).padding(16.dp)) {
                        if (item == null) {
                            FeatureHeader("我的塔塔","本机图鉴  ·  ${entries.size} 只",R.drawable.tt_cheerspring)
                            if (loading) Text("正在读取…")
                            else if (entries.isEmpty()) Text(error.ifEmpty { "暂无扫描记录" })
                            LazyColumn {
                                itemsIndexed(entries, key = { _, e -> e.file.path }) { index, e ->
                                    ListItem(
                                        leadingContent={Portrait(File(e.file.parentFile,"frame.png").path)},
                                        headlineContent = { Text("${index + 1}. " + e.label("identity").ifEmpty { "待核对" }) },
                                        supportingContent = { Column{
                                            Text(e.label("evolutionColorCandidate")+" · 伤害 "+e.number("damage"),style=MaterialTheme.typography.bodySmall)
                                            Text("生命 "+e.number("health")+"  防御 "+e.number("defense"),style=MaterialTheme.typography.bodySmall)
                                        } },
                                        trailingContent = { TextButton({ selected = e.file.path }) { Text("查看") } }
                                    )
                                    HorizontalDivider()
                                }
                            }
                        } else key(item.file.path) {
                            CatalogDetail(item, onBack = { selected = null }) { updated ->
                                com.tataassistant.app.reference.ReferenceStore.refreshLater(this@CatalogActivity)
                                entries = entries.map { if (it.file == updated.file) updated else it }
                                selected = null
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogDetail(item: Entry, onBack: () -> Unit, saved: (Entry) -> Unit) {
    var name by rememberSaveable { mutableStateOf(item.label("identity")) }
    var color by rememberSaveable { mutableStateOf(item.label("evolutionColorCandidate")) }
    var damage by rememberSaveable { mutableStateOf(item.number("damage")) }
    var health by rememberSaveable { mutableStateOf(item.number("health")) }
    var defense by rememberSaveable { mutableStateOf(item.number("defense")) }
    var error by remember { mutableStateOf("") }
    val bitmap by produceState<android.graphics.Bitmap?>(null, item.file.path) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(File(item.file.parentFile, "frame.png").path,
            BitmapFactory.Options().apply { inSampleSize = 2 }) }
    }
    fun parse(text: String): Long {
        val raw = text.trim()
        val value = raw.removeSuffix("万").toBigDecimal().movePointRight(if (raw.endsWith("万")) 4 else 0)
        return value.longValueExact().also { require(it >= 0) }
    }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onBack) { Text("返回图鉴") }
        bitmap?.let { Image(it.asImageBitmap(), "原始详情截图", Modifier.fillMaxWidth().height(360.dp)) }
        OutlinedTextField(name, { name = it }, label = { Text("名字") }, singleLine = true)
        OutlinedTextField(color, { color = it }, label = { Text("进化颜色") }, singleLine = true)
        OutlinedTextField(damage, { damage = it }, label = { Text("伤害") }, singleLine = true)
        OutlinedTextField(health, { health = it }, label = { Text("生命") }, singleLine = true)
        OutlinedTextField(defense, { defense = it }, label = { Text("防御") }, singleLine = true)
        if (error.isNotEmpty()) Text(error)
        Button({
            runCatching {
                require(name.isNotBlank() && color in listOf("彩色","红色","金色","紫色","蓝色"))
                val data = JSONObject(item.data.toString()).put("identity", name.trim()).put("evolutionColorCandidate", color)
                    .put("damage", parse(damage)).put("health", parse(health)).put("defense", parse(defense))
                    .put("status", "user_reviewed")
                val file = AtomicFile(File(item.file.parentFile, "catalog.json"))
                val stream = file.startWrite()
                try { stream.write(data.toString().toByteArray()); file.finishWrite(stream) }
                catch (e: Exception) { file.failWrite(stream); throw e }
                Entry(item.file, data)
            }.onSuccess(saved).onFailure { error = "保存失败，请检查名字、颜色、数值和存储空间" }
        }) { Text("保存修正") }
    }
}


