package com.tataassistant.app.campaign

import android.content.Context
import org.json.JSONObject
import org.json.JSONArray
import kotlin.math.abs

// Coordinates in an 88 x 106 normalized card, with the origin at its upper left.
internal class TrayAppearance(context: Context, forms: Map<String,List<String>>) {
    private data class Card(val id:String,val species:String,val element:String,val badge:IntArray,val background:IntArray,val face:IntArray, val tier:Tier?)
    private val badgePoints = points(listOf(7,10,14,18,21),listOf(10,14,18))
    private val borderPoints = points(listOf(4,78,81),listOf(23,28,33,38))
    private val facePoints = points((22..77 step 4).toList(),(31..83 step 4).toList())
    private fun points(xs:List<Int>,ys:List<Int>) = ys.flatMap { y -> xs.map { x -> y*592+x } }.toIntArray()
    private fun JSONArray.colors() = IntArray(length()){getInt(it)}
    private val cards = context.assets.open("confirmed-tray.json").bufferedReader().use {
        val json=JSONObject(it.readText())
        json.keys().asSequence().map { id ->
            val a=json.getJSONArray(id)
            Card(id,forms.getValue(id)[1],a.getString(0),a.getJSONArray(1).colors(),a.getJSONArray(2).colors(),a.getJSONArray(3).colors(),tier(a.getJSONArray(2).colors()))
        }.toList()
    }
    private enum class Tier { BLUE, PURPLE, GOLD, RED, RAINBOW }

    private fun tier(colors:IntArray):Tier? {
        val votes=IntArray(4)
        var cyan=0
        var pink=0
        for(color in colors){
            val r=color shr 16 and 255
            val g=color shr 8 and 255
            val b=color and 255
            when {
                b>140 && g>120 && r+30<g && r+30<b -> { cyan++; votes[0]++ }
                b>155 && b>r+45 && b>g+15 -> votes[0]++
                r>130 && b>155 && r>g+40 && b>g+55 -> { votes[1]++; if(r>195)pink++ }
                r>185 && g>150 && b+55<g -> votes[2]++
                r>180 && r>g+65 && r>b+55 -> votes[3]++
            }
        }
        if(cyan>=2 && pink>=2)return Tier.RAINBOW
        val ranks=votes.indices.sortedByDescending { votes[it] }
        return Tier.entries[ranks[0]].takeIf { votes[ranks[0]]>=4 && votes[ranks[0]]-votes[ranks[1]]>=2 }
    }
    private val byElement=cards.groupBy { it.element }
    private fun distance(a:Int,b:Int) = (abs((a shr 16 and 255)-(b shr 16 and 255))+
        abs((a shr 8 and 255)-(b shr 8 and 255))+abs((a and 255)-(b and 255)))/3
    private fun error(p:IntArray,origin:Int,points:IntArray,colors:IntArray):Int =
        points.indices.sumOf { distance(p[origin+points[it]],colors[it]) }/points.size

    fun review(p:IntArray,spot:Spot,cnn:TrayCnn):String? {
        if(spot.x !in 47..545)return null
        val origin=(spot.y-55)*592+spot.x-44
        val elements=byElement.mapValues { (_,group) ->
            group.minOf { error(p,origin,badgePoints,it.badge) }
        }.entries.sortedBy { it.value }
        if(elements.first().value>34 || elements[1].value-elements[0].value<4)return null
        val scores=cnn.scores(IntArray(facePoints.size){p[origin+facePoints[it]]})
        // Compare all chains before filtering by target or badge.
        val winner=confidentChain(cards.mapNotNull { card ->
            scores[card.id]?.let { card.species to it }
        }) ?: return null
        return winner.takeIf { id -> byElement.getValue(elements.first().key).any { it.species==id } }
    }

    fun identify(p:IntArray,x:Int,y:Int):String? {
        if(x !in 47..545)return null
        val fits=mutableMapOf<String,Int>()
        for(dy in -2..2 step 2) for(dx in -2..2 step 2){
            val origin=(y-55+dy)*592+x-44+dx
            val badges=byElement.mapValues { (_,group) ->
                group.minOf { error(p,origin,badgePoints,it.badge) }
            }.entries.sortedBy { it.value }
            if(badges[0].value>34 || badges[1].value-badges[0].value<4)continue
            val liveTier=tier(IntArray(borderPoints.size){p[origin+borderPoints[it]]})
            for(card in byElement.getValue(badges[0].key)){
                val tierChanged=liveTier!=null && card.tier!=null && card.tier!=liveTier
                val border=error(p,origin,borderPoints,card.background)
                val face=error(p,origin,facePoints,card.face)
                // Allow an upgraded background only with a closer face match.
                if((tierChanged || border>42) && face>19)continue
                val score=face+minOf(border/6,7)+(if(tierChanged) 4 else 0)
                fits[card.species]=minOf(fits[card.species]?:255,score)
            }
        }
        val ranked=fits.entries.sortedBy { it.value }
        val first=ranked.firstOrNull()?:return null
        return first.key.takeIf { first.value<=32 && (ranked.getOrNull(1)?.value?:255)-first.value>=8 }
    }
}
