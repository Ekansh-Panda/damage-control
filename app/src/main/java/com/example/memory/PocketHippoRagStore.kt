package com.example.memory

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlin.math.exp
import kotlin.math.sqrt

data class MemoryRecord(
    val id: Long,
    val content: String,
    val source: String = "agent",
    val packageName: String = "",
    val importance: Float = 0.5f,
    val createdAtMs: Long = System.currentTimeMillis(),
    val lastAccessedMs: Long = createdAtMs,
    val accessCount: Int = 1,
    val pinned: Boolean = false,
)

data class KgTriple(
    val subject: String,
    val relation: String,
    val obj: String,
    val weight: Float = 1.0f,
    val memoryId: Long = -1L,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

data class MemoryHit(
    val record: MemoryRecord,
    val score: Float,
    val via: String,
)

/**
 * Pluggable text embedder interface. Defaults to zero-dependency LocalFeatureHasherEmbedder
 * (128-dim INT8 quantized, <1ms, 0 MB download). Can be swapped at runtime for ONNX MiniLM-L6-v2.
 */
interface TextEmbedder {
    val dimensions: Int
    fun embedInt8(text: String): ByteArray
}

object LocalFeatureHasherEmbedder : TextEmbedder {
    override val dimensions: Int = 128

    override fun embedInt8(text: String): ByteArray {
        val vec = FloatArray(dimensions)
        val tokens = text.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }

        for (tok in tokens) {
            addFeature(vec, tok, 1.4f)
            if (tok.length >= 4) {
                for (i in 0..tok.length - 3) {
                    addFeature(vec, tok.substring(i, i + 3), 0.5f)
                }
            }
        }
        val norm = sqrt(vec.fold(0f) { acc, v -> acc + v * v })
        val out = ByteArray(dimensions)
        if (norm > 1e-6f) {
            for (i in 0 until dimensions) {
                out[i] = ((vec[i] / norm) * 127f).toInt().coerceIn(-127, 127).toByte()
            }
        }
        return out
    }

    private fun addFeature(vec: FloatArray, feature: String, weight: Float) {
        val h = feature.hashCode()
        val idx = (h and 0x7FFFFFFF) % dimensions
        val sign = if ((h and 0x100000) == 0) 1f else -1f
        vec[idx] += sign * weight
    }

    fun cosineInt8(a: ByteArray, b: ByteArray): Float {
        val n = minOf(a.size, b.size)
        if (n == 0) return 0f
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in 0 until n) {
            val va = a[i].toFloat()
            val vb = b[i].toFloat()
            dot += va * vb
            na += va * va
            nb += vb * vb
        }
        val denom = sqrt(na) * sqrt(nb)
        return if (denom > 1e-6f) (dot / denom).coerceIn(-1f, 1f) else 0f
    }
}

/**
 * Pocket-HippoRAG: 100% on-device hybrid episodic + semantic + knowledge-graph memory.
 * Combines:
 * 1) Lexical keyword search (SQLite FTS5 when available, safe LIKE fallback otherwise)
 * 2) 128-dim INT8 quantized vector cosine similarity (0 API tokens)
 * 3) 2-hop Personalized PageRank (PPR-lite) over extracted (Subject, Relation, Object) triples
 * 4) Automatic secret/OTP redaction before persistence + idle consolidation/decay
 */
