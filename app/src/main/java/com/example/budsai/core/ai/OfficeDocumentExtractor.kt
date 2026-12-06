package com.example.budsai.core.ai

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream

enum class SupportedDocFormat(
    val displayName: String,
    val extension: String,
    val standardMimeType: String,
    val sendsRawInlinePdf: Boolean
) {
    PDF("PDF Document", "pdf", "application/pdf", true),
    DOCX(
        "Word Document",
        "docx",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        false
    ),
    XLSX(
        "Excel Spreadsheet",
        "xlsx",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        false
    ),
    PPTX(
        "PowerPoint Deck",
        "pptx",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        false
    ),
    TEXT("Text / CSV", "txt", "text/plain", false)
}

data class LoadedDocumentPayload(
    val displayName: String,
    val format: SupportedDocFormat,
    val mimeType: String,
    val sizeBytes: Long,
    val rawBytes: ByteArray? = null,
    val extractedText: String = ""
)

data class SmartSearchCandidate(
    val id: String,
    val title: String,
    val category: String,
    val snippet: String,
    val actionTarget: String = ""
)

data class SmartSearchMatch(
    val itemId: String,
    val title: String,
    val category: String,
    val similarityScore: Double,
    val matchReason: String,
    val suggestedAction: String,
    val actionTarget: String = ""
)

data class SmartSearchResult(
    val querySummary: String,
    val matches: List<SmartSearchMatch>
)

data class ExtractedField(
    val label: String,
    val value: String
)

data class DocumentAnalysisResult(
    val documentTitle: String,
    val summary: String,
    val keyPoints: List<String>,
    val extractedFields: List<ExtractedField>,
    val actionItems: List<String>,
    val suggestedQuestions: List<String>
)

/**
 * Pure-Kotlin utilities for Office Open XML (`.docx`, `.xlsx`, `.pptx`) text extraction,
 * MIME/format classification, size validation, and structured Gemini JSON parsing.
 */
object OfficeDocumentExtractor {

    const val MAX_INLINE_FILE_BYTES: Long = 18L * 1024L * 1024L // Keep strictly under 20MB limit
    const val MAX_EXTRACTED_CHARS: Int = 85_000

    val SUPPORTED_DOCUMENT_MIME_TYPES: Array<String> = arrayOf(
        "application/pdf",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "text/plain",
        "text/csv"
    )

