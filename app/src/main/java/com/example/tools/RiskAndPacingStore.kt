package com.example.tools

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

enum class AppRiskLevel {
    SAFE,
    CONFIRM,
    HIGH_RISK,
}

data class AppRiskRecord(
    val packageName: String,
    val level: AppRiskLevel,
    val reason: String,
    val strikes: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

data class AppPacingRecord(
    val packageName: String,
    val minDelayMs: Long,
    val maxActionsPerMinute: Int,
    val lastActionAtMs: Long = 0L,
)

/**
 * PhoneGo v0.4.9-style atomic per-app risk & crawl-pacing persistence (`risks.json`, `pacing.json`).
 * Prevents silent reload loss, enforces rate limits on sensitive/dynamic apps, and tracks strikes.
 */
class RiskAndPacingStore(context: Context?) {

    private val risksFile: File? = context?.let { File(it.filesDir, "ferimind_risks.json") }
    private val pacingFile: File? = context?.let { File(it.filesDir, "ferimind_pacing.json") }

    private var memRisks: MutableList<AppRiskRecord> = defaultRisks().toMutableList()
    private var memPacing: MutableList<AppPacingRecord> = defaultPacing().toMutableList()

    @Synchronized
    fun loadRisks(): List<AppRiskRecord> {
        val f = risksFile ?: return memRisks.toList()
        if (!f.exists()) {
            saveRisks(defaultRisks())
            return memRisks.toList()
        }
        return runCatching {
            val arr = JSONArray(f.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val lvl = runCatching { AppRiskLevel.valueOf(o.optString("level", "CONFIRM")) }
                        .getOrDefault(AppRiskLevel.CONFIRM)
                    add(
                        AppRiskRecord(
                            packageName = o.optString("pkg"),
                            level = lvl,
                            reason = o.optString("reason"),
                            strikes = o.optInt("strikes", 0),
                            updatedAtMs = o.optLong("updated_ms", 0L),
                        ),
                    )
                }
            }
        }.onSuccess { memRisks = it.toMutableList() }.getOrDefault(memRisks.toList())
    }

    @Synchronized
    fun saveRisks(records: List<AppRiskRecord>) {
        memRisks = records.toMutableList()
        val f = risksFile ?: return
        val arr = JSONArray()
        records.forEach { r ->
            arr.put(
                JSONObject()
                    .put("pkg", r.packageName)
                    .put("level", r.level.name)
                    .put("reason", r.reason)
                    .put("strikes", r.strikes)
                    .put("updated_ms", r.updatedAtMs),
            )
        }
        atomicWrite(f, arr.toString())
    }

    @Synchronized
    fun recordStrike(packageName: String, reason: String): AppRiskRecord {
        val list = loadRisks().toMutableList()
        val idx = list.indexOfFirst { it.packageName == packageName }
        val updated = if (idx >= 0) {
            val cur = list[idx]
            val nextStrikes = cur.strikes + 1
            cur.copy(
                strikes = nextStrikes,
                level = if (nextStrikes >= 3) AppRiskLevel.HIGH_RISK else AppRiskLevel.CONFIRM,
                reason = reason,
                updatedAtMs = System.currentTimeMillis(),
            ).also { list[idx] = it }
        } else {
            AppRiskRecord(
                packageName = packageName,
                level = AppRiskLevel.CONFIRM,
                reason = reason,
                strikes = 1,
                updatedAtMs = System.currentTimeMillis(),
            ).also { list.add(it) }
        }
        saveRisks(list)
        return updated
    }

    @Synchronized
    fun loadPacing(): List<AppPacingRecord> {
        val f = pacingFile ?: return memPacing.toList()
        if (!f.exists()) {
            savePacing(defaultPacing())
            return memPacing.toList()
        }
        return runCatching {
            val arr = JSONArray(f.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        AppPacingRecord(
                            packageName = o.optString("pkg"),
                            minDelayMs = o.optLong("min_delay_ms", 450L).coerceIn(100L, 15_000L),
                            maxActionsPerMinute = o.optInt("max_per_min", 30).coerceIn(1, 120),
                            lastActionAtMs = o.optLong("last_at_ms", 0L),
                        ),
                    )
                }
            }
        }.onSuccess { memPacing = it.toMutableList() }.getOrDefault(memPacing.toList())
    }

    @Synchronized
    fun savePacing(records: List<AppPacingRecord>) {
        memPacing = records.toMutableList()
        val f = pacingFile ?: return
        val arr = JSONArray()
        records.forEach { p ->
            arr.put(
                JSONObject()
                    .put("pkg", p.packageName)
                    .put("min_delay_ms", p.minDelayMs)
                    .put("max_per_min", p.maxActionsPerMinute)
                    .put("last_at_ms", p.lastActionAtMs),
            )
        }
        atomicWrite(f, arr.toString())
    }

    @Synchronized
    fun requiredDelayBeforeActionMs(packageName: String, nowMs: Long = System.currentTimeMillis()): Long {
        val rec = loadPacing().firstOrNull { packageName.contains(it.packageName, ignoreCase = true) }
            ?: return 0L
        val elapsed = (nowMs - rec.lastActionAtMs).coerceAtLeast(0L)
        return (rec.minDelayMs - elapsed).coerceAtLeast(0L)
    }

    @Synchronized
    fun markActionTimestamp(packageName: String, nowMs: Long = System.currentTimeMillis()) {
        val list = loadPacing().toMutableList()
        val idx = list.indexOfFirst { it.packageName == packageName }
        if (idx >= 0) {
            list[idx] = list[idx].copy(lastActionAtMs = nowMs)
        } else {
            list.add(AppPacingRecord(packageName, minDelayMs = 450L, maxActionsPerMinute = 30, lastActionAtMs = nowMs))
        }
        savePacing(list)
    }

    private fun atomicWrite(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content)
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }

    companion object {
        fun defaultRisks(): List<AppRiskRecord> = listOf(
            AppRiskRecord("com.google.android.apps.messaging", AppRiskLevel.CONFIRM, "Messaging app — require user confirm"),
            AppRiskRecord("com.android.settings", AppRiskLevel.SAFE, "System settings navigation allowed"),
            AppRiskRecord("com.google.android.deskclock", AppRiskLevel.SAFE, "Clock & alarms allowed"),
        )

        fun defaultPacing(): List<AppPacingRecord> = listOf(
            AppPacingRecord("com.android.settings", minDelayMs = 350L, maxActionsPerMinute = 40),
            AppPacingRecord("com.google.android.apps.messaging", minDelayMs = 900L, maxActionsPerMinute = 15),
            AppPacingRecord("com.google.android.deskclock", minDelayMs = 400L, maxActionsPerMinute = 30),
        )
    }
}
