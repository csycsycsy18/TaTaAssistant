package com.tataassistant.app.campaign

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.tataassistant.app.reference.ReferenceStore

internal class CampaignStore(val context: Context) {
    private val db = ReferenceStore.database(context)
    init {
        db.beginTransaction()
        try {
            if (rows("SELECT name FROM sqlite_master WHERE name='campaign_version'").isEmpty()) {
                for (asset in listOf("schema", "seed")) {
                    context.assets.open("campaign/$asset.sql").bufferedReader().useLines { lines ->
                        lines.filter { it.isNotBlank() }.forEach { db.execSQL(it) }
                    }
                }
            }
            if (rows("SELECT version FROM campaign_version WHERE version=2").isEmpty()) {
                context.assets.open("campaign/guide32.sql").bufferedReader().useLines { lines ->
                    lines.filter { it.isNotBlank() }.forEach { db.execSQL(it) }
                }
            }
            if (rows("SELECT version FROM campaign_version WHERE version=3").isEmpty()) {
                db.execSQL("INSERT OR IGNORE INTO frame_candidates(frame,position,form) VALUES(38,'第二排第1列','zapantler')")
                db.execSQL("INSERT INTO campaign_version VALUES(3)")
            }
            if (rows("SELECT version FROM campaign_version WHERE version=4").isEmpty()) {
                db.execSQL("""INSERT INTO frame_candidates(frame,position,form) VALUES
                    (38,'第二排第2列','cheerspring'), (38,'第二排第4列','charflutter'),
                    (38,'第三排第3列','waveflutter'), (38,'第三排第4列','tideon')""")
                db.execSQL("INSERT INTO campaign_version VALUES(4)")
            }
            if (rows("SELECT version FROM campaign_version WHERE version=5").isEmpty()) {
                db.execSQL("""UPDATE frame_candidates SET position=CASE position
                    WHEN '上排左起第二只' THEN '第一排第2列'
                    WHEN '上排中央' THEN '第一排第3列'
                    WHEN '上排右端' THEN '第一排第5列' END
                    WHERE frame=35 AND position IN ('上排左起第二只','上排中央','上排右端')""")
                db.execSQL("""INSERT INTO frame_candidates(frame,position,form) VALUES
                    (35,'第一排第1列','boldclaw'),(35,'第一排第4列','lickflicker'),
                    (35,'第二排第1列','ospisces'),(35,'第二排第2列','charflutter'),
                    (35,'第二排第3列','hyphoria'),(35,'第二排第4列','cheerspring'),
                    (35,'第二排第5列','clangnaga'),(35,'第三排第1列','capypapa'),
                    (35,'第三排第2列','azurion'),(35,'第三排第3列','waveflutter'),
                    (35,'第三排第4列','tideon'),(35,'第三排第5列','zapantler')""")
                db.execSQL("INSERT INTO campaign_version VALUES(5)")
            }
            if (rows("SELECT version FROM campaign_version WHERE version=6").isEmpty()) {
                db.execSQL("ALTER TABLE frame_candidates ADD COLUMN board_row INTEGER CHECK(board_row BETWEEN 1 AND 5)")
                db.execSQL("ALTER TABLE frame_candidates ADD COLUMN board_col INTEGER CHECK(board_col BETWEEN 1 AND 5)")
                db.execSQL("""UPDATE frame_candidates SET
                    board_row=instr('一二三四',substr(position,2,1))+CASE frame WHEN 35 THEN 2 ELSE 0 END,
                    board_col=CAST(substr(position,5,1) AS INTEGER) WHERE frame IN (35,38)""")
                db.execSQL("CREATE UNIQUE INDEX frame_board_cell ON frame_candidates(frame,board_row,board_col)")
                db.execSQL("INSERT INTO campaign_version VALUES(6)")
            }
            if (rows("SELECT version FROM campaign_version WHERE version=7").isEmpty()) {
                db.execSQL("""UPDATE frame_candidates SET
                    board_row=CASE form WHEN 'serrabloom' THEN 1 ELSE 2 END,
                    board_col=CASE form WHEN 'serrabloom' THEN 2 WHEN 'blitzmane' THEN 3 ELSE 4 END
                    WHERE frame=32 AND form IN ('serrabloom','blitzmane','hellhound')""")
                db.execSQL("""INSERT INTO frame_candidates(frame,position,form,board_row,board_col) VALUES
                    (32,'第二排第2列','cheerspring',2,2),(32,'第二排第5列','ospisces',2,5),
                    (32,'第三排第2列','synthhog',3,2),(32,'第三排第3列','hyphoria',3,3),
                    (32,'第三排第4列','charflutter',3,4),(32,'第三排第5列','boldclaw',3,5),
                    (32,'第四排第1列','azurion',4,1),(32,'第四排第2列','waveflutter',4,2),
                    (32,'第四排第3列','tideon',4,3),(32,'第四排第4列','clangnaga',4,4),
                    (32,'第四排第5列','capypapa',4,5),(32,'第五排第4列','solaflora',5,4)""")
                db.execSQL("INSERT INTO campaign_version VALUES(7)")
            }
            if (rows("SELECT version FROM campaign_version WHERE version=8").isEmpty()) {
                context.assets.open("campaign/guide32-grids.tsv").bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val (frame, row, col, form) = line.split('\t')
                        val position = "第${row}行第${col}列"
                        val existing = rows("SELECT position FROM frame_candidates WHERE frame=? AND form=?", frame, form)
                        if (existing.isEmpty()) {
                            db.execSQL("INSERT INTO frame_candidates(frame,position,form,board_row,board_col) VALUES(?,?,?,?,?)",
                                arrayOf(frame,position,form,row,col))
                        } else {
                            db.execSQL("UPDATE frame_candidates SET position=?,board_row=?,board_col=? WHERE frame=? AND form=?",
                                arrayOf(position,row,col,frame,form))
                        }
                    }
                }
                db.execSQL("INSERT INTO campaign_version VALUES(8)")
            }
            if (rows("SELECT version FROM campaign_version WHERE version=9").isEmpty()) {
                context.assets.open("campaign/learning.sql").bufferedReader().useLines { lines ->
                    lines.filter { it.isNotBlank() }.forEach { db.execSQL(it) }
                }
                context.assets.open("campaign/sample.json").bufferedReader().use {
                    importLearning(org.json.JSONObject(it.readText()))
                }
                db.execSQL("INSERT INTO campaign_version VALUES(9)")
            }
            db.execSQL("""CREATE TABLE IF NOT EXISTS guide_recordings(
                digest TEXT PRIMARY KEY,title TEXT NOT NULL,duration_ms INTEGER NOT NULL,
                imported_at INTEGER NOT NULL,status TEXT NOT NULL)""")
            db.execSQL("""CREATE TABLE IF NOT EXISTS recording_scenes(
                id INTEGER PRIMARY KEY,recording TEXT NOT NULL REFERENCES guide_recordings(digest),
                chapter INTEGER,stage INTEGER,start_ms INTEGER,end_ms INTEGER,UNIQUE(recording,start_ms))""")
            db.execSQL("""CREATE TABLE IF NOT EXISTS recording_cells(scene INTEGER NOT NULL REFERENCES recording_scenes(id),
                slot INTEGER NOT NULL,form TEXT REFERENCES forms(id),PRIMARY KEY(scene,slot))""")
            if(rows("PRAGMA table_info(recording_scenes)").none { it[1]=="reference_frame" })
                db.execSQL("ALTER TABLE recording_scenes ADD COLUMN reference_frame INTEGER REFERENCES guide_frames(id)")
            if(rows("PRAGMA table_info(recording_scenes)").none { it[1]=="full_screen" })
                db.execSQL("ALTER TABLE recording_scenes ADD COLUMN full_screen INTEGER NOT NULL DEFAULT 0")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun importLearning(report: org.json.JSONObject) = LearningStore(db).importReport(report)