    fun detectFormat(fileName: String, mimeType: String?): SupportedDocFormat? {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime = mimeType?.lowercase(Locale.ROOT).orEmpty()
        return when {
            mime == "application/pdf" || ext == "pdf" -> SupportedDocFormat.PDF
            mime.contains("wordprocessingml") || ext == "docx" -> SupportedDocFormat.DOCX
            mime.contains("spreadsheetml") || ext == "xlsx" -> SupportedDocFormat.XLSX
            mime.contains("presentationml") || ext == "pptx" -> SupportedDocFormat.PPTX
            mime.startsWith("text/") || ext in setOf("txt", "csv", "md", "json") -> SupportedDocFormat.TEXT
            else -> null
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB", mb)
    }

    /**
     * Extracts structured readable content from `.docx`, `.xlsx`, `.pptx`, or plain text bytes
     * without requiring heavy third-party Office libraries.
     */
    fun extractText(format: SupportedDocFormat, bytes: ByteArray): String {
        val raw = when (format) {
            SupportedDocFormat.PDF -> ""
            SupportedDocFormat.DOCX -> extractDocxText(bytes)
            SupportedDocFormat.XLSX -> extractXlsxText(bytes)
            SupportedDocFormat.PPTX -> extractPptxText(bytes)
            SupportedDocFormat.TEXT -> bytes.toString(StandardCharsets.UTF_8)
        }.trim()
        return if (raw.length > MAX_EXTRACTED_CHARS) {
            raw.take(MAX_EXTRACTED_CHARS) + "\n...[truncated for length]"
        } else {
            raw
        }
    }

    private fun extractDocxText(bytes: ByteArray): String {
        val parts = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name
                if (!entry.isDirectory &&
                    (name == "word/document.xml" || name.startsWith("word/header") || name.startsWith("word/footer")) &&
                    name.endsWith(".xml")
                ) {
                    parts[name] = zis.readBytes().toString(StandardCharsets.UTF_8)
                }
                zis.closeEntry()
            }
        }
        val orderedKeys = buildList {
            parts.keys.filter { it.startsWith("word/header") }.sorted().forEach { add(it) }
            if ("word/document.xml" in parts) add("word/document.xml")
            parts.keys.filter { it.startsWith("word/footer") }.sorted().forEach { add(it) }
        }
        return orderedKeys.joinToString("\n\n") { key ->
            parseWordXml(parts[key].orEmpty())
        }.trim()
    }

    private fun parseWordXml(xml: String): String {
        val withParagraphBreaks = xml
            .replace(Regex("</w:p>"), "\n")
            .replace(Regex("</w:tc>"), " | ")
            .replace(Regex("<w:tab[^>]*/>"), "\t")
            .replace(Regex("<w:br[^>]*/>"), "\n")
        return decodeXmlEntities(withParagraphBreaks.replace(Regex("<[^>]+>"), ""))
            .lines()
            .map { it.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private fun extractXlsxText(bytes: ByteArray): String {
        var sharedStringsXml = ""
        val sheets = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name
                if (!entry.isDirectory) {
                    when {
                        name == "xl/sharedStrings.xml" -> {
                            sharedStringsXml = zis.readBytes().toString(StandardCharsets.UTF_8)
                        }
                        name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") -> {
                            sheets[name] = zis.readBytes().toString(StandardCharsets.UTF_8)
                        }
                    }
                }
                zis.closeEntry()
            }
        }

        val sharedStrings = parseSharedStrings(sharedStringsXml)
        val sortedSheets = sheets.entries.sortedBy { extractTrailingNumber(it.key) }

        return sortedSheets.mapIndexed { index, (_, sheetXml) ->
            val rows = parseSheetRows(sheetXml, sharedStrings)
            buildString {
                appendLine("=== Sheet ${index + 1} ===")
                rows.forEach { appendLine(it) }
            }.trim()
        }.filter { it.isNotBlank() }.joinToString("\n\n")
    }

    private fun parseSharedStrings(xml: String): List<String> {
        if (xml.isBlank()) return emptyList()
        val siRegex = Regex("<si[^>]*>(.*?)</si>", RegexOption.DOT_MATCHES_ALL)
        val tRegex = Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL)
        return siRegex.findAll(xml).map { siMatch ->
            val inner = siMatch.groupValues[1]
            tRegex.findAll(inner).joinToString("") { decodeXmlEntities(it.groupValues[1]) }
        }.toList()
    }

    private fun parseSheetRows(sheetXml: String, sharedStrings: List<String>): List<String> {
        val rowRegex = Regex("<row[^>]*>(.*?)</row>", RegexOption.DOT_MATCHES_ALL)
        val cellRegex = Regex("<c([^>]*)>(.*?)</c>", RegexOption.DOT_MATCHES_ALL)
        val valueRegex = Regex("<v[^>]*>(.*?)</v>", RegexOption.DOT_MATCHES_ALL)
        val inlineStrRegex = Regex("<t[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL)

        return rowRegex.findAll(sheetXml).mapNotNull { rowMatch ->
            val rowXml = rowMatch.groupValues[1]
            val cells = cellRegex.findAll(rowXml).mapNotNull { cellMatch ->
                val attrs = cellMatch.groupValues[1]
                val body = cellMatch.groupValues[2]
                val isShared = attrs.contains("""t="s"""")
                val isInline = attrs.contains("""t="inlineStr"""")
                val text = when {
                    isInline -> inlineStrRegex.findAll(body)
                        .joinToString("") { decodeXmlEntities(it.groupValues[1]) }
                    isShared -> {
                        val idx = valueRegex.find(body)?.groupValues?.get(1)?.trim()?.toIntOrNull()
                        if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                    }
                    else -> valueRegex.find(body)?.groupValues?.get(1)?.let { decodeXmlEntities(it) }.orEmpty()
                }.trim()
                text.takeIf { it.isNotEmpty() }
            }.toList()
            if (cells.isEmpty()) null else cells.joinToString(" | ")
        }.toList()
    }

    private fun extractPptxText(bytes: ByteArray): String {
        val slides = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name
                if (!entry.isDirectory && name.startsWith("ppt/slides/slide") && name.endsWith(".xml")) {
                    slides[name] = zis.readBytes().toString(StandardCharsets.UTF_8)
                }
                zis.closeEntry()
            }
        }
        val aTextRegex = Regex("<a:t[^>]*>(.*?)</a:t>", RegexOption.DOT_MATCHES_ALL)
        return slides.entries
            .sortedBy { extractTrailingNumber(it.key) }
            .mapIndexedNotNull { idx, (_, xml) ->
                val lines = aTextRegex.findAll(xml)
                    .map { decodeXmlEntities(it.groupValues[1]).trim() }
                    .filter { it.isNotEmpty() }
                    .toList()
                if (lines.isEmpty()) null
                else "=== Slide ${idx + 1} ===\n" + lines.joinToString("\n")
            }
            .joinToString("\n\n")
    }

    private fun extractTrailingNumber(path: String): Int {
        val match = Regex("(\\d+)\\.xml$").find(path)
        return match?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE
    }

    private fun decodeXmlEntities(text: String): String {
        return text
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#10;", "\n")
            .replace("&#13;", "")
    }

    /**
     * Parses strict JSON emitted by Gemini's `responseSchema` for Smart Search & Match
     * and sorts results strictly by descending semantic similarity score.
     */
    fun parseSmartSearchJson(
        jsonString: String,
        candidates: List<SmartSearchCandidate>
    ): SmartSearchResult {
        val candidateById = candidates.associateBy { it.id }
        val root = StrictJsonParser(jsonString).parseObject()
        val summary = root.stringOrDefault("querySummary", "Semantic matches ranked by relevance.")
        val items = root.arrayOfObjects("matches")
        val parsedMatches = items.mapIndexedNotNull { idx, obj ->
            val itemId = obj.stringOrDefault("itemId", "").trim()
            val candidate = candidateById[itemId]
            val title = obj.stringOrDefault("title", "").ifBlank { candidate?.title.orEmpty() }
            if (title.isBlank()) return@mapIndexedNotNull null
            val category = obj.stringOrDefault("category", "").ifBlank { candidate?.category ?: "ITEM" }
            val score = obj.doubleOrDefault("similarityScore", 0.0).coerceIn(0.0, 1.0)
            val reason = obj.stringOrDefault("matchReason", "Semantically related to your query.")
            val action = obj.stringOrDefault("suggestedAction", "Open")
            SmartSearchMatch(
                itemId = itemId.ifEmpty { "match_$idx" },
                title = title,
                category = category,
                similarityScore = score,
                matchReason = reason,
                suggestedAction = action,
                actionTarget = candidate?.actionTarget.orEmpty()
            )
        }.sortedByDescending { it.similarityScore }

        return SmartSearchResult(
            querySummary = summary,
            matches = parsedMatches
        )
    }

    /**
     * Parses strict JSON emitted by Gemini's `responseSchema` for Analyze Docs & Files.
     */
    fun parseDocumentAnalysisJson(
        jsonString: String,
        fallbackTitle: String
    ): DocumentAnalysisResult {
        val root = StrictJsonParser(jsonString).parseObject()
        val title = root.stringOrDefault("documentTitle", "").ifBlank { fallbackTitle }
        val summary = root.stringOrDefault("summary", "").ifBlank { "No summary returned." }
        val keyPoints = root.arrayOfStrings("keyPoints")
        val extractedFields = root.arrayOfObjects("extractedFields").mapNotNull { obj ->
            val label = obj.stringOrDefault("label", "").trim()
            val value = obj.stringOrDefault("value", "").trim()
            if (label.isNotEmpty() && value.isNotEmpty()) ExtractedField(label, value) else null
        }
        val actionItems = root.arrayOfStrings("actionItems")
        val suggestedQuestions = root.arrayOfStrings("suggestedQuestions")

        return DocumentAnalysisResult(
            documentTitle = title,
            summary = summary,
            keyPoints = keyPoints,
            extractedFields = extractedFields,
            actionItems = actionItems,
            suggestedQuestions = suggestedQuestions
        )
    }
}

