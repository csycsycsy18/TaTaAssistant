package com.tataassistant.app.scan

import android.graphics.Bitmap
import kotlin.math.abs

internal class CardTraySearch {
    private var lastPage: IntArray? = null
    private var observedPage: IntArray? = null
    var scanning = false
        private set
    var reviewing = false
        private set
    private var unchangedSwipes = 0
    private var swipes = 0

    // Skip the rows containing level text and stars. Sample both rows of artwork.
    private val columns = 265

    internal fun snapshot(frame: Bitmap): IntArray = IntArray(columns * 14) { index ->
        val x = 24 + (index % columns) * 2
        val row = index / columns
        val y = (if (row < 7) 924 else 1032) + (row % 7) * 6
        frame.getPixel(x, y)
    }

    fun isSettled(page: IntArray): Boolean {
        val previous = observedPage
        observedPage = page
        return previous != null && samePage(previous, page)
    }

    fun forgetObservation() {
        observedPage = null
    }

    // Record each settled page before swiping. Rewind to the leading edge, then
    // keep advancing in one direction even when a card has just been placed.
    fun reachedEdge(page: IntArray): Boolean {
        val before = lastPage
        return before != null && samePage(before, page)
    }

    fun confirmEdge(page: IntArray): Boolean {
        unchangedSwipes = if (reachedEdge(page)) unchangedSwipes + 1 else 0
        return unchangedSwipes >= 2
    }

    fun beginScan() {
        scanning = true
        lastPage = null
        unchangedSwipes = 0
        swipes = 0
    }

    fun beginReview() {
        reviewing = true
        beginScan()
    }

    fun placementCompleted() {
        lastPage = null
        unchangedSwipes = 0
        forgetObservation()
    }

    fun beforeSwipe(page: IntArray) {
        check(swipes++ < 48) {
            if (scanning) "卡栏搜索超时" else "未能确认卡栏已回到开头"
        }
        lastPage = page
        forgetObservation()
    }

    private fun samePage(before: IntArray, after: IntArray): Boolean {
        // After springing back, the cards can settle a few pixels from the previous sample.
        val margin = 3
        val samples = 14 * (columns - margin * 2)
        return (-margin..margin).any { offset ->
            var changed = 0
            for (row in 0 until 14) for (column in margin until columns - margin) {
                val index = row * columns + column
                val a = before[index]
                val b = after[index + offset]
                val difference = abs((a shr 16 and 255) - (b shr 16 and 255)) +
                    abs((a shr 8 and 255) - (b shr 8 and 255)) + abs((a and 255) - (b and 255))
                if (difference > 54) changed++
            }
            changed * 100 < samples * 30
        }
    }
}
