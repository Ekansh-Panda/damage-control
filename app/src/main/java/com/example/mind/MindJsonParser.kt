package com.example.mind

import com.example.core.MAX_SNAPSHOT_NODES
import com.example.core.ScreenSnapshot
import org.json.JSONArray
import org.json.JSONObject

object MindJsonParser {

    fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
        val unfenced = when {
            trimmed.startsWith("```json", ignoreCase = true) ->
                trimmed.removePrefix("```json").removePrefix("```JSON").removeSuffix("```").trim()
            trimmed.startsWith("```") ->
                trimmed.removePrefix("```").removeSuffix("```").trim()
            else -> trimmed
        }
        val start = unfenced.indexOf('{')
        val end = unfenced.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return unfenced.substring(start, end + 1)
        }
        return unfenced
    }

    fun parsePlan(raw: String): Result<MindPlan> = runCatching {
        val obj = JSONObject(extractJsonObject(raw))
        val arr = obj.getJSONArray("milestones")
        val list = buildList {
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val id = item.optString("id").ifBlank { "m${i + 1}" }
                val title = item.getString("title").trim()
                val done = item.optBoolean("done", false)
                require(title.isNotEmpty()) { "Milestone title is blank" }
                add(Milestone(id = id, title = title, done = done))
            }
        }
        require(list.isNotEmpty()) { "Plan must contain at least one milestone" }
        MindPlan(list)
    }

    fun parseDecision(raw: String): Result<MindDecision> = runCatching {
        val obj = JSONObject(extractJsonObject(raw))
        val think = obj.optString("think").trim()
        val actionObj = obj.optJSONObject("action")
        val action = actionObj?.let { a ->
            val name = a.optString("name").trim()
            if (name.isEmpty()) null
            else {
                val argsMap = mutableMapOf<String, String>()
                val argsObj = a.optJSONObject("args")
                if (argsObj != null) {
                    val keys = argsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        argsMap[k] = argsObj.opt(k)?.toString().orEmpty()
                    }
                }
                MindAction(name = name, args = argsMap)
            }
        }
        val finished = obj.optBoolean("finished", false)
        require(finished || action != null) { "Decision must include either action or finished=true" }

        val facts = parseFactTriples(obj.optJSONArray("facts"))

        MindDecision(
            think = think,
            action = action,
            note = obj.optString("note").takeIf { it.isNotBlank() && it != "null" },
            milestoneDone = obj.optString("milestone_done").takeIf { it.isNotBlank() && it != "null" },
            finished = finished,
            answer = obj.optString("answer").takeIf { it.isNotBlank() && it != "null" },
            sensitive = obj.optBoolean("sensitive", false),
            needsHandover = obj.optBoolean("needs_handover", false),
            handoverReason = obj.optString("handover_reason").takeIf { it.isNotBlank() && it != "null" },
            facts = facts,
        )
    }

    fun parseFactTriples(arr: JSONArray?): List<Triple<String, String, String>> {
        if (arr == null || arr.length() == 0) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONArray(i) ?: continue
                if (item.length() < 3) continue
                val s = item.optString(0).trim()
                val r = item.optString(1).trim()
                val o = item.optString(2).trim()
                if (s.isNotEmpty() && r.isNotEmpty() && o.isNotEmpty()) {
                    add(Triple(s.take(80), r.take(40), o.take(120)))
                }
            }
        }
    }

    /**
     * Ultra-compact indexed UI DSL achieving ~85-90% fewer tokens than verbose JSON node objects.
     * Format per line: `idx|flags|label|cx,cy` where flags: B=button/click, E=edit, P=password, S=scroll, T=text.
     */
    fun buildCompressedDsl(snapshot: ScreenSnapshot, maxNodes: Int = 80): String {
        if (snapshot.nodes.isEmpty()) return ""
        return buildString {
            var emitted = 0
            for (node in snapshot.nodes) {
                if (emitted >= maxNodes) break
                val rawLabel = (node.text ?: node.contentDescription ?: node.viewId?.substringAfterLast('/'))
                    ?.replace('\n', ' ')
                    ?.replace('|', '/')
                    ?.trim()
                    .orEmpty()
                val isInteractive = node.clickable || node.editable || node.isPassword || node.scrollable
                if (rawLabel.isEmpty() && !isInteractive) continue
                val flags = buildString {
                    if (node.isPassword) append('P')
                    else if (node.editable) append('E')
                    else if (node.clickable) append('B')
                    if (node.scrollable) append('S')
                    if (isEmpty()) append('T')
                }
                val cx = (node.bounds.left + node.bounds.right) / 2
                val cy = (node.bounds.top + node.bounds.bottom) / 2
                if (emitted > 0) append('\n')
                append(node.index).append('|').append(flags).append('|')
                append(rawLabel.take(48)).append('|').append(cx).append(',').append(cy)
                emitted++
            }
        }
    }

    /**
     * Delta-only DSL between consecutive rounds so unchanged UI elements are never re-sent.
     */
    fun buildDeltaDsl(before: ScreenSnapshot, after: ScreenSnapshot, maxLines: Int = 50): String {
        if (before.packageName != after.packageName) {
            return buildCompressedDsl(after, maxNodes = maxLines)
        }
        val beforeLines = buildCompressedDsl(before, maxNodes = 100)
            .lineSequence().filter { it.isNotBlank() }.toSet()
        val afterLines = buildCompressedDsl(after, maxNodes = 100)
            .lineSequence().filter { it.isNotBlank() }.toSet()
        if (beforeLines == afterLines) return "=UNCHANGED"
        val added = (afterLines - beforeLines).take(maxLines).map { "+$it" }
        val removed = (beforeLines - afterLines).take(12).map { "-$it" }
        return (added + removed).joinToString("\n")
    }

    /**
     * Strict compact observation JSON. Supports optional compressed DSL table, delta-only mode,
     * and Pocket-HippoRAG memory hits while staying 100% text-only.
     */
    fun buildCompactObservation(
        goal: String,
        milestones: List<Milestone>,
        round: Int,
        snapshot: ScreenSnapshot,
        notes: List<String>,
        lastActionResult: String,
        diffSummary: String,
        historyTail: List<RoundTranscriptEntry>,
        runningSummary: String,
        userMessages: List<String>,
        memoryHits: List<String> = emptyList(),
        previousSnapshot: ScreenSnapshot? = null,
        useCompressedDsl: Boolean = false,
    ): String {
        val root = JSONObject()
        root.put("goal", goal)
        root.put("round", round)
        root.put("package", snapshot.packageName)

        val msArr = JSONArray()
        milestones.forEach { ms ->
            msArr.put(
                JSONObject()
                    .put("id", ms.id)
                    .put("title", ms.title)
                    .put("done", ms.done),
            )
        }
        root.put("milestones", msArr)

        if (useCompressedDsl) {
            val dsl = if (previousSnapshot != null && round > 1) {
                buildDeltaDsl(previousSnapshot, snapshot)
            } else {
                buildCompressedDsl(snapshot)
            }
            root.put("ui_dsl", dsl)
        } else {
            val nodeArr = JSONArray()
            snapshot.nodes.take(MAX_SNAPSHOT_NODES).forEach { node ->
                val obj = JSONObject()
                if (!node.text.isNullOrBlank()) obj.put("text", node.text)
                if (!node.viewId.isNullOrBlank()) obj.put("id", node.viewId)
                obj.put("bounds", node.bounds.toCompactString())
                if (node.clickable) obj.put("clickable", true)
                if (node.editable) obj.put("editable", true)
                if (node.isPassword) obj.put("password", true)
                nodeArr.put(obj)
            }
            root.put("nodes", nodeArr)
        }

        if (memoryHits.isNotEmpty()) {
            root.put("memory", JSONArray(memoryHits.take(5)))
        }
        root.put("notes", JSONArray(notes.takeLast(6)))
        root.put("last_action_result", lastActionResult)
        root.put("screen_diff", diffSummary)
        if (runningSummary.isNotBlank()) root.put("summary", runningSummary)

        val tailArr = JSONArray()
        val tailLimit = if (useCompressedDsl) 2 else 6
        historyTail.takeLast(tailLimit).forEach { entry ->
            tailArr.put(
                JSONObject()
                    .put("round", entry.round)
                    .apply { if (!useCompressedDsl) put("think", entry.think) }
                    .put("action", entry.actionSummary)
                    .put("result", entry.resultCode),
            )
        }
        root.put("recent_rounds", tailArr)

        if (userMessages.isNotEmpty()) {
            root.put("user_messages", JSONArray(userMessages))
        }
        return root.toString()
    }

    fun assertTextOnlyPayload(payload: String): Boolean {
        val lower = payload.replace("\\/", "/").lowercase()
        val forbiddenKeys = listOf(
            "\"inline_data\"",
            "\"inlinedata\"",
            "\"file_data\"",
            "\"filedata\"",
            "\"screenshot\"",
            "data:image/",
            "\"mime_type\":\"image/",
        )
        return forbiddenKeys.none { lower.contains(it) }
    }

    fun computeScreenDiff(before: ScreenSnapshot, after: ScreenSnapshot): String {
        if (before.packageName != after.packageName) {
            return "pkg: ${before.packageName.ifBlank { "none" }} -> ${after.packageName.ifBlank { "none" }} (${after.nodes.size} nodes)"
        }
        val beforeTexts = before.nodes.mapNotNull { it.text }.toSet()
        val afterTexts = after.nodes.mapNotNull { it.text }.toSet()
        val added = (afterTexts - beforeTexts).take(4)
        val removed = (beforeTexts - afterTexts).take(4)
        if (added.isEmpty() && removed.isEmpty()) {
            return "no text delta (${after.nodes.size} nodes)"
        }
        return buildString {
            if (added.isNotEmpty()) append("+${added.joinToString(", ")}")
            if (added.isNotEmpty() && removed.isNotEmpty()) append(" | ")
            if (removed.isNotEmpty()) append("-${removed.joinToString(", ")}")
        }
    }
}