private sealed interface JsonNode {
    data class Obj(val fields: Map<String, JsonNode>) : JsonNode {
        fun stringOrDefault(key: String, default: String): String = when (val v = fields[key]) {
            is Str -> v.value
            is Num -> v.raw
            is Bool -> v.value.toString()
            else -> default
        }

        fun doubleOrDefault(key: String, default: Double): Double = when (val v = fields[key]) {
            is Num -> v.value
            is Str -> v.value.toDoubleOrNull() ?: default
            else -> default
        }

        fun arrayOfStrings(key: String): List<String> = when (val v = fields[key]) {
            is Arr -> v.elements.mapNotNull { elem ->
                when (elem) {
                    is Str -> elem.value.trim().takeIf { it.isNotEmpty() }
                    is Num -> elem.raw
                    else -> null
                }
            }
            else -> emptyList()
        }

        fun arrayOfObjects(key: String): List<Obj> = when (val v = fields[key]) {
            is Arr -> v.elements.filterIsInstance<Obj>()
            else -> emptyList()
        }
    }

    data class Arr(val elements: List<JsonNode>) : JsonNode
    data class Str(val value: String) : JsonNode
    data class Num(val value: Double, val raw: String) : JsonNode
    data class Bool(val value: Boolean) : JsonNode
    data object Null : JsonNode
}