    private val availableGuideFrame = """(EXISTS(SELECT 1 FROM recording_scenes s
        WHERE s.chapter=g.chapter AND s.reference_frame=f.id)
        OR (f.guide=1 AND g.chapter=32 AND EXISTS(SELECT 1 FROM guide_recordings WHERE digest=?)))"""
    private val originalGuideDigest = "7fce32ac135df4bde6fba495f9193ba134a089d1cafc601d8b0cb0e6a4355284"

    internal fun formationStart(chapter: Int, stage: Int): Int? =
        rows("""SELECT MAX(start) FROM (
            SELECT stage AS start FROM recording_scenes WHERE chapter=?
            UNION ALL
            SELECT f.first_stage FROM guide_frames f JOIN guides g ON g.id=f.guide
                WHERE g.chapter=? AND $availableGuideFrame
        ) WHERE start BETWEEN 1 AND CAST(? AS INTEGER)""",
            chapter.toString(), chapter.toString(), originalGuideDigest, stage.toString()
        ).singleOrNull()?.firstOrNull()?.toIntOrNull()

    internal fun guideFramesFor(chapter: Int, start: Int) = rows("""SELECT DISTINCT f.id, f.first_stage, f.last_stage
        FROM guide_frames f JOIN guides g ON g.id=f.guide
        WHERE g.chapter=? AND f.first_stage=? AND $availableGuideFrame""",
        chapter.toString(), start.toString(), originalGuideDigest)


