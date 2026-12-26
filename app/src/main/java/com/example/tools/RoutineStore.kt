package com.example.tools

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

data class FeriRoutine(
    val id: String,
    val name: String,
    val scheduleSpec: String, // e.g. "07:00 DAILY", "EVERY 30M", "ON NOTIF: messaging"
    val targetGoalOrSkill: String,
    val isSkillId: Boolean,
    val enabled: Boolean = true,
    val lastRunStatus: String = "IDLE",
)

/**
 * Persistent cron/trigger routines registry backing background automations.
 */
class RoutineStore(context: Context?) {

    private val file: File? = context?.let { File(it.filesDir, "ferimind_routines.json") }
    private var memoryRoutines: List<FeriRoutine> = defaultRoutines()

    @Synchronized
    fun load(): List<FeriRoutine> {
        val f = file ?: return memoryRoutines
        if (!f.exists()) {
            val defaults = defaultRoutines()
            save(defaults)
            return defaults
        }
        return runCatching {
            val arr = JSONArray(f.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        FeriRoutine(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            scheduleSpec = o.optString("schedule"),
                            targetGoalOrSkill = o.optString("target"),
                            isSkillId = o.optBoolean("is_skill", false),
                            enabled = o.optBoolean("enabled", true),
                            lastRunStatus = o.optString("last_status", "IDLE"),
                        ),
                    )
                }
            }
        }.getOrDefault(defaultRoutines())
    }

    @Synchronized
    fun save(routines: List<FeriRoutine>) {
        memoryRoutines = routines
        val f = file ?: return
        val arr = JSONArray()
        routines.forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("name", r.name)
                    .put("schedule", r.scheduleSpec)
                    .put("target", r.targetGoalOrSkill)
                    .put("is_skill", r.isSkillId)
                    .put("enabled", r.enabled)
                    .put("last_status", r.lastRunStatus),
            )
        }
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeText(arr.toString())
        if (f.exists()) f.delete()
        tmp.renameTo(f)
    }

    companion object {
        fun defaultRoutines(): List<FeriRoutine> = listOf(
            FeriRoutine(
                id = "rt_morning_brief",
                name = "Morning Alarm Check",
                scheduleSpec = "06:45 DAILY",
                targetGoalOrSkill = "sk_clock_alarm",
                isSkillId = true,
                enabled = true,
            ),
            FeriRoutine(
                id = "rt_wifi_audit",
                name = "Network Toggle Check",
                scheduleSpec = "EVERY 4H",
                targetGoalOrSkill = "sk_wifi_toggle",
                isSkillId = true,
                enabled = false,
            ),
            FeriRoutine(
                id = "rt_msg_digest",
                name = "Message Triage",
                scheduleSpec = "ON NOTIF: messaging",
                targetGoalOrSkill = "Check latest message notification and summarize for Ekansh",
                isSkillId = false,
                enabled = true,
            ),
        )
    }
}
