package com.aol.calculator

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.aol.calculator.config.AppIdentity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object GlyphDataImporter {
    private const val GLYPH_FILE = "glyph_data_import.json"
    private const val SEQ_FILE   = "sequence_db_import.json"
    private const val MAX_NODE_INDEX = 10
    private const val MIN_SEQUENCE_NODES = 2
    private const val MAX_SEQUENCE_NODES = 24
    fun initImports(ctx: Context) {
        GlyphData.applyImport(loadImportedGlyphData(ctx))
        SequenceDB.applyImport(loadImportedSequenceDB(ctx))
    }
    fun hasImportedGlyphData(ctx: Context): Boolean = glyphFile(ctx).exists()
    fun hasImportedSequenceDB(ctx: Context): Boolean = seqFile(ctx).exists()
    fun importedGlyphCount(ctx: Context): Int =
        if (!hasImportedGlyphData(ctx)) 0
        else runCatching { JSONObject(glyphFile(ctx).readText()).getJSONArray("glyphs").length() }.getOrDefault(0)
    fun importedSequenceCount(ctx: Context): Int =
        if (!hasImportedSequenceDB(ctx)) 0
        else runCatching { JSONObject(seqFile(ctx).readText()).getJSONArray("sequences").length() }.getOrDefault(0)

    fun saveGlyphDataImport(ctx: Context, json: String): Result<Int> = runCatching {
        val glyphs = parseGlyphs(json)
        glyphFile(ctx).writeText(json)
        GlyphData.applyImport(glyphs)
        CrashLogger.event(ctx, "GlyphData imported: ${glyphs.size} glyphs")
        glyphs.size
    }

    fun saveSequenceDBImport(ctx: Context, json: String): Result<Int> = runCatching {
        val seqs = parseSequences(json)
        seqFile(ctx).writeText(json)
        SequenceDB.applyImport(seqs)
        CrashLogger.event(ctx, "SequenceDB imported: ${seqs.size} sequences")
        seqs.size
    }

    private fun parseGlyphs(json: String): List<GlyphData.Glyph> {
        val arr = JSONObject(json).optJSONArray("glyphs")
            ?: throw IllegalArgumentException("Missing 'glyphs' array")
        if (arr.length() == 0) throw IllegalArgumentException("Empty glyph list")
        val glyphs = ArrayList<GlyphData.Glyph>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val name = obj.optString("name").trim()
            require(name.isNotEmpty()) { "Glyph at index $i has empty name" }
            val seqArr = obj.optJSONArray("sequence")
                ?: throw IllegalArgumentException("Glyph '$name' has no sequence")
            require(seqArr.length() in MIN_SEQUENCE_NODES..MAX_SEQUENCE_NODES) {
                "Glyph '$name' has ${seqArr.length()} nodes (allowed $MIN_SEQUENCE_NODES-$MAX_SEQUENCE_NODES)"
            }
            val seq = IntArray(seqArr.length()) { j ->
                val node = seqArr.optInt(j, -1)
                require(node in 0..MAX_NODE_INDEX) {
                    "Glyph '$name' uses node index $node at position $j (allowed 0-$MAX_NODE_INDEX)"
                }
                node
            }
            val bits = obj.optInt("bitset", -1)
            require(bits > 0) { "Glyph '$name' has an invalid bitset" }
            glyphs += GlyphData.Glyph(name, seq, bits)
        }
        return glyphs
    }

    private fun parseSequences(json: String): List<List<String>> {
        val arr = JSONObject(json).optJSONArray("sequences")
            ?: throw IllegalArgumentException("Missing 'sequences' array")
        if (arr.length() == 0) throw IllegalArgumentException("Empty sequence list")
        val seqs = ArrayList<List<String>>(arr.length())
        for (i in 0 until arr.length()) {
            val inner = arr.optJSONArray(i)
                ?: throw IllegalArgumentException("Sequence $i is not a list")
            val seq = (0 until inner.length()).map { j -> inner.optString(j).trim() }
            require(seq.size in 2..5) { "Sequence $i has length ${seq.size} (expected 2-5)" }
            require(seq.none { it.isEmpty() }) { "Sequence $i contains an empty glyph name" }
            seqs += seq
        }
        return seqs
    }

    fun hasValidGlyphImport(ctx: Context): Boolean =
        glyphFile(ctx).exists() && runCatching { parseGlyphs(glyphFile(ctx).readText()) }.isSuccess

    fun hasValidSequenceImport(ctx: Context): Boolean =
        seqFile(ctx).exists() && runCatching { parseSequences(seqFile(ctx).readText()) }.isSuccess
    fun exportGlyphDataJson(): String {
        val arr = JSONArray()
        GlyphData.glyphs.forEach { g ->
            val obj = JSONObject()
            obj.put("name", g.name)
            val seq = JSONArray()
            g.sequence.forEach { seq.put(it) }
            obj.put("sequence", seq)
            obj.put("bitset", g.bitset)
            arr.put(obj)
        }
        return JSONObject().apply { put("version", 1); put("glyphs", arr) }.toString(2)
    }
    fun exportSequenceDBJson(): String {
        val arr = JSONArray()
        SequenceDB.allSequences().forEach { seq ->
            val inner = JSONArray()
            seq.forEach { inner.put(it) }
            arr.put(inner)
        }
        return JSONObject().apply { put("version", 1); put("sequences", arr) }.toString(2)
    }
    fun glyphDataShareIntent(ctx: Context): Intent {
        val file = File(ctx.cacheDir, "glyph_data_export.json")
        file.writeText(exportGlyphDataJson())
        return shareIntent(ctx, file, "GlyphOverlay Glyph Data")
    }
    fun sequenceDBShareIntent(ctx: Context): Intent {
        val file = File(ctx.cacheDir, "sequence_db_export.json")
        file.writeText(exportSequenceDBJson())
        return shareIntent(ctx, file, "GlyphOverlay Sequence DB")
    }
    fun clearGlyphDataImport(ctx: Context) {
        glyphFile(ctx).delete()
        GlyphData.applyImport(null)
        CrashLogger.event(ctx, "GlyphData import cleared — reverting to built-in")
    }
    fun clearSequenceDBImport(ctx: Context) {
        seqFile(ctx).delete()
        SequenceDB.applyImport(null)
        CrashLogger.event(ctx, "SequenceDB import cleared — reverting to built-in")
    }
    fun clearAllImports(ctx: Context) {
        clearGlyphDataImport(ctx)
        clearSequenceDBImport(ctx)
    }
    internal fun loadImportedGlyphData(ctx: Context): List<GlyphData.Glyph>? {
        val f = glyphFile(ctx)
        if (!f.exists()) return null
        return runCatching { parseGlyphs(f.readText()) }
            .onFailure { CrashLogger.warning(ctx, "Ignoring unusable GlyphData import: ${it.message}") }
            .getOrNull()
    }
    internal fun loadImportedSequenceDB(ctx: Context): List<List<String>>? {
        val f = seqFile(ctx)
        if (!f.exists()) return null
        return runCatching { parseSequences(f.readText()) }
            .onFailure { CrashLogger.warning(ctx, "Ignoring unusable SequenceDB import: ${it.message}") }
            .getOrNull()
    }
    private fun glyphFile(ctx: Context) = File(importDir(ctx), GLYPH_FILE)
    private fun seqFile(ctx: Context)   = File(importDir(ctx), SEQ_FILE)
    private fun importDir(ctx: Context): File =
        File(ctx.filesDir, "db_import").also { it.mkdirs() }
    private fun shareIntent(ctx: Context, file: File, subject: String): Intent {
        val uri = FileProvider.getUriForFile(ctx, AppIdentity.fileProviderAuthority(ctx), file)
        return Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Export $subject"
        )
    }
}