    fun targetFor(chapter:Int,stage:Int):String {
        val heading="已识别第${chapter}章第${stage}关"
        val refs=formationStart(chapter,stage)?.let { guideFramesFor(chapter,it) }.orEmpty()
        if(refs.size!=1)return heading+if(refs.isEmpty()) "，暂无已核对的录屏阵容" else "，有多套可用阵容，待确认"
        val slots=rows("""SELECT c.board_row,c.board_col,f.name FROM frame_candidates c JOIN forms f ON f.id=c.form
            WHERE c.frame=? ORDER BY c.board_row,c.board_col""",refs.single()[0])
        if(slots.isEmpty() || slots.any{it[0].toIntOrNull() !in 1..5 || it[1].toIntOrNull() !in 1..5})
            return "$heading，攻略站位待确认"
        return "$heading\n目标阵容（${slots.size}只）\n"+slots.joinToString("\n"){ "第${it[0]}行第${it[1]}列　${it[2]}" }
    }

//    fun analyzeRecording(key:String):String {
//        require(key.matches(Regex("[a-f0-9]{64}")))
//        // These sets of fifteen positions were reviewed against the recording.
//        val reviewed=rows("""SELECT f.id,f.asset,f.first_stage FROM guide_frames f JOIN guides g ON g.id=f.guide
//            WHERE g.chapter=32 AND ((f.first_stage=41 AND f.asset='campaign/guide32/2.jpg') OR (f.first_stage=45 AND f.asset='campaign/guide32/5.jpg') OR (f.first_stage=50 AND f.asset='campaign/guide32/8.jpg'))""").mapNotNull { r ->
//            val slots=rows("SELECT board_row,board_col,form FROM frame_candidates WHERE frame=?",r[0])
//            if(slots.size!=15 || slots.any { it[0].toIntOrNull() !in 1..5 || it[1].toIntOrNull() !in 1..5 })return@mapNotNull null
//            val bitmap=context.assets.open(r[1]).use { android.graphics.BitmapFactory.decodeStream(it) }
//            ReviewedBoard(r[0].toLong(),32,r[2].toInt(),slots.associate { ((it[0].toInt()-1)*5+it[1].toInt()-1) to it[2] },bitmap)
//        }
//        val scenes=RecordingAnalyzer(context).analyze(java.io.File(context.filesDir,"guide-recordings/$key"),reviewed)
//        val status=if(scenes.isEmpty()) "待确认：未找到稳定的攻略画面" else "已提取 ${scenes.size} 段，待核对"
//        edit {
//            db.execSQL("DELETE FROM recording_cells WHERE scene IN (SELECT id FROM recording_scenes WHERE recording=?)",arrayOf(key))
//            db.execSQL("DELETE FROM recording_scenes WHERE recording=?",arrayOf(key))
//            for(s in scenes){
//                val scene=put("INSERT INTO recording_scenes(recording,chapter,stage,start_ms,end_ms,reference_frame,full_screen) VALUES(?,?,?,?,?,?,?)",key,s.chapter,s.stage,s.start,s.end,s.reusedFrame,if(s.fullScreen)1 else 0)
//                for((slot,form) in s.cells) put("INSERT INTO recording_cells(scene,slot,form) VALUES(?,?,(SELECT id FROM forms WHERE id=?))",scene,slot,form)
//            }
//            db.execSQL("UPDATE guide_recordings SET status=? WHERE digest=?",arrayOf(status,key))
//        }
//        return status
//    }

