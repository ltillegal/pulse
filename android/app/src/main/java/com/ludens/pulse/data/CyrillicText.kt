package com.ludens.pulse.data

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/// Encoding helpers for legacy Russian tags and CUE sheets.
object CyrillicText {
    private val cp1251: Charset = Charset.forName("windows-1251")

    private fun decodeStrict(bytes: ByteArray, charset: Charset): String? =
        runCatching {
            charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }.getOrNull()

    /// CUE files are frequently saved as CP1251; UTF-8 with BOM wins when present.
    fun decodeFile(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        return decodeStrict(bytes, Charsets.UTF_8) ?: String(bytes, cp1251)
    }

    /// Repairs UTF-8 tags that were decoded as Latin-1: "Ð¡Ð¾ÑŽÐ·" -> "Союз", "Ã§" -> "ç".
    /// Only strings that contain a typical mojibake lead byte are touched, so real
    /// accented text (café, naïve) is left alone.
    fun repair(value: String): String {
        if (value.isEmpty()) return value

        val bytes = value.toByteArray(Charsets.ISO_8859_1)
        val leadBytes = setOf(0xC2, 0xC3, 0xD0, 0xD1, 0xE2)
        if (bytes.none { (it.toInt() and 0xFF) in leadBytes }) return value

        val decoded = decodeStrict(bytes, Charsets.UTF_8) ?: return value
        if (decoded == value || decoded.any { it == '\uFFFD' }) return value

        // Refuse to "fix" strings that would lose all their Cyrillic letters.
        val before = value.count { it in '\u0400'..'\u04FF' }
        val after = decoded.count { it in '\u0400'..'\u04FF' }
        if (before > 0 && after < before) return value

        return decoded
    }
}
