package com.tataassistant.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.tataassistant.app.campaign.Spot

internal class BoardSetupControls(context: Context) {
    enum class BattleButton { START, AUTO, UNKNOWN }

    private val emptyCounter = WhiteIcon(context, "empty-board", Spot(80, 419))
    private val fourteenCounter = WhiteIcon(context, "fourteen-board", Spot(80, 419))
    private val fullCounter = WhiteIcon(context, "full-board", Spot(80, 419))
    private val clearButton = WhiteIcon(context, "clear-all", Spot(266, 349))
    private val startLabel = WhiteIcon(context, "battle-start-label", Spot(195, 596))
    private val autoLabel = WhiteIcon(context, "battle-auto-label", Spot(195, 596))

    private val chapterStart = WhiteIcon(context, "chapter-map-start", Spot(113, 567))
    private val chapterDex = WhiteIcon(context, "chapter-map-dex", Spot(15, 532))
    private val chapterWorld = WhiteIcon(context, "chapter-map-world", Spot(241, 532))

    // Sample the button fills away from the text and rounded corners.
    private fun fill(frame: Bitmap, x: Int, y: Int, matches: (Int,Int,Int) -> Boolean): Boolean {
        var hits = 0
        for (dy in -16..16 step 4) for (dx in -12..12 step 4) {
            val pixel = frame.getPixel(x + dx, y + dy)
            if (matches(pixel shr 16 and 255, pixel shr 8 and 255, pixel and 255)) hits++
        }
        return hits >= 46
    }

    private fun gold(frame: Bitmap, x: Int, y: Int) =
        fill(frame, x, y) { r,g,b -> r > 185 && g > 120 && b < 120 }

    private fun green(frame: Bitmap, x: Int, y: Int) =
        fill(frame, x, y) { r,g,b -> g > 155 && r < 190 && g > r + 30 && b < 110 }

    private val offsets=intArrayOf(0,-10,10,-18,18)
    fun setupButtons(frame: Bitmap) = offsets.any { dy -> green(frame, 130, 1216+dy) && green(frame, 297, 1216+dy) &&
        gold(frame, 375, 1216+dy) && gold(frame, 550, 1216+dy) }

    fun victoryButtons(frame: Bitmap): Boolean {
        fun silver(x: Int, dy:Int) = fill(frame, x, 1205+dy) { r,g,b ->
            minOf(r,g,b) > 172 && maxOf(r,g,b) - minOf(r,g,b) < 48
        }
        return offsets.any { dy -> silver(127,dy) && silver(302,dy) && green(frame, 375, 1205+dy) && green(frame, 550, 1205+dy) }
    }

    fun wideButton(frame: Bitmap) = offsets.any { dy -> gold(frame, 85, 1154+dy) && gold(frame, 500, 1154+dy) &&
        gold(frame, 174, 1154+dy) && gold(frame, 417, 1154+dy) }

    fun chapterStartButton(frame: Bitmap): Spot? {
        if (!wideButton(frame)) return null
        return Spot(296, 1154).takeIf {
            chapterStart.matches(frame, 34) || (chapterDex.matches(frame, 42) && chapterWorld.matches(frame, 42))
        }
    }

    fun isEmpty(frame: Bitmap): Boolean = emptyCounter.matches(frame, 26)
    fun isFull(frame: Bitmap): Boolean {
        val full=fullCounter.mismatch(frame)
        return full<=29 && full<fourteenCounter.mismatch(frame)
    }
    fun canClear(frame: Bitmap): Boolean = clearButton.matches(frame, 29)

    fun battleButton(frame: Bitmap): BattleButton {
        val start = startLabel.mismatch(frame)
        val auto = autoLabel.mismatch(frame)
        return when {
            start <= 35 && auto - start >= 8 -> BattleButton.START
            auto <= 35 && start - auto >= 8 -> BattleButton.AUTO
            else -> BattleButton.UNKNOWN
        }
    }

    private class WhiteIcon(context: Context, name: String, private val anchor: Spot) {
        private val width: Int
        private val mask: BooleanArray

        init {
            val bitmap = context.assets.open("push-controls/$name.png").use {
                requireNotNull(BitmapFactory.decodeStream(it))
            }
            try {
                width = bitmap.width
                mask = BooleanArray(width * bitmap.height) { white(bitmap.getPixel(it % width, it / width)) }
            } finally {
                bitmap.recycle()
            }
        }

        fun matches(frame: Bitmap, maxMismatchPercent: Int): Boolean =
            mismatch(frame) <= maxMismatchPercent

        fun mismatch(frame: Bitmap): Int {
            var best = 100
            for (dy in -6..6) for (dx in -6..6) {
                var union = 0
                var mismatches = 0
                for (i in mask.indices) {
                    val x = 2 * (anchor.x + i % width) + dx
                    val y = 2 * (anchor.y + i / width) + dy
                    val observed = white(frame.getPixel(x, y))
                    if (mask[i] || observed) union++
                    if (mask[i] != observed) mismatches++
                }
                if (union > 0) best = minOf(best, mismatches * 100 / union)
                if (best == 0) return best
            }
            return best
        }

        private fun white(pixel: Int): Boolean =
            minOf(pixel shr 16 and 255, pixel shr 8 and 255, pixel and 255) > 155
    }
}