    internal fun reviewedBoards(): List<ReviewedBoard> = rows("""
        SELECT f.id, f.asset, g.chapter, f.first_stage
        FROM guide_frames f
        JOIN guides g ON g.id=f.guide
        WHERE f.asset IS NOT NULL
          AND f.asset <> ''
          AND (
              SELECT COUNT(*)
              FROM frame_candidates c
              WHERE c.frame=f.id
          ) = 15
        ORDER BY g.chapter, f.first_stage, f.id
    """).mapNotNull { r ->

            val frameId = r[0].toLongOrNull()
                ?: return@mapNotNull null
            val chapter = r[2].toIntOrNull()
                ?: return@mapNotNull null
            val firstStage = r[3].toIntOrNull()
                ?: return@mapNotNull null

            val slots = rows("""
            SELECT board_row, board_col, form
            FROM frame_candidates
            WHERE frame=?
            ORDER BY board_row, board_col
        """, r[0])

            val validSlots = slots.mapNotNull { slot ->
                val row = slot[0].toIntOrNull()
                val col = slot[1].toIntOrNull()
                val form = slot[2]

                if (row == null || col == null ||
                    row !in 1..5 || col !in 1..5 ||
                    form.isBlank()
                ) {
                    null
                } else {
                    Triple(row, col, form)
                }
            }

            // Exactly 15 unique occupied positions are required.
            if (validSlots.size != 15 ||
                validSlots.map { it.first to it.second }.distinct().size != 15
            ) {
                return@mapNotNull null
            }

            val bitmap = try {
                context.assets.open(r[1]).use {
                    android.graphics.BitmapFactory.decodeStream(it)
                }
            } catch (_: Exception) {
                null
            } ?: return@mapNotNull null

            val cells = validSlots.associate { (row, col, form) ->
                ((row - 1) * 5 + col - 1) to form
            }

            ReviewedBoard(
                frameId,
                chapter,
                firstStage,
                cells,
                bitmap
            )
        }

    private fun clearRecordingScenes(key: String) {
        db.execSQL("DELETE FROM recording_cells WHERE scene IN (SELECT id FROM recording_scenes WHERE recording=?)", arrayOf(key))
        db.execSQL("DELETE FROM recording_scenes WHERE recording=?", arrayOf(key))
    }

    private fun recordingFile(key: String): java.io.File {
        require(key.matches(Regex("[a-f0-9]{64}")))
        return java.io.File(context.filesDir, "guide-recordings/$key")
    }

    fun recordingSize(key: String): String =
        android.text.format.Formatter.formatFileSize(context, recordingFile(key).length())

    fun deleteRecording(key: String) = edit {
        val file = recordingFile(key)
        clearRecordingScenes(key)
        if (db.delete("guide_recordings", "digest=?", arrayOf(key)) == 1 && file.exists()) {
            check(file.isFile && file.delete()) { "录像文件删除失败，已保留记录" }
        }
    }

