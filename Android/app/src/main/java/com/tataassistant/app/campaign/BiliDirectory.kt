package com.tataassistant.app.campaign

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object BiliDirectory {
    private fun api(route:String,vararg args:Pair<String,Any>):JSONObject {
        val uri=Uri.parse("https://api.bilibili.com$route").buildUpon()
        args.forEach { (k,v)->uri.appendQueryParameter(k,v.toString()) }
        val conn=URL(uri.toString()).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout=12000;conn.readTimeout=15000;conn.instanceFollowRedirects=false
            val status=conn.responseCode;check(status==200){"HTTP $status"}
            val root=conn.inputStream.bufferedReader().use { JSONObject(it.readText()) }
            check(root.getInt("code")==0){"B站 ${root.getInt("code")} ${root.optString("message")}"}
            return root.getJSONObject("data")
        } finally {conn.disconnect()}
    }
    fun collect(home:String):JSONObject {
        val uid=Regex("""(?:https://space\.bilibili\.com/)?(\d{1,19})(?:/lists)?/?""").matchEntire(home.trim())?.groupValues?.get(1)
            ?:error("请填写 UP 主 UID 或完整合集主页")
        val report=JSONObject().put("uid",uid).put("format",1)
            .put("checked",SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z",Locale.ROOT).format(Date()))
        for(k in listOf("collections","members","videos","analyses"))report.put(k,JSONArray())
        try {
            val collections=linkedMapOf<String,JSONObject>();var page=1
            while(true){
                val d=api("/x/polymer/web-space/seasons_series_list","mid" to uid,"page_num" to page++,"page_size" to 20)
                val lists=d.getJSONObject("items_lists");val before=collections.size;var count=0
                for((key,type) in listOf("seasons_list" to "season","series_list" to "series")){
                    for(item in lists.getJSONArray(key).objects()){
                        val m=item.optJSONObject("meta")?:item;val num=m.getString(type+"_id");val id="$type:$num"
                        collections[id]=JSONObject().put("id",id).put("number",num).put("type",type).put("name",m.getString("name"));count++
                    }
                }
                val total=d.optJSONObject("page")?.optInt("total",-1)?:-1
                if(count==0||total>=0&&collections.size>=total)break
                check(collections.size>before){"目录分页无进展"}
            }
            val videos=linkedMapOf<String,JSONObject>();val membership=linkedMapOf<String,MutableSet<String>>()
            for((id,c) in collections){
                val seen=linkedSetOf<String>();var p=1
                while(true){
                    val d=if(c.getString("type")=="season") api("/x/polymer/web-space/seasons_archives_list","mid" to uid,"season_id" to c.getString("number"),"page_num" to p++,"page_size" to 30)
                        else api("/x/series/archives","mid" to uid,"series_id" to c.getString("number"),"pn" to p++,"ps" to 30)
                    val arr=d.getJSONArray("archives");val before=seen.size
                    for(a in arr.objects()){val bv=a.getString("bvid");seen.add(bv);videos[bv]=a;membership.getOrPut(bv){linkedSetOf()}.add(id)}
                    val total=d.optJSONObject("page")?.optInt("total",-1)?:-1
                    if(arr.length()==0||total>=0&&seen.size>=total)break
                    check(seen.size>before){"视频分页无进展"}
                }
            }
            for((bv,a) in videos){
                val d=if(a.isNull("desc")||a.isNull("pubdate")||a.isNull("duration"))api("/x/web-interface/view","bvid" to bv) else a
                val direct=d.getString("title")+" "+d.optString("desc")
                val all=direct+" "+membership.getValue(bv).joinToString(" "){collections.getValue(it).getString("name")}
                val chapter=Regex("""(\d{1,3})\s*章""").find(all)?.groupValues?.get(1)?.toIntOrNull()
                val main=(chapter!=null||Regex("主线|推图|推关").containsMatchIn(all))&&Regex("阵容|站位|攻略|通关|首领|boss|关",RegexOption.IGNORE_CASE).containsMatchIn(all)
                val other=Regex("抽卡|开箱|闲聊|招募|活动副本|臭潮|外观展示").containsMatchIn(direct)
                val range=Regex("""(\d{1,2})\s*[至到~～—–-]\s*(\d{1,2})\s*关""").find(direct)
                val v=JSONObject().put("bv",bv).put("title",d.getString("title")).put("description",d.opt("desc"))
                    .put("published",d.opt("pubdate")).put("duration",d.opt("duration")).put("chapter",chapter)
                    .put("priority",if((chapter?:0)>=33)2 else 1).put("boss",if(Regex("首领|boss",RegexOption.IGNORE_CASE).containsMatchIn(direct))true else null)
                    .put("status",when{other&&main->"待确认";other->"排除";main->"主线候选";else->"待确认"})
                if(range!=null){val first=range.groupValues[1].toInt();val last=range.groupValues[2].toInt();if(first in 1..last&&last<=80)v.put("range",JSONArray(listOf(first,last)))}
                report.getJSONArray("videos").put(v)
            }
            for(c in collections.values)report.getJSONArray("collections").put(c)
            for((bv,ids) in membership)for(id in ids)report.getJSONArray("members").put(JSONArray(listOf(id,bv)))
            report.put("directory","成功")
        }catch(e:Exception){report.put("directory","未完成："+e.localizedMessage);report.put("videos",JSONArray())}
        return report
    }
}

