package com.example.mind

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

interface MindStore {
    fun saveCheckpoint(checkpoint: MindCheckpoint)
    fun loadCheckpoint(): MindCheckpoint?
    fun clearCheckpoint()
    fun loadNotes(): List<MindNote>
    fun saveNotes(notes: List<MindNote>)
}

class InMemoryMindStore : MindStore {
    private var checkpoint: MindCheckpoint? = null
    private var notes: List<MindNote> = emptyList()

    override fun saveCheckpoint(checkpoint: MindCheckpoint) {
        this.checkpoint = checkpoint
    }

    override fun loadCheckpoint(): MindCheckpoint? = checkpoint

    override fun clearCheckpoint() {
        checkpoint = null
    }

    override fun loadNotes(): List<MindNote> = notes

    override fun saveNotes(notes: List<MindNote>) {
        this.notes = notes
    }
}

class FileMindStore(context: Context) : MindStore {

    private val checkpointFile = File(context.filesDir, "ferimind_checkpoint.json")
    private val notesFile = File(context.filesDir, "ferimind_notes.json")

    @Synchronized
    override fun saveCheckpoint(checkpoint: MindCheckpoint) {
        val obj = JSONObject()
        obj.put("goal", checkpoint.goal)
        obj.put("milestone_idx", checkpoint.milestoneIdx)
        obj.put("round", checkpoint.round)
        obj.put("summary", checkpoint.summary)
        obj.put("status", checkpoint.status.name)
        obj.put("updated_at_ms", checkpoint.updatedAtMs)
        obj.put("elapsed_ms", checkpoint.elapsedMs)
        obj.put("last_diff", checkpoint.lastDiff)
        obj.put("last_result", checkpoint.lastResult)
        if (!checkpoint.lastAnswer.isNullOrBlank()) obj.put("last_answer", checkpoint.lastAnswer)
        if (!checkpoint.handoverReason.isNullOrBlank()) obj.put("handover_reason", checkpoint.handoverReason)

        val planArr = JSONArray()
        checkpoint.plan.forEach { m ->
            planArr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("title", m.title)
                    .put("done", m.done),
            )
        }
        obj.put("plan", planArr)
        obj.put("notes", JSONArray(checkpoint.notes))

        val tailArr = JSONArray()
        checkpoint.historyTail.forEach { entry ->
            tailArr.put(
                JSONObject()
                    .put("round", entry.round)
                    .put("think", entry.think)
                    .put("action", entry.actionSummary)
                    .put("result", entry.resultCode)
                    .put("diff", entry.diffSummary)
                    .put("ts", entry.timestampMs),
            )
        }
        obj.put("history_tail", tailArr)

        checkpoint.pendingAction?.let { a ->
            val argsObj = JSONObject()
            a.args.forEach { (k, v) -> argsObj.put(k, v) }
            obj.put("pending_action", JSONObject().put("name", a.name).put("args", argsObj))
        }

        atomicWrite(checkpointFile, obj.toString())
    }

    @Synchronized
    override fun loadCheckpoint(): MindCheckpoint? {
        if (!checkpointFile.exists()) return null
        return runCatching {
            val obj = JSONObject(checkpointFile.readText())
            val planArr = obj.optJSONArray("plan") ?: JSONArray()
            val plan = buildList {
                for (i in 0 until planArr.length()) {
                    val m = planArr.getJSONObject(i)
                    add(
                        Milestone(
                            id = m.optString("id", "m${i + 1}"),
                            title = m.optString("title", "Step ${i + 1}"),
                            done = m.optBoolean("done", false),
                        ),
                    )
                }
            }
            val notesArr = obj.optJSONArray("notes") ?: JSONArray()
            val notes = buildList {
                for (i in 0 until notesArr.length()) add(notesArr.getString(i))
            }
            val tailArr = obj.optJSONArray("history_tail") ?: JSONArray()
            val tail = buildList {
                for (i in 0 until tailArr.length()) {
                    val e = tailArr.getJSONObject(i)
                    add(
                        RoundTranscriptEntry(
                            round = e.optInt("round"),
                            think = e.optString("think"),
                            actionSummary = e.optString("action"),
                            resultCode = e.optString("result"),
                            diffSummary = e.optString("diff"),
                            timestampMs = e.optLong("ts"),
                        ),
                    )
                }
            }
            val pendingObj = obj.optJSONObject("pending_action")
            val pendingAction = pendingObj?.let { p ->
                val argsMap = mutableMapOf<String, String>()
                val argsObj = p.optJSONObject("args")
                if (argsObj != null) {
                    val keys = argsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        argsMap[k] = argsObj.optString(k)
                    }
                }
                MindAction(name = p.optString("name"), args = argsMap)
            }
            val status = runCatching {
                TaskStatus.valueOf(obj.optString("status", TaskStatus.IDLE.name))
            }.getOrDefault(TaskStatus.IDLE)

            MindCheckpoint(
                goal = obj.optString("goal"),
                plan = plan,
                milestoneIdx = obj.optInt("milestone_idx", 0),
                round = obj.optInt("round", 0),
                notes = notes,
                summary = obj.optString("summary"),
                historyTail = tail,
                status = status,
                updatedAtMs = obj.optLong("updated_at_ms", 0L),
                elapsedMs = obj.optLong("elapsed_ms", 0L),
                lastDiff = obj.optString("last_diff"),
                lastResult = obj.optString("last_result"),
                lastAnswer = obj.optString("last_answer").takeIf { it.isNotBlank() },
                pendingAction = pendingAction,
                handoverReason = obj.optString("handover_reason").takeIf { it.isNotBlank() },
            )
        }.getOrNull()
    }

    @Synchronized
    override fun clearCheckpoint() {
        if (checkpointFile.exists()) checkpointFile.delete()
    }

    @Synchronized
    override fun loadNotes(): List<MindNote> {
        if (!notesFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(notesFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val n = arr.getJSONObject(i)
                    add(
                        MindNote(
                            id = n.optLong("id", i.toLong()),
                            text = n.optString("text"),
                            createdAtMs = n.optLong("ts", 0L),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    override fun saveNotes(notes: List<MindNote>) {
        val arr = JSONArray()
        notes.forEach { note ->
            arr.put(
                JSONObject()
                    .put("id", note.id)
                    .put("text", note.text)
                    .put("ts", note.createdAtMs),
            )
        }
        atomicWrite(notesFile, arr.toString())
    }

    private fun atomicWrite(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content)
        if (target.exists()) target.delete()
        tmp.renameTo(target)
    }
}