    data class AnalysisResult(val message:String,val needsChapter:Boolean=false)
    fun analyzeRecording(key: String,chapter:Int?=null): AnalysisResult {
        require(key.matches(Regex("[a-f0-9]{64}")))
        val reviewed = reviewedBoards()
        val analyzer=RecordingAnalyzer(context)
        val scenes = try {
            analyzer.analyze(java.io.File(context.filesDir, "guide-recordings/$key"), reviewed,chapter)
        } finally {
            reviewed.forEach { it.recycle() }
        }

        if (scenes.isEmpty()) {
            val reason="待确认："+analyzer.analysisSummary
            if (rows("SELECT id FROM recording_scenes WHERE recording=? LIMIT 1",key).isNotEmpty())
                return AnalysisResult("$reason，已保留上次结果",analyzer.needsChapter)
            edit { db.execSQL("UPDATE guide_recordings SET status=? WHERE digest=?",arrayOf(reason,key)) }
            return AnalysisResult(reason,analyzer.needsChapter)
        }
        val status=listOf("第${scenes.first().chapter}章，已提取 ${scenes.size} 段，待核对",analyzer.warnings)
            .filter { it.isNotBlank() }.joinToString("\n")

        edit {
            check(rows("SELECT digest FROM guide_recordings WHERE digest=?",key).isNotEmpty()) { "录像已删除" }
            clearRecordingScenes(key)
            for (s in scenes) {
                val scene = put(
                    """INSERT INTO recording_scenes
                (recording,chapter,stage,start_ms,end_ms,reference_frame,full_screen)
                VALUES(?,?,?,?,?,?,?)""",
                    key,
                    s.chapter,
                    s.stage,
                    s.start,
                    s.end,
                    s.reusedFrame,
                    if (s.fullScreen) 1 else 0
                )

                for ((slot, form) in s.cells) {
                    put(
                        """INSERT INTO recording_cells(scene,slot,form)
                    VALUES(?,?,(SELECT id FROM forms WHERE id=?))""",
                        scene,
                        slot,
                        form
                    )
                }
            }

            db.execSQL(
                "UPDATE guide_recordings SET status=? WHERE digest=?",
                arrayOf(status, key)
            )
        }

        return AnalysisResult(status)
    }


