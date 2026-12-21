package com.tataassistant.app.campaign

import android.content.Context
import java.io.DataInputStream

internal fun confidentChain(scores:List<Pair<String,Float>>):String? {
    val top=scores.sortedByDescending { it.second }.distinctBy { it.first }
    if(top.size<2)return null
    return top[0].first.takeIf { top[0].second>=.84f && top[0].second-top[1].second>=.07f }
}

internal class TrayCnn(private val context:Context):AutoCloseable {
    private var model:GuideTowerModel?=null
    private var disabled=false
    private val bank by lazy {
        DataInputStream(context.assets.open("tray-cnn.bin").buffered()).use { stream ->
            buildMap<String,FloatArray>{
                while(stream.available()>0)put(stream.readUTF(),FloatArray(1024){stream.readFloat()})
            }
        }
    }
    fun scores(face:IntArray):Map<String,Float> {
        if(disabled)return emptyMap()
        return try {
            val engine=model ?: GuideTowerModel(context).also { model=it }
            val v=engine.embedding(face,14) ?: return emptyMap()
            bank.mapValues { (_,ref)->
                var dot=0f
                for(i in v.indices)dot+=v[i]*ref[i]
                dot
            }
        }catch(e:Exception){
            disabled=true
            android.util.Log.w("TataPush","卡栏模型不可用",e)
            emptyMap()
        }catch(e:LinkageError){
            disabled=true
            android.util.Log.w("TataPush","卡栏推理库不可用",e)
            emptyMap()
        }
    }
    override fun close(){model?.close()}
}