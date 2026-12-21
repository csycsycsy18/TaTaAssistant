package com.tataassistant.app.reference

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.AtomicFile
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

internal data class ProfileRow(val key: String, val name: String, val status: String,
    val formId: String?, val color: String, val health: Long?, val defense: Long?, val damage: Long?)

internal data class FormDetail(val species: String, val stage: Int, val element: String, val role: String,
    val method: String?, val range: String?, val skill: String?, val description: String?,
    val advanced: String, val image: ByteArray?, val source: String)

internal object ReferenceStore {
    private val worker = Executors.newSingleThreadExecutor()
    private var handle: SQLiteDatabase? = null

    @Synchronized
    internal fun database(context: Context): SQLiteDatabase {
        handle?.let { return it }
        val file = File(context.noBackupFilesDir, "tatadex-v1.sqlite")
        if (!file.exists()) {
            val pending = File(file.parentFile, file.name + ".tmp")
            context.assets.open("tatadex.sqlite").use { input ->
                pending.outputStream().use { out -> input.copyTo(out); out.fd.sync() }
            }
            check(pending.renameTo(file))
        }
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).also {
            it.setForeignKeyConstraintsEnabled(true)
            handle = it
        }
    }

    fun refreshLater(context: Context) {
        val app = context.applicationContext
        worker.execute { runCatching { refresh(app) }.onFailure { Log.e("TataDex", "匹配索引更新失败", it) } }
    }

    private data class Form(val id: String, val stage: Int)
    private data class Sample(val key: String, val session: String, val json: JSONObject, val reviewed: Boolean)
    private fun JSONObject.value(key: String): String? = optString(key).trim().takeUnless { it.isBlank() || it == "null" }
    private fun JSONObject.stat(key: String): Long? = value(key)?.toLongOrNull()?.takeIf { it >= 0 }

    private fun samples(context: Context): List<Sample> {
        val root = File(context.noBackupFilesDir, "scans")
        return root.listFiles().orEmpty().flatMap { session ->
            session.listFiles().orEmpty().mapNotNull { folder ->
                val file = File(folder, "record.json")
                if (!file.isFile) return@mapNotNull null
                val raw = JSONObject(file.readText())
                val overlay = try {
                    JSONObject(String(AtomicFile(File(folder, "catalog.json")).readFully(), Charsets.UTF_8))
                } catch (_: java.io.FileNotFoundException) { null }
                val data = overlay ?: raw
                val trusted = overlay != null && data.value("status") in setOf("visually_transcribed","user_reviewed")
                Sample(session.name + "/" + folder.name, session.name, data, trusted)
            }
        }
    }

    @Synchronized
    fun refresh(context: Context) {
        val db = database(context)
        val names = mutableMapOf<String, MutableList<Form>>()
        db.rawQuery("SELECT id,name,stage FROM forms", null).use { c ->
            while (c.moveToNext()) names.getOrPut(c.getString(1)) { mutableListOf() }
                .add(Form(c.getString(0), c.getInt(2)))
        }
        val rows = samples(context)
        val colors = setOf("彩色","红色","金色","紫色","蓝色")
        val confirmed = mutableMapOf<String, MutableSet<String>>()
        rows.filter { it.reviewed }.forEach { sample ->
            val name = sample.json.value("identity")
            val color = sample.json.value("evolutionColorCandidate")
            if (name != null && color != null && color in colors && names[name]?.size == 1)
                confirmed.getOrPut(name) { mutableSetOf() }.add(color)
        }
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM observations")
            db.compileStatement("INSERT INTO observations VALUES (?,?,?,?,?,?,?,?,?,?,?)").use { insert ->
                for (row in rows) {
                    val j = row.json
                    val name = j.value("identity")
                    val form = name?.let { names[it]?.singleOrNull() }
                    val hint = j.value("form")
                    val color = j.value("evolutionColorCandidate")
                    val stage = hint?.let { Regex("""(?:第)?([1-9])\s*阶""").matchEntire(it)?.groupValues?.get(1)?.toInt() }
                    val verdict = when {
                        form == null -> "待确认：名字缺失、重名或来源未收录"
                        hint != null && hint != form.id && hint != name && hint != color && stage != form.stage -> "待确认：形态不一致"
                        color != null && confirmed[name]?.let { it.size != 1 || color !in it } == true -> "待确认：颜色冲突"
                        stage == form.stage || hint == form.id -> "已匹配"
                        color != null && confirmed[name] == setOf(color) -> "已匹配"
                        else -> "待确认：缺少经核对的形态依据"
                    }
                    val fields = listOf(row.key,row.session,j.getLong("timestamp"),name,hint,color,j.stat("health"),
                        j.stat("defense"),j.stat("damage"),form?.id?.takeIf { verdict == "已匹配" },verdict)
                    insert.clearBindings()
                    fields.forEachIndexed { i,v -> when(v) {
                        null -> insert.bindNull(i+1)
                        is Long -> insert.bindLong(i+1,v)
                        else -> insert.bindString(i+1,v.toString())
                    } }
                    insert.executeInsert()
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun sessions(context: Context): List<Pair<String,Int>> = database(context).rawQuery(
        "SELECT session,count(*) FROM observations GROUP BY session ORDER BY max(time_ms) DESC",null).use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0) to c.getInt(1)) }
    }

    fun rows(context: Context,session: String): List<ProfileRow> = database(context).rawQuery(
        "SELECT id,name,status,form_id,color,health,defense,damage FROM observations WHERE session=? ORDER BY time_ms,id",
        arrayOf(session)).use { c -> buildList {
        fun number(i:Int) = if(c.isNull(i)) null else c.getLong(i)
        while(c.moveToNext()) add(ProfileRow(c.getString(0),c.getString(1) ?: "未识别",c.getString(2),
            c.getString(3),c.getString(4) ?: "待确认",number(5),number(6),number(7)))
    } }

    fun detail(context: Context,id: String): FormDetail? = database(context).rawQuery(
        "SELECT species_id,stage,element,role,attack_method,attack_range,skill,skill_detail,advanced_skills,portrait,source FROM forms WHERE id=?",
        arrayOf(id)).use { c -> if (!c.moveToFirst()) null else FormDetail(c.getString(0),c.getInt(1),
            c.getString(2),c.getString(3),c.getString(4),c.getString(5),c.getString(6),c.getString(7),
            c.getString(8),c.getBlob(9),c.getString(10)) }
}
