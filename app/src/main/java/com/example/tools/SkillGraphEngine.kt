package com.example.tools

import android.content.Context
import com.example.core.HandCommand
import com.example.core.HandsController
import com.example.core.ScreenSnapshot
import com.example.core.UiNode
import java.io.File
import java.security.MessageDigest
import java.util.ArrayDeque
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stable screen fingerprint resilient to dynamic content (clock digits, counters, timestamps).
 */
object ScreenFingerprint {
    fun of(snapshot: ScreenSnapshot): String {
        val normalizedLabels = snapshot.nodes
            .filter { it.clickable || it.editable || !it.viewId.isNullOrBlank() }
            .mapNotNull { n ->
                val raw = n.viewId?.substringAfterLast('/') ?: n.text ?: n.contentDescription
                raw?.lowercase()
                    ?.replace(Regex("\\d+"), "#")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            }
            .distinct()
            .sorted()
            .take(40)
        val seed = "${snapshot.packageName}|${normalizedLabels.joinToString(",")}"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }
}

data class SkillGraphEdge(
    val fromScreenId: String,
    val actionName: String,
    val arg: String,
    val toScreenId: String,
    val packageName: String,
    val successCount: Int = 1,
    val failCount: Int = 0,
    val avgLatencyMs: Long = 0L,
) {
    val reliability: Float
        get() = (successCount + 1f) / (successCount + failCount + 2f)
}

data class ExplorationReport(
    val targetPackage: String,
    val screensVisited: Int,
    val edgesDiscovered: Int,
    val actionsExecuted: Int,
    val stoppedReason: String,
)

/**
 * P3 Auto Skill Graph & Safe Explorer.
 * Upgrades linear SkillMapStore into a self-building directed UI state graph:
 * - Passive learning: records every successful Mind action transition & compiles loop-free skills
 * - Self-healing BFS detour: finds shortest reliable route between any two mapped screens
 * - Safe sandboxed crawler: maps apps with 0 LLM tokens while blocking destructive actions
 */
