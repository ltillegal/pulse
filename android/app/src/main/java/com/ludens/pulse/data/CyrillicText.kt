package com.ludens.pulse.data

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

enum class TagEncoding(val id: String) {
    AUTO("auto"),
    UTF8("utf8"),
    CP1251("cp1251"),
    KOI8R("koi8r");

    companion object {
        fun fromId(id: String?): TagEncoding = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

/// Encoding helpers for legacy Russian tags and CUE sheets.
object CyrillicText {
    private val cp1251: Charset = Charset.forName("windows-1251")
    private val koi8r: Charset = Charset.forName("KOI8-R")
    private val latin1: Charset = Charsets.ISO_8859_1
    private val utf8: Charset = Charsets.UTF_8

    private fun decodeStrict(bytes: ByteArray, charset: Charset): String? =
        runCatching {
            charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }.getOrNull()

    private fun roundTrips(value: String, charset: Charset): Boolean =
        decodeStrict(value.toByteArray(charset), charset) == value

    /// CUE files are frequently saved as CP1251; UTF-8 with BOM wins when present.
    fun decodeFile(bytes: ByteArray, mode: TagEncoding = TagEncoding.AUTO): String {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, utf8)
        }
        val forced = when (mode) {
            TagEncoding.UTF8 -> decodeStrict(bytes, utf8)
            TagEncoding.CP1251 -> decodeStrict(bytes, cp1251)
            TagEncoding.KOI8R -> decodeStrict(bytes, koi8r)
            TagEncoding.AUTO -> null
        }
        return forced ?: decodeStrict(bytes, utf8) ?: String(bytes, cp1251)
    }

    /// Re-decodes a mangled tag using the selected encoding. "Auto" tries every plausible chain.
    fun repair(value: String, mode: TagEncoding = TagEncoding.AUTO): String {
        if (value.isEmpty()) return value

        val sources = buildList {
            if (roundTrips(value, latin1)) add(value.toByteArray(latin1))
            if (roundTrips(value, cp1251)) add(value.toByteArray(cp1251))
            if (roundTrips(value, koi8r)) add(value.toByteArray(koi8r))
        }
        val targets = when (mode) {
            TagEncoding.AUTO -> listOf(utf8, cp1251, koi8r)
            TagEncoding.UTF8 -> listOf(utf8)
            TagEncoding.CP1251 -> listOf(cp1251)
            TagEncoding.KOI8R -> listOf(koi8r)
        }
        if (sources.isEmpty()) return value

        val candidates = ArrayList<String>()
        candidates += value
        for (bytes in sources) {
            for (charset in targets) {
                val decoded = decodeStrict(bytes, charset) ?: continue
                if (decoded != value) candidates += decoded
            }
        }
        return candidates.maxByOrNull { score(it) } ?: value
    }

    private fun score(text: String): Int {
        var latin = 0
        var cyrillic = 0
        var digits = 0
        var punctuation = 0
        var bad = 0
        var casePenalty = 0
        var previousLower = false

        for (character in text) {
            when {
                character in '\u0400'..'\u04FF' -> cyrillic++
                character.isLetter() -> latin++
                character.isDigit() -> digits++
                character == ' ' || character in ".,'-()&!?:;[]\"" -> punctuation++
                character.code < 0x20 -> bad += 3
                character == '\uFFFD' || character == '?' -> bad += 2
                character.code in 0x80..0x9F -> bad += 2
                character in "\u00A1\u00A7\u00B1\u00B7\u00B8\u00A4\u00A6\u00A8\u00A9\u00AA\u00AB\u00AC\u00AE\u00AF\u00B0" -> bad += 1
            }
            if (previousLower && character.isUpperCase()) casePenalty++
            previousLower = character.isLowerCase()
        }

        // Russian words never begin with a hard/soft sign or ы: a strong sign of a bad decoding.
        val wordStarts = text.split(Regex("[\\s\\-—–()\\[\\]{},.;:!?\"«»/\\\\]+"))
            .filter { it.isNotEmpty() }
            .count { it.first() in "ЪЬЫъьы" }
        bad += 3 * wordStarts

        val major = maxOf(latin, cyrillic)
        val minor = minOf(latin, cyrillic)
        return 3 * major - 4 * minor + digits + punctuation - 2 * bad - 2 * casePenalty
    }
}
