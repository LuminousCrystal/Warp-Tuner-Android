package io.wtune

import org.json.JSONArray
import org.json.JSONObject

/** Only listed settings are exported or imported, so keys never leave the phone. */
object Backup {
    private val numbers = mapOf("theme" to 0..2, "family" to 0..6, "variant" to -1..5, "wallpaper" to 0..6, "glass" to 0..2, "mtu" to 1280..1500,
        "count" to 10..150, "attempts" to 1..10, "concurrency" to 8..150, "timeout" to 300..3000,
        "maxloss" to 0..100, "maxrtt" to 100..1000)
    private val switches = listOf("haptics", "auto", "lan", "include", "failover", "rescan", "adblock", "firewall")
    private val texts = listOf("dns", "ports", "targets", "endpoint", "candidates")

    fun export(): String {
        val json = JSONObject()
        Vpn.prefs.all.forEach { (k, v) ->
            if (k in numbers || k in switches || k in texts) json.put(k, v)
            if (k == "excluded" || k == "blocked") json.put(k, JSONArray((v as Set<*>).toList()))
        }
        return json.toString(2)
    }

    fun import(text: String) {
        val json = JSONObject(text)
        val edit = Vpn.prefs.edit()
        numbers.forEach { (k, range) -> if (json.has(k)) edit.putInt(k, json.getInt(k).coerceIn(range)) }
        switches.forEach { if (json.has(it)) edit.putBoolean(it, json.getBoolean(it)) }
        texts.forEach { if (json.has(it)) edit.putString(it, json.getString(it)) }
        json.optJSONArray("excluded")?.let { a -> edit.putStringSet("excluded", (0 until a.length()).map { a.getString(it) }.toSet()) }
        json.optJSONArray("blocked")?.let { a -> edit.putStringSet("blocked", (0 until a.length()).map { a.getString(it) }.toSet()) }
        edit.apply()
    }
}
