package com.tataassistant.app.campaign

import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject

internal fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun JSONObject.value(key:String):String? = if(isNull(key)) null else getString(key)

internal class LearningStore(private val db:SQLiteDatabase) {
    private fun run(sql:String,vararg values:Any?):Long = db.compileStatement(sql).use { s ->
        values.forEachIndexed { i,v -> if(v==null) s.bindNull(i+1) else s.bindString(i+1,v.toString()) }
        s.executeInsert()
    }
    private fun id(sql:String,vararg args:String):String? =
        db.rawQuery(sql,args).use { if(it.moveToFirst()) it.getString(0) else null }

    fun importReport(doc:JSONObject) {
        require(doc.getInt("format")==1)
        val uid=doc.getString("uid")
        require(uid.matches(Regex("[0-9]{1,19}")))
        db.beginTransaction()
        try {
            val directory=doc.getString("directory")
            run("INSERT OR IGNORE INTO bili_channels VALUES(?,?,?)",uid,doc.getString("checked"),directory)
            db.execSQL("UPDATE bili_channels SET checked=?,directory=? WHERE uid=?",
                arrayOf(doc.getString("checked"),directory,uid))
            for(v in doc.getJSONArray("videos").objects()){
                val bv=v.getString("bv"); require(bv.matches(Regex("BV[0-9A-Za-z]{10}")))
                val range=v.optJSONArray("range")
                run("INSERT OR IGNORE INTO bili_videos(bv,title,status) VALUES(?,?,?)",bv,v.getString("title"),v.getString("status"))
                db.execSQL("""UPDATE bili_videos SET title=CASE WHEN ?=bv THEN title ELSE ? END,
                    description=coalesce(?,description),published=coalesce(?,published),duration=coalesce(?,duration),
                    status=CASE WHEN EXISTS(SELECT 1 FROM bili_runs WHERE bv=?) THEN '主线画面候选' ELSE ? END,
                    media=coalesce(?,media),chapter=coalesce(?,chapter),first_stage=coalesce(?,first_stage),
                    last_stage=coalesce(?,last_stage),boss=coalesce(?,boss),priority=coalesce(?,priority) WHERE bv=?""",
                    arrayOf<Any?>(v.getString("title"),v.getString("title"),v.value("description"),v.value("published"),v.value("duration"),
                        bv,v.getString("status"),v.value("media"),v.value("chapter"),range?.getInt(0),range?.getInt(1),
                        if(v.isNull("boss")) null else if(v.getBoolean("boss")) 1 else 0,v.value("priority"),bv))
            }
            if(directory=="成功"){
                db.execSQL("DELETE FROM bili_collections WHERE uid=?",arrayOf(uid))
                for(c in doc.getJSONArray("collections").objects())run("INSERT INTO bili_collections VALUES(?,?,?)",uid,c.getString("id"),c.getString("name"))
                val members=doc.getJSONArray("members");for(i in 0 until members.length()){
                    val pair=members.getJSONArray(i);run("INSERT INTO bili_members VALUES(?,?,?)",uid,pair.getString(0),pair.getString(1))
                }
            }
            for(a in doc.getJSONArray("analyses").objects()) importAnalysis(a)
            db.setTransactionSuccessful()
        } finally {db.endTransaction()}
    }
    private fun importAnalysis(a:JSONObject){
        val bv=a.getString("bv");val hash=a.getString("hash");val method=a.getString("method")
        require(hash.matches(Regex("[a-f0-9]{64}")))
        if(id("SELECT bv FROM bili_runs WHERE bv=? AND hash=? AND method=?",bv,hash,method)!=null)return
        val scenes=a.getJSONArray("scenes").objects();require(scenes.isNotEmpty())
        db.execSQL("DELETE FROM bili_runs WHERE bv=?",arrayOf(bv))
        run("INSERT INTO bili_runs VALUES(?,?,?,?)",bv,hash,method,a.getString("source"))
        val url="https://www.bilibili.com/video/$bv/"
        for((chapter,group) in scenes.groupBy { it.getInt("chapter") }){
            require(chapter>0)
            val min=group.minOf {it.getInt("stage")};val max=group.maxOf {it.getInt("stage")};require(min>=1&&max<=80)
            var guide=id("""SELECT g.id FROM guides g JOIN campaign_sources s ON s.id=g.source
                WHERE s.url=? AND g.chapter=? AND g.first_stage<=? AND g.last_stage>=? ORDER BY g.id LIMIT 1""",
                url,chapter.toString(),min.toString(),max.toString())
            if(guide==null){
                val source=run("INSERT INTO campaign_sources(label,url,status) VALUES(?,?,?)","B站视频 $bv",url,"机器识别，待核对")
                guide=run("INSERT INTO guides(title,source,chapter,first_stage,last_stage,status) VALUES(?,?,?,?,?,?)","视频攻略 · 第${chapter}章",source,chapter,min,max,"待确认").toString()
            }
            for(s in group){
                val stage=s.getInt("stage").toString()
                run("INSERT OR IGNORE INTO guide_stages(guide,stage) VALUES(?,?)",guide,stage)
                val stageId=id("SELECT id FROM guide_stages WHERE guide=? AND stage=?",guide,stage)!!
                val scene=run("INSERT INTO bili_scenes(bv,guide_stage,begin_sec,end_sec,evidence_sec) VALUES(?,?,?,?,?)",
                    bv,stageId,s.getInt("from"),s.getInt("to"),s.getInt("evidence"))
                for(slot in s.getJSONArray("towers").objects())run("INSERT INTO bili_towers VALUES(?,?,?,?)",scene,slot.getInt("row"),slot.getInt("col"),slot.value("ref"))
                for(slot in s.getJSONArray("enemies").objects())run("INSERT INTO bili_foes VALUES(?,?,?,?)",scene,slot.getInt("row"),slot.getInt("col"),slot.value("ref"))
            }
        }
    }
}

