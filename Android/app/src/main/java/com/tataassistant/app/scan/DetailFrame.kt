package com.tataassistant.app.scan

import android.graphics.Bitmap
import android.graphics.Color
import java.nio.ByteBuffer
import kotlin.math.abs

/** Portrait detail layout measured from the supplied full-screen captures. */
internal object DetailFrame {
    fun titleMask(buffer: ByteBuffer, width: Int, height: Int, stride: Int, pixelStride: Int): IntArray {
        return IntArray(64 * 14) { i ->
            val x = ((0.11 + (i % 64) * 0.48 / 64) * width).toInt()
            val y = ((0.073 + (i / 64) * 0.034 / 14) * height).toInt()
            val offset = y * stride + x * pixelStride
            val r = buffer.get(offset).toInt() and 255
            val g = buffer.get(offset + 1).toInt() and 255
            val b = buffer.get(offset + 2).toInt() and 255
            when {
                minOf(r, g, b) > 195 -> 2
                maxOf(r, g, b) < 85 -> 1
                else -> 0
            }
        }
    }

    fun stableTitle(current: IntArray, reference: IntArray?): Boolean {
        if (reference == null || current.count { it == 2 } < 12 || current.count { it == 1 } < 90) return false
        return current.indices.count { current[it] != reference[it] } <= current.size / 40
    }

    fun loopSignature(frame: Bitmap): PageSignature =
        PageSignature.read(frame.width, frame.height) { x, y -> frame.getPixel(x, y) }
    private enum class Hue { RED, GOLD, GREEN, BLUE, PURPLE, PINK }

    fun background(bitmap: Bitmap): String? {
        val totals = IntArray(Hue.entries.size)
        var upperRed = 0
        var lowerGold = 0
        val hsv = FloatArray(3)
        for (row in 0 until 12) {
            val y = ((0.269 + row * 0.021) * bitmap.height).toInt()
            // Skip the navigation arrows.
            if (row in 4..5) continue
            val votes = IntArray(totals.size)
            for (x in listOf(0.055, 0.07, 0.085, 0.915, 0.93, 0.945)) {
                Color.colorToHSV(bitmap.getPixel((x * bitmap.width).toInt(), y), hsv)
                if (hsv[1] < 0.09f || hsv[2] < 0.3f) continue
                val hue = when (hsv[0]) {
                    in 18f..68f -> Hue.GOLD
                    in 68f..167f -> Hue.GREEN
                    in 167f..251f -> Hue.BLUE
                    in 251f..285f -> Hue.PURPLE
                    in 285f..326f -> Hue.PINK
                    else -> Hue.RED
                }
                votes[hue.ordinal]++
            }
            val winner = votes.indices.maxBy { votes[it] }
            if (votes[winner] >= 4) {
                totals[winner]++
                if (row < 8 && winner == Hue.RED.ordinal) upperRed++
                if (row >= 8 && winner == Hue.GOLD.ordinal) lowerGold++
            }
        }
        val cool = totals[Hue.BLUE.ordinal] + totals[Hue.GREEN.ordinal]
        val warm = totals[Hue.GOLD.ordinal] + totals[Hue.RED.ordinal]
        val violet = totals[Hue.PINK.ordinal] + totals[Hue.PURPLE.ordinal]
        if (cool >= 2 && warm >= 1 && violet >= 2) return "彩色"
        if (totals.count { it >= 2 } >= 3 && cool >= 2 && violet >= 2) return "彩色"
        return when {
            totals[Hue.RED.ordinal] >= 7 -> "红色"
            upperRed >= 4 && lowerGold >= 2 && warm >= 8 -> "红色"
            totals[Hue.GOLD.ordinal] >= 7 -> "金色"
            violet >= 7 -> "紫色"
            totals[Hue.BLUE.ordinal] >= 7 -> "蓝色"
            else -> null
        }
    }
}