private class StrictJsonParser(private val input: String) {
    private var pos = 0

    fun parseObject(): JsonNode.Obj {
        skipWhitespace()
        val node = parseValue()
        return node as? JsonNode.Obj
            ?: throw IllegalArgumentException("Expected JSON object at root.")
    }

    private fun parseValue(): JsonNode {
        skipWhitespace()
        if (pos >= input.length) throw IllegalArgumentException("Unexpected end of JSON input.")
        return when (val ch = input[pos]) {
            '{' -> parseObj()
            '[' -> parseArr()
            '"' -> JsonNode.Str(parseString())
            't' -> {
                expectLiteral("true")
                JsonNode.Bool(true)
            }
            'f' -> {
                expectLiteral("false")
                JsonNode.Bool(false)
            }
            'n' -> {
                expectLiteral("null")
                JsonNode.Null
            }
            '-', in '0'..'9' -> parseNumber()
            else -> throw IllegalArgumentException("Unexpected token '$ch' at index $pos.")
        }
    }

    private fun parseObj(): JsonNode.Obj {
        pos++ // '{'
        skipWhitespace()
        val map = LinkedHashMap<String, JsonNode>()
        if (pos < input.length && input[pos] == '}') {
            pos++
            return JsonNode.Obj(map)
        }
        while (pos < input.length) {
            skipWhitespace()
            if (input[pos] != '"') throw IllegalArgumentException("Expected string key at index $pos.")
            val key = parseString()
            skipWhitespace()
            if (pos >= input.length || input[pos] != ':') {
                throw IllegalArgumentException("Expected ':' after key '$key' at index $pos.")
            }
            pos++
            map[key] = parseValue()
            skipWhitespace()
            if (pos < input.length && input[pos] == ',') {
                pos++
                continue
            }
            if (pos < input.length && input[pos] == '}') {
                pos++
                return JsonNode.Obj(map)
            }
            throw IllegalArgumentException("Expected ',' or '}' in JSON object at index $pos.")
        }
        throw IllegalArgumentException("Unterminated JSON object.")
    }

    private fun parseArr(): JsonNode.Arr {
        pos++ // '['
        skipWhitespace()
        val list = mutableListOf<JsonNode>()
        if (pos < input.length && input[pos] == ']') {
            pos++
            return JsonNode.Arr(list)
        }
        while (pos < input.length) {
            list.add(parseValue())
            skipWhitespace()
            if (pos < input.length && input[pos] == ',') {
                pos++
                continue
            }
            if (pos < input.length && input[pos] == ']') {
                pos++
                return JsonNode.Arr(list)
            }
            throw IllegalArgumentException("Expected ',' or ']' in JSON array at index $pos.")
        }
        throw IllegalArgumentException("Unterminated JSON array.")
    }

    private fun parseString(): String {
        pos++ // '"'
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= input.length) throw IllegalArgumentException("Unterminated escape in JSON string.")
                    when (val esc = input[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > input.length) throw IllegalArgumentException("Invalid unicode escape.")
                            val code = input.substring(pos, pos + 4).toInt(16)
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                }
                else -> sb.append(ch)
            }
        }
        throw IllegalArgumentException("Unterminated JSON string.")
    }

    private fun parseNumber(): JsonNode.Num {
        val start = pos
        if (input[pos] == '-') pos++
        while (pos < input.length && input[pos] in '0'..'9') pos++
        if (pos < input.length && input[pos] == '.') {
            pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
            pos++
            if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        val raw = input.substring(start, pos)
        val value = raw.toDoubleOrNull()
            ?: throw IllegalArgumentException("Invalid JSON number '$raw'.")
        return JsonNode.Num(value, raw)
    }

    private fun expectLiteral(literal: String) {
        if (!input.startsWith(literal, pos)) {
            throw IllegalArgumentException("Expected '$literal' at index $pos.")
        }
        pos += literal.length
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos] in charArrayOf(' ', '\n', '\r', '\t')) {
            pos++
        }
    }
}