class PocketHippoRagStore(
    context: Context?,
    private val embedder: TextEmbedder = LocalFeatureHasherEmbedder,
    private val secretRedactor: (String) -> String = { defaultSecretRedact(it) },
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val dbHelper: MemoryDbHelper? = context?.let { MemoryDbHelper(it) }
    private val memRecords = mutableListOf<MemoryRecord>()
    private val memEmbeddings = mutableMapOf<Long, ByteArray>()
    private val memTriples = mutableListOf<KgTriple>()
    private var nextMemId = 1L

    @Synchronized
    fun remember(
        content: String,
        source: String = "agent",
        packageName: String = "",
        importance: Float = 0.5f,
        pinned: Boolean = false,
        triples: List<Triple<String, String, String>> = emptyList(),
    ): Long {
        val redacted = secretRedactor(content.trim())
        if (redacted.isEmpty()) return -1L
        val safePkg = packageName.trim().take(120)
        val now = clockMs()
        val emb = embedder.embedInt8(redacted)
        val clampedImp = importance.coerceIn(0.05f, 1.0f)

        val helper = dbHelper
        val id = if (helper != null) {
            val db = helper.writableDatabase
            val cv = ContentValues().apply {
                put("content", redacted)
                put("source", source.take(40))
                put("package_name", safePkg)
                put("importance", clampedImp)
                put("created_at_ms", now)
                put("last_accessed_ms", now)
                put("access_count", 1)
                put("embedding_blob", emb)
                put("pinned", if (pinned) 1 else 0)
            }
            val rowId = db.insert("memories", null, cv)
            if (rowId > 0L && helper.ftsEnabled) {
                runCatching {
                    val ftsCv = ContentValues().apply {
                        put("rowid", rowId)
                        put("content", redacted)
                    }
                    db.insert("memories_fts", null, ftsCv)
                }
            }
            rowId
        } else {
            val rowId = nextMemId++
            memRecords.add(
                MemoryRecord(
                    id = rowId,
                    content = redacted,
                    source = source.take(40),
                    packageName = safePkg,
                    importance = clampedImp,
                    createdAtMs = now,
                    lastAccessedMs = now,
                    accessCount = 1,
                    pinned = pinned,
                ),
            )
            memEmbeddings[rowId] = emb
            rowId
        }

        if (id > 0L && triples.isNotEmpty()) {
            for ((s, r, o) in triples) {
                addTriple(s, r, o, memoryId = id)
            }
        }
        return id
    }

    @Synchronized
    fun addTriple(
        subject: String,
        relation: String,
        obj: String,
        weight: Float = 1.0f,
        memoryId: Long = -1L,
    ) {
        val s = secretRedactor(subject.trim().take(80))
        val r = relation.trim().lowercase().take(40)
        val o = secretRedactor(obj.trim().take(120))
        if (s.isEmpty() || r.isEmpty() || o.isEmpty()) return
        val now = clockMs()
        val helper = dbHelper
        if (helper != null) {
            val db = helper.writableDatabase
            val srcId = upsertNode(db, s)
            val dstId = upsertNode(db, o)
            val cv = ContentValues().apply {
                put("src_id", srcId)
                put("relation", r)
                put("dst_id", dstId)
                put("memory_id", memoryId)
                put("weight", weight.coerceIn(0.1f, 5.0f))
                put("updated_at_ms", now)
            }
            db.insert("kg_edges", null, cv)
        } else {
            val idx = memTriples.indexOfFirst {
                it.subject.equals(s, true) && it.relation == r && it.obj.equals(o, true)
            }
            if (idx >= 0) {
                val cur = memTriples[idx]
                memTriples[idx] = cur.copy(weight = (cur.weight + 0.5f).coerceAtMost(5.0f), updatedAtMs = now)
            } else {
                memTriples.add(KgTriple(s, r, o, weight.coerceIn(0.1f, 5.0f), memoryId, now))
            }
        }
    }

    /**
     * Hybrid retrieval: FTS5/lexical + INT8 vector cosine + 2-hop Personalized PageRank over KG edges.
     */
    @Synchronized
    fun retrieve(query: String, limit: Int = 5): List<MemoryHit> {
        val cleaned = query.trim()
        if (cleaned.isEmpty() || limit <= 0) return emptyList()
        val now = clockMs()
        val queryEmb = embedder.embedInt8(cleaned)
        val queryTokens = cleaned.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .toSet()

        val allRecords = loadAllRecordsWithEmbeddings()
        if (allRecords.isEmpty()) return emptyList()

        val allTriples = loadAllTriples()
        val ftsMatchedIds = findLexicalMatches(cleaned, queryTokens)

        // 1) Base lexical + dense vector scores
        val baseScores = mutableMapOf<Long, Float>()
        val viaLabels = mutableMapOf<Long, String>()

        for ((rec, emb) in allRecords) {
            val cos = LocalFeatureHasherEmbedder.cosineInt8(queryEmb, emb).coerceAtLeast(0f)
            val lexBoost = if (rec.id in ftsMatchedIds) 0.45f else 0f
            val ageDays = ((now - rec.lastAccessedMs).coerceAtLeast(0L)) / 86_400_000.0
            val recency = exp(-ageDays / 30.0).toFloat()
            val score = (cos * 0.55f + lexBoost + rec.importance * 0.2f) * (0.65f + 0.35f * recency)
            if (score > 0.08f) {
                baseScores[rec.id] = score
                viaLabels[rec.id] = if (lexBoost > 0f && cos > 0.2f) "hybrid" else if (lexBoost > 0f) "fts" else "vec"
            }
        }

        // 2) 2-hop HippoRAG Personalized PageRank (PPR-lite) over KG triples
        if (allTriples.isNotEmpty() && queryTokens.isNotEmpty()) {
            val pprMemoryBoosts = runTwoHopPpr(queryTokens, allTriples, now)
            for ((memId, boost) in pprMemoryBoosts) {
                val prev = baseScores[memId] ?: 0f
                baseScores[memId] = prev + boost * 0.6f
                viaLabels[memId] = if (prev > 0f) "hipporag" else "kg_ppr"
            }
        }

        val byId = allRecords.associate { it.first.id to it.first }
        return baseScores.entries
            .sortedByDescending { it.value }
            .take(limit)
            .mapNotNull { (id, score) ->
                val rec = byId[id] ?: return@mapNotNull null
                MemoryHit(rec, score, viaLabels[id] ?: "vec")
            }
    }

    /**
     * Compact <=120-token bullet list suitable for direct injection into Mind observations.
     */
    @Synchronized
    fun retrievePromptBullets(query: String, limit: Int = 4): List<String> =
        retrieve(query, limit).map { hit ->
            hit.record.content.take(110)
        }

    @Synchronized
    fun recentMemories(limit: Int = 30): List<MemoryRecord> {
        val helper = dbHelper ?: return memRecords.sortedByDescending { it.createdAtMs }.take(limit)
        val db = helper.readableDatabase
        val out = mutableListOf<MemoryRecord>()
        db.rawQuery(
            "SELECT id, content, source, package_name, importance, created_at_ms, last_accessed_ms, access_count, pinned " +
                "FROM memories ORDER BY pinned DESC, created_at_ms DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out.add(readRecordCursor(c))
            }
        }
        return out
    }

    @Synchronized
    fun deleteMemory(id: Long) {
        val helper = dbHelper
        if (helper != null) {
            val db = helper.writableDatabase
            db.delete("memories", "id = ?", arrayOf(id.toString()))
            if (helper.ftsEnabled) {
                runCatching { db.delete("memories_fts", "rowid = ?", arrayOf(id.toString())) }
            }
            db.delete("kg_edges", "memory_id = ?", arrayOf(id.toString()))
        } else {
            memRecords.removeAll { it.id == id }
            memEmbeddings.remove(id)
            memTriples.removeAll { it.memoryId == id }
        }
    }

    @Synchronized
    fun clearAll() {
        val helper = dbHelper
        if (helper != null) {
            val db = helper.writableDatabase
            db.delete("memories", null, null)
            if (helper.ftsEnabled) runCatching { db.delete("memories_fts", null, null) }
            db.delete("kg_edges", null, null)
            db.delete("kg_nodes", null, null)
        } else {
            memRecords.clear()
            memEmbeddings.clear()
            memTriples.clear()
        }
    }

    /**
     * Idle consolidation: decays stale unpinned weights and caps memory rows cleanly.
     */
    @Synchronized
    fun consolidate(maxMemories: Int = 1000) {
        val all = recentMemories(limit = maxMemories + 250)
        if (all.size <= maxMemories) return
        val unpinnedByScore = all.filterNot { it.pinned }.sortedBy { it.importance * (1f + it.accessCount * 0.1f) }
        val toRemove = (all.size - maxMemories).coerceAtMost(unpinnedByScore.size)
        for (i in 0 until toRemove) {
            deleteMemory(unpinnedByScore[i].id)
        }
    }

    @Synchronized
    fun memoryCount(): Int {
        val helper = dbHelper ?: return memRecords.size
        val db = helper.readableDatabase
        return db.rawQuery("SELECT COUNT(*) FROM memories", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    @Synchronized
    fun tripleCount(): Int {
        val helper = dbHelper ?: return memTriples.size
        val db = helper.readableDatabase
        return db.rawQuery("SELECT COUNT(*) FROM kg_edges", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    private fun runTwoHopPpr(
        queryTokens: Set<String>,
        triples: List<KgTriple>,
        now: Long,
    ): Map<Long, Float> {
        val adjacency = mutableMapOf<String, MutableList<Pair<String, Float>>>()
        val nodeToMemories = mutableMapOf<String, MutableSet<Long>>()
        val seedNodes = mutableSetOf<String>()

        for (t in triples) {
            val s = t.subject.lowercase()
            val o = t.obj.lowercase()
            val ageDays = ((now - t.updatedAtMs).coerceAtLeast(0L)) / 86_400_000.0
            val w = t.weight * exp(-ageDays / 45.0).toFloat()
            adjacency.getOrPut(s) { mutableListOf() }.add(o to w)
            adjacency.getOrPut(o) { mutableListOf() }.add(s to w)
            if (t.memoryId > 0L) {
                nodeToMemories.getOrPut(s) { mutableSetOf() }.add(t.memoryId)
                nodeToMemories.getOrPut(o) { mutableSetOf() }.add(t.memoryId)
            }
            if (queryTokens.any { s.contains(it) }) seedNodes.add(s)
            if (queryTokens.any { o.contains(it) }) seedNodes.add(o)
        }
        if (seedNodes.isEmpty()) return emptyMap()

        val alpha = 0.25f
        val seedWeight = 1f / seedNodes.size
        var scores = seedNodes.associateWith { seedWeight }

        // 2-hop power iteration
        repeat(2) {
            val next = mutableMapOf<String, Float>()
            for (seed in seedNodes) {
                next[seed] = (next[seed] ?: 0f) + alpha * seedWeight
            }
            for ((node, score) in scores) {
                val neighbors = adjacency[node].orEmpty()
                val totalW = neighbors.sumOf { it.second.toDouble() }.toFloat()
                if (totalW <= 1e-6f) continue
                for ((nbr, w) in neighbors) {
                    next[nbr] = (next[nbr] ?: 0f) + (1f - alpha) * score * (w / totalW)
                }
            }
            scores = next
        }

        val memoryScores = mutableMapOf<Long, Float>()
        for ((node, score) in scores) {
            nodeToMemories[node]?.forEach { memId ->
                memoryScores[memId] = (memoryScores[memId] ?: 0f) + score
            }
        }
        return memoryScores
    }

    private fun findLexicalMatches(query: String, tokens: Set<String>): Set<Long> {
        val helper = dbHelper ?: return memRecords.filter { rec ->
            val lower = rec.content.lowercase()
            lower.contains(query.lowercase()) || tokens.any { lower.contains(it) }
        }.map { it.id }.toSet()

        val db = helper.readableDatabase
        val matches = mutableSetOf<Long>()
        if (helper.ftsEnabled && tokens.isNotEmpty()) {
            val ftsQuery = tokens.take(6).joinToString(" OR ") { "\"${it.replace("\"", "")}\"*" }
            runCatching {
                db.rawQuery(
                    "SELECT rowid FROM memories_fts WHERE memories_fts MATCH ? LIMIT 40",
                    arrayOf(ftsQuery),
                ).use { c ->
                    while (c.moveToNext()) matches.add(c.getLong(0))
                }
            }
        }
        if (matches.isEmpty() && tokens.isNotEmpty()) {
            val first = "%${tokens.first()}%"
            db.rawQuery(
                "SELECT id FROM memories WHERE LOWER(content) LIKE ? LIMIT 40",
                arrayOf(first),
            ).use { c ->
                while (c.moveToNext()) matches.add(c.getLong(0))
            }
        }
        return matches
    }

    private fun loadAllRecordsWithEmbeddings(): List<Pair<MemoryRecord, ByteArray>> {
        val helper = dbHelper ?: return memRecords.map { it to (memEmbeddings[it.id] ?: ByteArray(embedder.dimensions)) }
        val db = helper.readableDatabase
        val out = mutableListOf<Pair<MemoryRecord, ByteArray>>()
        db.rawQuery(
            "SELECT id, content, source, package_name, importance, created_at_ms, last_accessed_ms, access_count, pinned, embedding_blob " +
                "FROM memories ORDER BY last_accessed_ms DESC LIMIT 1000",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val rec = readRecordCursor(c)
                val blob = c.getBlob(9) ?: ByteArray(embedder.dimensions)
                out.add(rec to blob)
            }
        }
        return out
    }

    private fun loadAllTriples(): List<KgTriple> {
        val helper = dbHelper ?: return memTriples.toList()
        val db = helper.readableDatabase
        val out = mutableListOf<KgTriple>()
        db.rawQuery(
            "SELECT n1.name, e.relation, n2.name, e.weight, e.memory_id, e.updated_at_ms " +
                "FROM kg_edges e JOIN kg_nodes n1 ON e.src_id = n1.id JOIN kg_nodes n2 ON e.dst_id = n2.id " +
                "ORDER BY e.updated_at_ms DESC LIMIT 1500",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    KgTriple(
                        subject = c.getString(0),
                        relation = c.getString(1),
                        obj = c.getString(2),
                        weight = c.getFloat(3),
                        memoryId = c.getLong(4),
                        updatedAtMs = c.getLong(5),
                    ),
                )
            }
        }
        return out
    }

    private fun upsertNode(db: SQLiteDatabase, name: String): Long {
        val key = name.lowercase()
        db.rawQuery("SELECT id FROM kg_nodes WHERE key = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) {
                val id = c.getLong(0)
                db.execSQL("UPDATE kg_nodes SET frequency = frequency + 1 WHERE id = ?", arrayOf(id))
                return id
            }
        }
        val cv = ContentValues().apply {
            put("key", key)
            put("name", name)
            put("frequency", 1)
        }
        return db.insert("kg_nodes", null, cv)
    }

    private fun readRecordCursor(c: android.database.Cursor): MemoryRecord = MemoryRecord(
        id = c.getLong(0),
        content = c.getString(1),
        source = c.getString(2),
        packageName = c.getString(3),
        importance = c.getFloat(4),
        createdAtMs = c.getLong(5),
        lastAccessedMs = c.getLong(6),
        accessCount = c.getInt(7),
        pinned = c.getInt(8) != 0,
    )

    companion object {
        private val SECRET_REGEXES = listOf(
            Regex("""AIza[0-9A-Za-z\-_]{20,}"""),
            Regex("""sk-[0-9A-Za-z\-_]{16,}"""),
            Regex("""\b\d{6}\b"""), // 6-digit OTPs
        )

        fun defaultSecretRedact(text: String): String {
            var out = text
            for (rx in SECRET_REGEXES) {
                out = rx.replace(out, "[REDACTED]")
            }
            return out
        }
    }
}