class SkillGraphEngine(
    context: Context?,
    private val skillStore: SkillMapStore,
) {
    private val file: File? = context?.let { File(it.filesDir, "ferimind_skill_graph.json") }
    private val edges = mutableListOf<SkillGraphEdge>()

    init {
        load()
    }

    @Synchronized
    fun recordTransition(
        from: ScreenSnapshot,
        actionName: String,
        arg: String,
        to: ScreenSnapshot,
        succeeded: Boolean,
        latencyMs: Long = 0L,
    ) {
        val fromId = ScreenFingerprint.of(from)
        val toId = ScreenFingerprint.of(to)
        val act = actionName.trim().lowercase()
        if (act.isEmpty()) return

        val idx = edges.indexOfFirst {
            it.fromScreenId == fromId && it.actionName == act && it.arg == arg && it.toScreenId == toId
        }
        if (idx >= 0) {
            val cur = edges[idx]
            val nextSuccess = if (succeeded) cur.successCount + 1 else cur.successCount
            val nextFail = if (!succeeded) cur.failCount + 1 else cur.failCount
            val total = (nextSuccess + nextFail).coerceAtLeast(1)
            edges[idx] = cur.copy(
                successCount = nextSuccess,
                failCount = nextFail,
                avgLatencyMs = ((cur.avgLatencyMs * (total - 1)) + latencyMs) / total,
            )
        } else {
            edges.add(
                SkillGraphEdge(
                    fromScreenId = fromId,
                    actionName = act,
                    arg = arg,
                    toScreenId = toId,
                    packageName = to.packageName.ifBlank { from.packageName },
                    successCount = if (succeeded) 1 else 0,
                    failCount = if (!succeeded) 1 else 0,
                    avgLatencyMs = latencyMs,
                ),
            )
        }
        save()
    }

    /**
     * Shortest reliable path between two screens using BFS over edges with reliability >= 0.4.
     */
    @Synchronized
    fun findPath(fromScreenId: String, toScreenId: String, maxHops: Int = 8): List<SkillGraphEdge> {
        if (fromScreenId == toScreenId) return emptyList()
        val queue = ArrayDeque<List<SkillGraphEdge>>()
        val visited = mutableSetOf(fromScreenId)

        for (e in edges.filter { it.fromScreenId == fromScreenId && it.reliability >= 0.4f }) {
            queue.add(listOf(e))
        }
        while (queue.isNotEmpty()) {
            val path = queue.removeFirst()
            val last = path.last()
            if (last.toScreenId == toScreenId) return path
            if (path.size >= maxHops || !visited.add(last.toScreenId)) continue
            edges.asSequence()
                .filter { it.fromScreenId == last.toScreenId && it.reliability >= 0.4f && it.toScreenId !in visited }
                .sortedByDescending { it.reliability }
                .forEach { queue.add(path + it) }
        }
        return emptyList()
    }

    /**
     * Passive compiler: strips backtracks, duplicates, and failed steps from a live Mind trace,
     * saving a reusable 0-token CompiledSkill into SkillMapStore.
     */
    @Synchronized
    fun compileTraceToSkill(
        goal: String,
        targetPackage: String,
        rawSteps: List<SkillStep>,
    ): CompiledSkill? {
        val cleaned = mutableListOf<SkillStep>()
        for (step in rawSteps) {
            val act = step.actionName.lowercase()
            if (act !in SUPPORTED_ACTIONS) continue
            if (act == "back" && cleaned.isNotEmpty() && cleaned.last().actionName != "open_app") {
                cleaned.removeAt(cleaned.lastIndex)
                continue
            }
            if (cleaned.lastOrNull()?.let { it.actionName == act && it.arg == step.arg } == true) {
                continue
            }
            cleaned.add(step)
        }
        if (cleaned.isEmpty()) return null
        val id = "auto_${System.currentTimeMillis()}"
        val skill = CompiledSkill(
            id = id,
            name = goal.trim().take(36).ifBlank { "Auto Flow" },
            description = "Auto-compiled from verified trace (${cleaned.size} steps, 0 LLM tokens on replay).",
            targetPackage = targetPackage,
            steps = cleaned,
        )
        val existing = skillStore.loadSkills()
        val duplicate = existing.any {
            it.targetPackage == skill.targetPackage && it.steps == skill.steps
        }
        if (!duplicate) {
            skillStore.saveSkills(existing + skill)
        }
        return skill
    }

    /**
     * Safe read-only BFS explorer: maps an app's UI graph with 0 LLM tokens.
     * Skips destructive buttons, password fields, and honors KILL immediately.
     */
    suspend fun exploreApp(
        targetPackage: String,
        controller: HandsController,
        maxActions: Int = 20,
    ): ExplorationReport {
        if (targetPackage.isBlank()) {
            return ExplorationReport(targetPackage, 0, 0, 0, "empty_package")
        }
        val visitedScreens = mutableSetOf<String>()
        val triedControls = mutableSetOf<String>()
        var actionsDone = 0
        var edgesAdded = 0

        val openRes = controller.execute(HandCommand.OpenApp(targetPackage))
        if (!openRes.isSuccess) {
            return ExplorationReport(targetPackage, 0, 0, 0, "open_failed:${openRes.code}")
        }

        while (actionsDone < maxActions) {
            if (controller.isKilled.value) {
                return ExplorationReport(targetPackage, visitedScreens.size, edgesAdded, actionsDone, "killed")
            }
            val before = controller.activeDriver().snapshot()
            val screenId = ScreenFingerprint.of(before)
            visitedScreens.add(screenId)

            val candidate = before.nodes.firstOrNull { node ->
                val label = (node.text ?: node.contentDescription).orEmpty().trim()
                val key = "$screenId:$label"
                isSafeToExplore(node, label) && key !in triedControls
            }

            if (candidate == null) {
                controller.execute(HandCommand.Back)
                actionsDone++
                val afterBack = controller.activeDriver().snapshot()
                if (afterBack.packageName != targetPackage) break
                continue
            }

            val label = (candidate.text ?: candidate.contentDescription).orEmpty().trim()
            triedControls.add("$screenId:$label")
            val started = System.currentTimeMillis()
            val res = controller.execute(HandCommand.TapText(label))
            val latency = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            actionsDone++
            val after = controller.activeDriver().snapshot()
            recordTransition(before, "tap_text", label, after, res.isSuccess, latency)
            if (res.isSuccess) edgesAdded++
            if (after.packageName != targetPackage) {
                controller.execute(HandCommand.Back)
            }
        }
        return ExplorationReport(targetPackage, visitedScreens.size, edgesAdded, actionsDone, "budget_complete")
    }

    @Synchronized
    fun edgeCount(): Int = edges.size

    @Synchronized
    fun allEdges(): List<SkillGraphEdge> = edges.toList()

    @Synchronized
    fun clearGraph() {
        edges.clear()
        file?.delete()
    }

    private fun load() {
        val f = file ?: return
        if (!f.exists()) return
        runCatching {
            val arr = JSONArray(f.readText())
            edges.clear()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                edges.add(
                    SkillGraphEdge(
                        fromScreenId = o.optString("from"),
                        actionName = o.optString("action"),
                        arg = o.optString("arg"),
                        toScreenId = o.optString("to"),
                        packageName = o.optString("pkg"),
                        successCount = o.optInt("ok", 1),
                        failCount = o.optInt("fail", 0),
                        avgLatencyMs = o.optLong("lat", 0L),
                    ),
                )
            }
        }
    }

    private fun save() {
        val f = file ?: return
        runCatching {
            val arr = JSONArray()
            edges.takeLast(800).forEach { e ->
                arr.put(
                    JSONObject()
                        .put("from", e.fromScreenId)
                        .put("action", e.actionName)
                        .put("arg", e.arg)
                        .put("to", e.toScreenId)
                        .put("pkg", e.packageName)
                        .put("ok", e.successCount)
                        .put("fail", e.failCount)
                        .put("lat", e.avgLatencyMs),
                )
            }
            val tmp = File(f.parentFile, "${f.name}.tmp")
            tmp.writeText(arr.toString())
            if (f.exists()) f.delete()
            tmp.renameTo(f)
        }
    }

    companion object {
        private val SUPPORTED_ACTIONS = setOf("open_app", "tap_text", "type", "back", "home")
        private val DESTRUCTIVE_TERMS = listOf(
            "pay", "buy", "purchase", "checkout", "send", "delete", "remove", "uninstall",
            "sign out", "log out", "logout", "reset", "factory", "transfer", "confirm order",
            "place order", "deactivate", "erase", "format", "clear all",
        )

        fun isSafeToExplore(node: UiNode, label: String): Boolean {
            if (!node.clickable || node.isPassword || node.editable) return false
            if (label.isBlank() || label.length > 48) return false
            val lower = label.lowercase()
            return DESTRUCTIVE_TERMS.none { lower.contains(it) }
        }
    }
}
