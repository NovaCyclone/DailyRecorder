package com.example.dailyrecorder.data

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Minimal xlsx reader for the remember import.
 *
 * The first non-empty row is the header row: every column name becomes one
 * content. Every following non-empty row becomes one data row.
 */
object XlsxReader {

    enum class Status {
        OK,
        INVALID,
        EMPTY,
        INVALID_HEADER,
        DUPLICATE_HEADER,
        TOO_MANY_CONTENTS
    }

    data class Result(
        val status: Status,
        val headers: List<String> = emptyList(),
        val rows: List<List<String>> = emptyList()
    )

    fun read(input: InputStream): Result {
        val entries = readEntries(input) ?: return Result(Status.INVALID)

        val sharedStrings = entries["xl/sharedStrings.xml"]
            ?.let(::parseSharedStrings)
            .orEmpty()
        val sheetPath = resolveFirstSheetPath(entries)
            ?: entries.keys.firstOrNull { name ->
                name.startsWith("xl/worksheets/") && name.endsWith(".xml")
            }
            ?: return Result(Status.INVALID)
        val sheetBytes = entries[sheetPath] ?: return Result(Status.INVALID)
        val rows = parseSheet(sheetBytes, sharedStrings)
        if (rows.isEmpty()) return Result(Status.EMPTY)

        val rawHeader = rows.first()
        val lastHeader = rawHeader.indexOfLast { value -> value.isNotBlank() }
        if (lastHeader < 0) return Result(Status.INVALID_HEADER)
        val headers = rawHeader
            .take(lastHeader + 1)
            .map { value ->
                value.trim().take(RememberRepository.MAX_CONTENT_NAME_LENGTH)
            }
        if (headers.any { header -> header.isEmpty() }) {
            return Result(Status.INVALID_HEADER)
        }
        if (headers.map { header -> header.lowercase(Locale.getDefault()) }.distinct().size !=
            headers.size
        ) {
            return Result(Status.DUPLICATE_HEADER)
        }
        if (headers.size > RememberRepository.MAX_CONTENTS) {
            return Result(Status.TOO_MANY_CONTENTS)
        }

        val dataRows = rows.drop(1).mapNotNull { row ->
            val values = headers.indices.map { index ->
                row.getOrNull(index)?.trim().orEmpty()
            }
            if (values.all { value -> value.isEmpty() }) null else values
        }
        return Result(Status.OK, headers, dataRows)
    }

    // ---------------------------------------------------------------------
    // Zip entries
    // ---------------------------------------------------------------------

