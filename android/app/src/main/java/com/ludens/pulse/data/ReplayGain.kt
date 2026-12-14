package com.ludens.pulse.data

import java.io.File
import java.io.RandomAccessFile

/// Reads ReplayGain track gain (dB) from FLAC Vorbis comments or MP3 ID3v2 TXXX frames.
object ReplayGainReader {
    private val gainPattern = Regex("([-+]?\\d+(?:[.,]\\d+)?)")

    fun read(path: String, format: String): Float? = runCatching {
        when (format.lowercase()) {
            "flac" -> readFlac(path)
            "mp3" -> readMp3(path)
            else -> null
        }
    }.getOrNull()

    private fun readFlac(path: String): Float? {
        RandomAccessFile(path, "r").use { file ->
            val magic = ByteArray(4)
            if (file.read(magic) < 4 || String(magic) != "fLaC") return null

            while (file.filePointer < file.length()) {
                val header = file.read()
                if (header < 0) return null
                val isLast = (header and 0x80) != 0
                val type = header and 0x7F
                val length = ((file.read() shl 16) or (file.read() shl 8) or file.read())
                if (length < 0) return null

                if (type == 4) {
                    val block = ByteArray(length)
                    file.readFully(block)
                    return parseVorbisComments(block)
                }
                if (isLast) return null
                file.seek(file.filePointer + length)
            }
        }
        return null
    }

    private fun parseVorbisComments(block: ByteArray): Float? {
        var offset = 0
        val vendorLength = intLE(block, offset)
        offset += 4 + vendorLength
        if (offset + 4 > block.size) return null
        val count = intLE(block, offset)
        offset += 4
        var trackGain: Float? = null
        var albumGain: Float? = null

        repeat(count) {
            if (offset + 4 > block.size) return trackGain ?: albumGain
            val length = intLE(block, offset)
            offset += 4
            if (length < 0 || offset + length > block.size) return trackGain ?: albumGain
            val entry = String(block, offset, length, Charsets.UTF_8)
            offset += length
            val key = entry.substringBefore('=').uppercase()
            val value = entry.substringAfter('=', "")
            when (key) {
                "REPLAYGAIN_TRACK_GAIN" -> trackGain = gainPattern.find(value)?.groupValues?.get(1)?.replace(',', '.')?.toFloatOrNull()
                "REPLAYGAIN_ALBUM_GAIN" -> albumGain = gainPattern.find(value)?.groupValues?.get(1)?.replace(',', '.')?.toFloatOrNull()
            }
        }
        return trackGain ?: albumGain
    }

    private fun readMp3(path: String): Float? {
        RandomAccessFile(path, "r").use { file ->
            val header = ByteArray(10)
            if (file.read(header) < 10) return null
            if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) return null

            val major = header[3].toInt() and 0xFF
            if (major !in 3..4) return null
            val size = synchsafe(header, 6)
            val tag = ByteArray(size)
            file.readFully(tag)

            var offset = 0
            while (offset + 10 <= tag.size) {
                val id = String(tag, offset, 4, Charsets.ISO_8859_1)
                if (id[0] == '\u0000') break
                val frameSize = if (major == 4) {
                    ((tag[offset + 4].toInt() and 0xFF) shl 21) or
                        ((tag[offset + 5].toInt() and 0xFF) shl 14) or
                        ((tag[offset + 6].toInt() and 0xFF) shl 7) or
                        (tag[offset + 7].toInt() and 0xFF)
                } else {
                    ((tag[offset + 4].toInt() and 0xFF) shl 24) or
                        ((tag[offset + 5].toInt() and 0xFF) shl 16) or
                        ((tag[offset + 6].toInt() and 0xFF) shl 8) or
                        (tag[offset + 7].toInt() and 0xFF)
                }
                if (frameSize <= 0 || offset + 10 + frameSize > tag.size) break

                if (id == "TXXX") {
                    val payload = tag.copyOfRange(offset + 10, offset + 10 + frameSize)
                    val text = decodeText(payload)
                    if (text.contains("replaygain", ignoreCase = true)) {
                        gainPattern.find(text.substringAfter('='))?.groupValues?.get(1)
                            ?.replace(',', '.')?.toFloatOrNull()?.let { return it }
                    }
                }
                offset += 10 + frameSize
            }
        }
        return null
    }

    /// TXXX payload: encoding byte, description, 0x00, value.
    private fun decodeText(payload: ByteArray): String {
        if (payload.isEmpty()) return ""
        val charset = when (payload[0].toInt()) {
            0, 3 -> Charsets.ISO_8859_1
            else -> Charsets.UTF_16
        }
        val body = payload.copyOfRange(1, payload.size)
        return String(body, charset).trim('\u0000')
    }

    private fun intLE(block: ByteArray, offset: Int): Int =
        (block[offset].toInt() and 0xFF) or
            ((block[offset + 1].toInt() and 0xFF) shl 8) or
            ((block[offset + 2].toInt() and 0xFF) shl 16) or
            ((block[offset + 3].toInt() and 0xFF) shl 24)

    private fun synchsafe(header: ByteArray, offset: Int): Int =
        ((header[offset].toInt() and 0x7F) shl 21) or
            ((header[offset + 1].toInt() and 0x7F) shl 14) or
            ((header[offset + 2].toInt() and 0x7F) shl 7) or
            (header[offset + 3].toInt() and 0x7F)
}
