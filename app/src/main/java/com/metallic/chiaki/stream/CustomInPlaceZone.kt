package com.metallic.chiaki.stream

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * User-defined rectangular translation zone (1..5 frames) for General Games In-Place mode.
 * Coordinates are normalized [0f..1f] relative to the 16:9 game stream surface.
 */
data class CustomInPlaceZone(
    val id: String,
    val label: String,
    val leftNorm: Float,
    val topNorm: Float,
    val widthNorm: Float,
    val heightNorm: Float,
    val enabled: Boolean = true
)

object CustomZoneStore {
    const val MAX_ZONES = 5
    const val PREF_KEY = "custom_in_place_zones_json"

    val ZONE_ACCENT_COLORS = listOf(
        "#00E5FF", // กรอบ 1: Cyan
        "#FFB74D", // กรอบ 2: Amber/Gold
        "#FF5AA5", // กรอบ 3: Neon Pink
        "#28FFA5", // กรอบ 4: Mint Green
        "#B388FF"  // กรอบ 5: Violet
    )

    private val DEFAULT_SLOTS = listOf(
        floatArrayOf(0.02f, 0.05f, 0.34f, 0.38f), // กรอบ 1: มุมซ้ายบน
        floatArrayOf(0.62f, 0.48f, 0.35f, 0.42f), // กรอบ 2: มุมขวาล่าง
        floatArrayOf(0.62f, 0.05f, 0.35f, 0.34f), // กรอบ 3: มุมขวาบน
        floatArrayOf(0.02f, 0.48f, 0.34f, 0.34f), // กรอบ 4: มุมซ้ายล่าง
        floatArrayOf(0.28f, 0.14f, 0.44f, 0.30f)  // กรอบ 5: กลางจอ
    )

    fun defaultZones(prefs: SharedPreferences? = null): List<CustomInPlaceZone> {
        val leftX = prefs?.getFloat("popup_left_left", DEFAULT_SLOTS[0][0]) ?: DEFAULT_SLOTS[0][0]
        val leftY = prefs?.getFloat("popup_left_top", DEFAULT_SLOTS[0][1]) ?: DEFAULT_SLOTS[0][1]
        val leftW = prefs?.getFloat("popup_left_width", DEFAULT_SLOTS[0][2]) ?: DEFAULT_SLOTS[0][2]
        val leftH = prefs?.getFloat("popup_left_height", DEFAULT_SLOTS[0][3]) ?: DEFAULT_SLOTS[0][3]

        val rightX = prefs?.getFloat("popup_right_left", DEFAULT_SLOTS[1][0]) ?: DEFAULT_SLOTS[1][0]
        val rightY = prefs?.getFloat("popup_right_top", DEFAULT_SLOTS[1][1]) ?: DEFAULT_SLOTS[1][1]
        val rightW = prefs?.getFloat("popup_right_width", DEFAULT_SLOTS[1][2]) ?: DEFAULT_SLOTS[1][2]
        val rightH = prefs?.getFloat("popup_right_height", DEFAULT_SLOTS[1][3]) ?: DEFAULT_SLOTS[1][3]

        return listOf(
            CustomInPlaceZone(
                id = "z1",
                label = "กรอบ 1",
                leftNorm = leftX.coerceIn(0f, 0.88f),
                topNorm = leftY.coerceIn(0f, 0.88f),
                widthNorm = leftW.coerceIn(0.08f, 1f - leftX.coerceIn(0f, 0.88f)),
                heightNorm = leftH.coerceIn(0.06f, 1f - leftY.coerceIn(0f, 0.88f)),
                enabled = true
            ),
            CustomInPlaceZone(
                id = "z2",
                label = "กรอบ 2",
                leftNorm = rightX.coerceIn(0f, 0.88f),
                topNorm = rightY.coerceIn(0f, 0.88f),
                widthNorm = rightW.coerceIn(0.08f, 1f - rightX.coerceIn(0f, 0.88f)),
                heightNorm = rightH.coerceIn(0.06f, 1f - rightY.coerceIn(0f, 0.88f)),
                enabled = true
            )
        )
    }

    fun nextNewZone(existing: List<CustomInPlaceZone>): CustomInPlaceZone? {
        if (existing.size >= MAX_ZONES) return null
        val nextNum = (existing.size + 1).coerceAtMost(MAX_ZONES)
        val slot = DEFAULT_SLOTS[(nextNum - 1).coerceIn(0, DEFAULT_SLOTS.lastIndex)]
        // Pick a unique id that doesn't collide with existing zones
        val usedIds = existing.map { it.id }.toSet()
        var seq = nextNum
        while ("z$seq" in usedIds) seq++
        return CustomInPlaceZone(
            id = "z$seq",
            label = "กรอบ $nextNum",
            leftNorm = slot[0],
            topNorm = slot[1],
            widthNorm = slot[2],
            heightNorm = slot[3],
            enabled = true
        )
    }

    fun loadZones(prefs: SharedPreferences): List<CustomInPlaceZone> {
        val raw = prefs.getString(PREF_KEY, null)
        if (raw.isNullOrBlank()) {
            return defaultZones(prefs)
        }
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<CustomInPlaceZone>()
            val count = arr.length().coerceAtMost(MAX_ZONES)
            for (i in 0 until count) {
                val obj = arr.optJSONObject(i) ?: continue
                val left = obj.optDouble("l", 0.05).toFloat().coerceIn(0f, 0.90f)
                val top = obj.optDouble("t", 0.05).toFloat().coerceIn(0f, 0.90f)
                val width = obj.optDouble("w", 0.30).toFloat().coerceIn(0.08f, (1f - left).coerceAtLeast(0.08f))
                val height = obj.optDouble("h", 0.25).toFloat().coerceIn(0.06f, (1f - top).coerceAtLeast(0.06f))
                val id = obj.optString("id", "z${i + 1}").ifBlank { "z${i + 1}" }
                val label = obj.optString("label", "กรอบ ${i + 1}").ifBlank { "กรอบ ${i + 1}" }
                val enabled = obj.optBoolean("enabled", true)
                list.add(CustomInPlaceZone(id, label, left, top, width, height, enabled))
            }
            if (list.isEmpty()) defaultZones(prefs) else list
        } catch (_: Exception) {
            defaultZones(prefs)
        }
    }

    fun saveZones(prefs: SharedPreferences, zones: List<CustomInPlaceZone>) {
        val capped = zones.take(MAX_ZONES).mapIndexed { idx, z ->
            val l = z.leftNorm.coerceIn(0f, 0.90f)
            val t = z.topNorm.coerceIn(0f, 0.90f)
            val w = z.widthNorm.coerceIn(0.08f, (1f - l).coerceAtLeast(0.08f))
            val h = z.heightNorm.coerceIn(0.06f, (1f - t).coerceAtLeast(0.06f))
            z.copy(
                label = "กรอบ ${idx + 1}",
                leftNorm = l,
                topNorm = t,
                widthNorm = w,
                heightNorm = h
            )
        }
        val arr = JSONArray()
        for (z in capped) {
            arr.put(
                JSONObject().apply {
                    put("id", z.id)
                    put("label", z.label)
                    put("l", z.leftNorm.toDouble())
                    put("t", z.topNorm.toDouble())
                    put("w", z.widthNorm.toDouble())
                    put("h", z.heightNorm.toDouble())
                    put("enabled", z.enabled)
                }
            )
        }
        prefs.edit().putString(PREF_KEY, arr.toString()).apply()
    }
}
