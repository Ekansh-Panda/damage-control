package com.example.tools

import android.content.Context
import com.example.core.HandCommand
import com.example.core.HandResult
import com.example.core.HandsController
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

data class SkillStep(
    val actionName: String,
    val arg: String,
    val expectedPackage: String = "",
)

data class CompiledSkill(
    val id: String,
    val name: String,
    val description: String,
    val targetPackage: String,
    val steps: List<SkillStep>,
    val runCount: Int = 0,
)

data class SkillReplayResult(
    val completed: Boolean,
    val executedSteps: Int,
    val failedAtStep: Int?,
    val detail: String,
    val shouldFallbackToMind: Boolean,
)

/**
 * PhoneCLI-inspired App Navigation Maps & Compiled Skills library.
 * "Commands handle what is known, and vision/LLM handles what is new."
 * Replays deterministic zero-LLM step sequences and signals clean fallback if the UI diverges.
 */
class SkillMapStore(private val context: Context?) {

    private val file: File? = context?.let { File(it.filesDir, "ferimind_skills.json") }
    private var memorySkills: List<CompiledSkill> = defaultSkills()

    @Synchronized
    fun loadSkills(): List<CompiledSkill> {
        val f = file ?: return memorySkills
        if (!f.exists()) {
            val defaults = defaultSkills()
            saveSkills(defaults)
            return defaults
        }
        return runCatching {
            val arr = JSONArray(f.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val stepsArr = obj.optJSONArray("steps") ?: JSONArray()
                    val steps = buildList {
                        for (j in 0 until stepsArr.length()) {
                            val s = stepsArr.getJSONObject(j)
                            add(
                                SkillStep(
                                    actionName = s.optString("action"),
                                    arg = s.optString("arg"),
                                    expectedPackage = s.optString("pkg"),
                                ),
                            )
                        }
                    }
                    add(
                        CompiledSkill(
                            id = obj.optString("id"),
                            name = obj.optString("name"),
                            description = obj.optString("desc"),
                            targetPackage = obj.optString("target_pkg"),
                            steps = steps,
                            runCount = obj.optInt("runs", 0),
                        ),
                    )
                }
            }
        }.getOrDefault(defaultSkills())
    }

    @Synchronized
    fun saveSkills(skills: List<CompiledSkill>) {
        memorySkills = skills
        val f = file ?: return
        val arr = JSONArray()
        skills.forEach { sk ->
            val stepsArr = JSONArray()
            sk.steps.forEach { st ->
                stepsArr.put(
                    JSONObject()
                        .put("action", st.actionName)
                        .put("arg", st.arg)
                        .put("pkg", st.expectedPackage),
                )
            }
            arr.put(
                JSONObject()
                    .put("id", sk.id)
                    .put("name", sk.name)
                    .put("desc", sk.description)
                    .put("target_pkg", sk.targetPackage)
                    .put("runs", sk.runCount)
                    .put("steps", stepsArr),
            )
        }
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeText(arr.toString())
        if (f.exists()) f.delete()
        tmp.renameTo(f)
    }

    suspend fun replaySkill(
        skill: CompiledSkill,
        controller: HandsController,
    ): SkillReplayResult {
        var executed = 0
        for ((index, step) in skill.steps.withIndex()) {
            if (controller.isKilled.value) {
                return SkillReplayResult(
                    completed = false,
                    executedSteps = executed,
                    failedAtStep = index,
                    detail = "killed",
                    shouldFallbackToMind = false,
                )
            }
            val cmd = when (step.actionName.lowercase()) {
                "open_app" -> HandCommand.OpenApp(step.arg)
                "tap_text" -> HandCommand.TapText(step.arg)
                "type" -> HandCommand.TypeText(step.arg)
                "back" -> HandCommand.Back
                "home" -> HandCommand.Home
                else -> return SkillReplayResult(
                    completed = false,
                    executedSteps = executed,
                    failedAtStep = index,
                    detail = "unknown_step:${step.actionName}",
                    shouldFallbackToMind = true,
                )
            }
            val res: HandResult = controller.execute(cmd)
            if (res.code == "killed" || res.code == "confirm_required") {
                return SkillReplayResult(
                    completed = false,
                    executedSteps = executed,
                    failedAtStep = index,
                    detail = res.code,
                    shouldFallbackToMind = false,
                )
            }
            if (!res.isSuccess) {
                return SkillReplayResult(
                    completed = false,
                    executedSteps = executed,
                    failedAtStep = index,
                    detail = "${step.actionName}(${step.arg}) -> ${res.code}",
                    shouldFallbackToMind = true,
                )
            }
            executed++
        }
        val bumped = loadSkills().map {
            if (it.id == skill.id) it.copy(runCount = it.runCount + 1) else it
        }
        saveSkills(bumped)
        return SkillReplayResult(
            completed = true,
            executedSteps = executed,
            failedAtStep = null,
            detail = "Completed ${skill.name} ($executed deterministic steps)",
            shouldFallbackToMind = false,
        )
    }

    companion object {
        fun defaultSkills(): List<CompiledSkill> = listOf(
            CompiledSkill(
                id = "sk_wifi_toggle",
                name = "Toggle Wi-Fi",
                description = "Fast deterministic Settings -> Wi-Fi map (zero LLM tokens).",
                targetPackage = "com.android.settings",
                steps = listOf(
                    SkillStep("open_app", "com.android.settings", "com.android.settings"),
                    SkillStep("tap_text", "Wi-Fi", "com.android.settings"),
                ),
            ),
            CompiledSkill(
                id = "sk_clock_alarm",
                name = "Toggle 07:00 Alarm",
                description = "Opens Clock and toggles the Weekday 07:00 alarm.",
                targetPackage = "com.google.android.deskclock",
                steps = listOf(
                    SkillStep("open_app", "com.google.android.deskclock", "com.google.android.deskclock"),
                    SkillStep("tap_text", "07:00 Weekday", "com.google.android.deskclock"),
                ),
            ),
            CompiledSkill(
                id = "sk_security_check",
                name = "Open Security Screen",
                description = "Navigates directly to Security & Password (refuses typing into password).",
                targetPackage = "com.android.settings",
                steps = listOf(
                    SkillStep("open_app", "com.android.settings", "com.android.settings"),
                    SkillStep("tap_text", "Security", "com.android.settings"),
                ),
            ),
        )
    }
}