    fun importRecording(uri:android.net.Uri):String {
        val resolver=context.contentResolver
        val title=resolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
            if(it.moveToFirst()) it.getString(0) else null
        } ?: "攻略录屏"
        val dir=java.io.File(context.filesDir,"guide-recordings")
        check(dir.isDirectory || dir.mkdirs()){"无法创建攻略目录"}
        val tmp=java.io.File.createTempFile("import-", ".tmp",dir)
        try {
            val hash=java.security.MessageDigest.getInstance("SHA-256")
            java.security.DigestInputStream(requireNotNull(resolver.openInputStream(uri)),hash).use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            val key=hash.digest().joinToString("") { "%02x".format(it) }
            val media=android.media.MediaMetadataRetriever()
            val duration=try {
                media.setDataSource(tmp.absolutePath)
                require(media.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)=="yes"){"文件没有视频画面"}
                requireNotNull(media.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull())
            } finally { media.release() }
            edit {
                val file=java.io.File(dir,key)
                check(file.isFile || tmp.renameTo(file)){"录像保存失败"}
                db.execSQL("INSERT OR IGNORE INTO guide_recordings VALUES(?,?,?,?,?)",arrayOf<Any>(key,title,duration,System.currentTimeMillis(),"待分析"))
            }
            return key
        } finally {tmp.delete()}
    }

    fun rows(sql: String, vararg args: String): List<List<String>> =
        db.rawQuery(sql,args).use { c -> buildList {
            while (c.moveToNext()) add(List(c.columnCount) { i -> c.getString(i).orEmpty() })
        } }

    private fun put(sql: String, vararg values: Any?): Long = db.compileStatement(sql).use { s ->
        values.forEachIndexed { i,v -> if (v == null || v == "") s.bindNull(i+1) else s.bindString(i+1,v.toString()) }
        s.executeInsert()
    }
    private fun edit(block: () -> Unit) {
        db.beginTransaction()
        try { block(); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    fun guide(v: List<String>) = edit {
        val chapter=v[2].toIntOrNull(); val first=v[3].toIntOrNull(); val last=v[4].toIntOrNull()
        require(v[0].isNotBlank() && v[1].isNotBlank() && chapter!=null && chapter>0 && first!=null && last!=null && first in 1..last && last<=80) { "请填写标题、来源和有效关卡范围（1～80）" }
        val src=put("INSERT INTO campaign_sources(label,url,status) VALUES(?,?,?)",v[1],v[5],"用户录入")
        val id=put("INSERT INTO guides(title,source,chapter,first_stage,last_stage,conditions,status) VALUES(?,?,?,?,?,?,?)",v[0],src,chapter,first,last,v[6],"待确认")
        for(i in first..last) put("INSERT INTO guide_stages(guide,stage) VALUES(?,?)",id,i)
    }

    fun member(stage:String,v:List<String>,memberId:String?=null) = edit {
        val line=rows("SELECT guide,formation FROM guide_stages WHERE id=?",stage).single()
        val formation=line[1].ifBlank {
            val id=put("INSERT INTO formations(guide) VALUES(?)",line[0]).toString()
            db.execSQL("UPDATE guide_stages SET formation=? WHERE id=?", arrayOf(id,stage)); id
        }
        require(v[0].isNotBlank()) { "请填画面中的名称，无法辨认可填「未知」" }
        val form=if(v[5]=="已核对") rows("SELECT id FROM forms WHERE name=?",v[0]).singleOrNull()?.first() else null
        require(v[5]!="已核对" || form!=null) { "该名称未唯一命中图鉴，请保留待确认" }
        if(memberId!=null) db.execSQL("DELETE FROM formation_members WHERE id=? AND formation=?",arrayOf(memberId,formation))
        put("INSERT INTO formation_members(formation,form,seen_name,position_note,role,replacement,observed_build,status) VALUES(?,?,?,?,?,?,?,?)",
            formation,form,v[0],v[1],v[2],v[3],v[4],if(form==null) "待确认" else "身份已核对")
    }

    fun enemy(stage:String,name:String) {
        val id=rows("SELECT id FROM enemies WHERE name=?",name).singleOrNull()?.first()
        require(id!=null) { "请填写唯一的图鉴名称" }
        db.execSQL("INSERT OR IGNORE INTO stage_enemies(stage,enemy) VALUES(?,?)",arrayOf(stage,id))
    }
    fun outcome(stage:String,result:String,tactics:String) {
        require(result in listOf("","成功","失败")) { "结果请填成功、失败或留空" }
        db.execSQL("UPDATE guide_stages SET result=?,tactics=? WHERE id=?",arrayOf(result.ifBlank { null },tactics.ifBlank { null },stage))
    }
    fun note(enemy:String,v:List<String>) = edit {
        require(v[0].isNotBlank() && v[1].isNotBlank()) { "请填写观察和来源" }
        val src=put("INSERT INTO campaign_sources(label,url,status) VALUES(?,?,?)",v[1],v[2],"用户录入")
        put("INSERT INTO battle_notes(enemy,source,observation,status) VALUES(?,?,?,?)",enemy,src,v[0],"待复核")
    }
    fun review(guide:String,condition:String,status:String) {
        require(status in listOf("待确认","部分核对","已核对")) { "状态可填待确认、部分核对或已核对" }
        db.execSQL("UPDATE guides SET conditions=?,status=? WHERE id=?",arrayOf(condition,status,guide))
    }
    fun source(guide:String,label:String,url:String) {
        require(label.isNotBlank()) { "请填写来源" }
        db.execSQL("UPDATE campaign_sources SET label=?,url=?,status='用户录入' WHERE id=(SELECT source FROM guides WHERE id=?)",arrayOf(label,url.ifBlank { null },guide))
    }
}

