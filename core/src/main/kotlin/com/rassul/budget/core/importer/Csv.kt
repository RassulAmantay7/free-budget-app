package com.rassul.budget.core.importer

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** Чтение и запись CSV (RFC 4180): кавычки, удвоенные кавычки, переносы строк внутри поля. */
object Csv {
    /** [line] — номер строки файла, с которой начинается запись (от 1). */
    class Record(val line: Int, val fields: List<String>, val raw: String)

    class FormatError(message: String) : RuntimeException(message)

    fun decode(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
    } catch (e: CharacterCodingException) { throw FormatError("Это не CSV-файл в кодировке UTF-8") }

    fun parse(text: String, sep: Char): List<Record> {
        val out = ArrayList<Record>()
        var i = 0; var line = 1
        while (i < text.length) {
            val start = i; val startLine = line
            val fields = ArrayList<String>()
            val sb = StringBuilder()
            var quoted = false; var end = false
            while (!end) {
                if (i >= text.length) {
                    if (quoted) throw FormatError("Строка $startLine: не закрыта кавычка")
                    fields += sb.toString(); break
                }
                val ch = text[i]
                if (ch == '\n') line++
                when {
                    quoted && ch == '"' -> if (i + 1 < text.length && text[i + 1] == '"') { sb.append('"'); i++ } else quoted = false
                    quoted -> sb.append(ch)
                    ch == '"' && sb.isEmpty() -> quoted = true
                    ch == sep -> { fields += sb.toString(); sb.setLength(0) }
                    ch == '\n' -> { fields += sb.toString(); end = true }
                    ch == '\r' && i + 1 < text.length && text[i + 1] == '\n' -> {}
                    else -> sb.append(ch)
                }
                i++
            }
            val raw = text.substring(start, minOf(i, text.length)).trimEnd('\r', '\n')
            if (raw.isNotBlank()) out += Record(startLine, fields, raw)
        }
        return out
    }

    fun field(s: String, sep: Char): String =
        if (s.any { it == sep || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}