    private fun readEntries(input: InputStream): Map<String, ByteArray>? = runCatching {
        val entries = HashMap<String, ByteArray>()
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.replace('\\', '/').trimStart('/')
                if (isNeededEntry(name)) {
                    val output = ByteArrayOutputStream()
                    zip.copyTo(output)
                    entries[name] = output.toByteArray()
                }
                zip.closeEntry()
            }
        }
        entries
    }.getOrNull()

    private fun isNeededEntry(name: String): Boolean =
        name == "xl/workbook.xml" ||
            name == "xl/_rels/workbook.xml.rels" ||
            name == "xl/sharedStrings.xml" ||
            (name.startsWith("xl/worksheets/") && name.endsWith(".xml"))

    private fun resolveFirstSheetPath(entries: Map<String, ByteArray>): String? {
        val workbook = entries["xl/workbook.xml"] ?: return null
        val relationships = entries["xl/_rels/workbook.xml.rels"] ?: return null
        val sheetId = firstSheetId(workbook) ?: return null
        val target = relationshipTarget(relationships, sheetId) ?: return null
        val normalized = target.replace('\\', '/').trimStart('/')
        val parts = (if (normalized.startsWith("xl/")) normalized else "xl/$normalized")
            .split('/')
        val resolved = ArrayDeque<String>()
        parts.forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> if (resolved.isNotEmpty()) resolved.removeLast()
                else -> resolved.addLast(part)
            }
        }
        return resolved.joinToString("/")
    }

    private fun firstSheetId(bytes: ByteArray): String? = runCatching {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(bytes), null)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "sheet") {
                for (index in 0 until parser.attributeCount) {
                    val name = parser.getAttributeName(index)
                    if (name == "id" || name.endsWith(":id") || name.endsWith("}id")) {
                        return@runCatching parser.getAttributeValue(index)
                    }
                }
                return@runCatching null
            }
            event = parser.next()
        }
        null
    }.getOrNull()

    private fun relationshipTarget(bytes: ByteArray, sheetId: String): String? = runCatching {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(bytes), null)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "Relationship") {
                val id = attribute(parser, "Id")
                if (id == sheetId) {
                    return@runCatching attribute(parser, "Target")
                }
            }
            event = parser.next()
        }
        null
    }.getOrNull()

    // ---------------------------------------------------------------------
    // Shared strings
    // ---------------------------------------------------------------------

    private fun parseSharedStrings(bytes: ByteArray): List<String> = runCatching {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(ByteArrayInputStream(bytes), null)
        val strings = mutableListOf<String>()
        var current: StringBuilder? = null
        var inText = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "si" -> current = StringBuilder()
                    "t" -> inText = true
                }

                XmlPullParser.TEXT -> if (inText) {
                    current?.append(parser.text)
                }

                XmlPullParser.END_TAG -> when (parser.name) {
                    "t" -> inText = false
                    "si" -> {
                        strings += current?.toString().orEmpty()
                        current = null
                    }
                }
            }
            event = parser.next()
        }
        strings
    }.getOrDefault(emptyList())

    // ---------------------------------------------------------------------
    // Worksheet
    // ---------------------------------------------------------------------

    private fun parseSheet(bytes: ByteArray, sharedStrings: List<String>): List<List<String>> =
        runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(ByteArrayInputStream(bytes), null)
            val rows = mutableListOf<List<String>>()
            var currentRow: MutableMap<Int, String>? = null
            var nextColumn = 0
            var inCell = false
            var cellColumn = 0
            var cellType: String? = null
            var inValue = false
            var inText = false
            var cellText = StringBuilder()

            fun finishCell() {
                if (!inCell) return
                val raw = cellText.toString()
                val text = when (cellType) {
                    "s" -> {
                        val index = raw.trim().toIntOrNull()
                        if (index != null) sharedStrings.getOrNull(index).orEmpty() else ""
                    }

                    "inlineStr", "str" -> raw
                    else -> raw
                }
                currentRow?.put(cellColumn, text)
                inCell = false
                inValue = false
                inText = false
                cellText = StringBuilder()
            }

            fun finishRow() {
                val row = currentRow
                currentRow = null
                if (row != null && row.values.any { text -> text.isNotBlank() }) {
                    val maxColumn = row.keys.maxOrNull() ?: -1
                    if (maxColumn >= 0) {
                        val values = MutableList(maxColumn + 1) { "" }
                        row.forEach { (column, text) ->
                            if (column in values.indices) values[column] = text
                        }
                        rows += values
                    }
                }
            }

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> when (parser.name) {
                        "row" -> {
                            currentRow = HashMap()
                            nextColumn = 0
                            inCell = false
                        }

                        "c" -> {
                            finishCell()
                            inCell = true
                            cellType = attribute(parser, "t")
                            cellText = StringBuilder()
                            val reference = attribute(parser, "r")
                            val parsedColumn = reference?.let { value -> columnIndex(value) }
                            cellColumn = parsedColumn ?: nextColumn
                            nextColumn = cellColumn + 1
                        }

                        "v" -> if (inCell) inValue = true
                        "t" -> if (inCell) inText = true
                    }

                    XmlPullParser.TEXT -> if (inCell && (inValue || inText)) {
                        cellText.append(parser.text)
                    }

                    XmlPullParser.END_TAG -> when (parser.name) {
                        "v" -> inValue = false
                        "t" -> inText = false
                        "c" -> {
                            finishCell()
                            nextColumn = cellColumn + 1
                        }

                        "row" -> finishRow()
                    }
                }
                event = parser.next()
            }
            rows
        }.getOrDefault(emptyList())

    private fun attribute(parser: XmlPullParser, name: String): String? {
        for (index in 0 until parser.attributeCount) {
            if (parser.getAttributeName(index).equals(name, ignoreCase = true)) {
                return parser.getAttributeValue(index)
            }
        }
        return null
    }

    private fun columnIndex(reference: String): Int? {
        val letters = reference.takeWhile { ch -> ch.isLetter() }
        if (letters.isEmpty()) return null
        var index = 0
        letters.uppercase(Locale.US).forEach { ch ->
            index = index * 26 + (ch - 'A' + 1)
        }
        return index - 1
    }
}
