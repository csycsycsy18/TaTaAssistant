package com.tataassistant.app.scan

import android.graphics.Bitmap
import org.json.JSONObject
import java.io.File

data class ScanRecord(
    val screenshotPath: String,
    val timestamp: Long,
    val identity: String? = null,
    val form: String? = null,
    val health: Long? = null,
    val defense: Long? = null,
    val damage: Long? = null,
    val confidence: Double? = null,
    val status: String = "pending_recognition",
    val evolutionColorCandidate: String? = null
)

fun interface FrameRecognizer {
    fun recognize(record: ScanRecord): ScanRecord
}

enum class LoopHint { UNKNOWN, POSSIBLE_START, DIFFERENT }

fun interface LoopDetector {
    fun compare(first: ScanRecord, candidate: Bitmap): LoopHint
}

internal fun ScanRecord.writeMetadata(file: File) {
    val json = JSONObject()
    mapOf(
        "screenshotPath" to screenshotPath, "timestamp" to timestamp, "identity" to identity,
        "form" to form, "health" to health, "defense" to defense, "damage" to damage,
        "evolutionColorCandidate" to evolutionColorCandidate, "confidence" to confidence, "status" to status
    ).forEach { (key, value) -> json.put(key, value ?: JSONObject.NULL) }
    file.writeText(json.toString(2))
}

