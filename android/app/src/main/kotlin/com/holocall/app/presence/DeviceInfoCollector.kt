package com.holocall.app.presence

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import org.json.JSONObject

/**
 * Collects THIS device's shareable info for the Holographic Presence
 * device mirror: battery level/charging, manufacturer, model.
 *
 * No identifiers, no serials, no network state - strictly the fields the
 * consent toggle covers. Sent over the (JWT-authenticated) signaling
 * channel only when CallPreferences.shareDeviceInfo is ON.
 */
object DeviceInfoCollector {

    fun collect(context: Context): JSONObject {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val charging = bm?.isCharging ?: false
        val battery = if (level in 0..100) level else null
        return JSONObject().apply {
            put("manufacturer", Build.MANUFACTURER ?: "")
            put("model", Build.MODEL ?: "")
            if (battery != null) put("battery", battery)
            put("charging", charging)
        }
    }

    fun describe(device: JSONObject?): String? {
        val d = device ?: return null
        val manufacturer = d.optString("manufacturer", "").ifBlank { null } ?: return null
        val model = d.optString("model", "").ifBlank { null } ?: return null
        return "$manufacturer $model"
    }

    fun batteryPercent(device: JSONObject?): Int? {
        val d = device ?: return null
        if (!d.has("battery")) return null
        val v = d.optInt("battery", -1)
        return if (v in 0..100) v else null
    }

    fun isCharging(device: JSONObject?): Boolean = device?.optBoolean("charging", false) ?: false
}