private class MemoryDbHelper(context: Context) : SQLiteOpenHelper(context, "ferihands_memory.db", null, 1) {
    var ftsEnabled: Boolean = false
        private set

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                content TEXT NOT NULL,
                source TEXT NOT NULL DEFAULT 'agent',
                package_name TEXT NOT NULL DEFAULT '',
                importance REAL NOT NULL DEFAULT 0.5,
                created_at_ms INTEGER NOT NULL,
                last_accessed_ms INTEGER NOT NULL,
                access_count INTEGER NOT NULL DEFAULT 1,
                embedding_blob BLOB,
                pinned INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS kg_nodes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                key TEXT UNIQUE NOT NULL,
                name TEXT NOT NULL,
                frequency INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS kg_edges (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                src_id INTEGER NOT NULL,
                relation TEXT NOT NULL,
                dst_id INTEGER NOT NULL,
                memory_id INTEGER NOT NULL DEFAULT -1,
                weight REAL NOT NULL DEFAULT 1.0,
                updated_at_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        ftsEnabled = runCatching {
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS memories_fts USING fts5(content)")
            true
        }.getOrDefault(false)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        ftsEnabled = runCatching {
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='memories_fts'", null)
                .use { it.moveToFirst() }
        }.getOrDefault(false)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
}
