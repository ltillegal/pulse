package com.ludens.pulse.data

import java.io.RandomAccessFile

data class TrackTags(val replayGain: Float? = null, val genre: String? = null)

/// Reads ReplayGain and genre from FLAC Vorbis comments or MP3 ID3v2 frames.
object ReplayGainReader {
    private val gainPattern = Regex("([-+]?\\d+(?:[.,]\\d+)?)")

    fun read(path: String, format: String): Float? = readTags(path, format).replayGain

    fun readTags(path: String, format: String): TrackTags = runCatching {
        when (format.lowercase()) {
            "flac" -> readFlac(path)
            "mp3" -> readMp3(path)
            else -> TrackTags()
        }
    }.getOrNull() ?: TrackTags()

    private fun readFlac(path: String): TrackTags {
        RandomAccessFile(path, "r").use { file ->
            val magic = ByteArray(4)
            if (file.read(magic) < 4 || String(magic) != "fLaC") return TrackTags()

            while (file.filePointer < file.length()) {
                val header = file.read()
                if (header < 0) return TrackTags()
                val isLast = (header and 0x80) != 0
                val type = header and 0x7F
                val length = ((file.read() shl 16) or (file.read() shl 8) or file.read())
                if (length < 0) return TrackTags()

                if (type == 4) {
                    val block = ByteArray(length)
                    file.readFully(block)
                    return parseVorbisComments(block)
                }
                if (isLast) return TrackTags()
                file.seek(file.filePointer + length)
            }
        }
        return TrackTags()
    }

    private fun parseVorbisComments(block: ByteArray): TrackTags {
        var offset = 0
        val vendorLength = intLE(block, offset)
        offset += 4 + vendorLength
        if (offset + 4 > block.size) return TrackTags()
        val count = intLE(block, offset)
        offset += 4
        var trackGain: Float? = null
        var albumGain: Float? = null
        var genre: String? = null

        repeat(count) {
            if (offset + 4 > block.size) return TrackTags(trackGain ?: albumGain, genre)
            val length = intLE(block, offset)
            offset += 4
            if (length < 0 || offset + length > block.size) return TrackTags(trackGain ?: albumGain, genre)
            val entry = String(block, offset, length, Charsets.UTF_8)
            offset += length
            val key = entry.substringBefore('=').uppercase()
            val value = entry.substringAfter('=', "")
            when (key) {
                "REPLAYGAIN_TRACK_GAIN" -> trackGain = gainPattern.find(value)?.groupValues?.get(1)?.replace(',', '.')?.toFloatOrNull()
                "REPLAYGAIN_ALBUM_GAIN" -> albumGain = gainPattern.find(value)?.groupValues?.get(1)?.replace(',', '.')?.toFloatOrNull()
                "GENRE" -> if (genre == null) genre = cleanGenre(value)
            }
        }
        return TrackTags(trackGain ?: albumGain, genre)
    }

    private fun readMp3(path: String): TrackTags {
        RandomAccessFile(path, "r").use { file ->
            val header = ByteArray(10)
            if (file.read(header) < 10) return TrackTags()
            if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) return TrackTags()

            val major = header[3].toInt() and 0xFF
            if (major !in 3..4) return TrackTags()
            val size = synchsafe(header, 6)
            val tag = ByteArray(size)
            file.readFully(tag)

            var gain: Float? = null
            var genre: String? = null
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

                val payload = tag.copyOfRange(offset + 10, offset + 10 + frameSize)
                when (id) {
                    "TXXX" -> {
                        val text = decodeText(payload)
                        if (gain == null && text.contains("replaygain", ignoreCase = true)) {
                            gain = gainPattern.find(text.substringAfter('='))?.groupValues?.get(1)
                                ?.replace(',', '.')?.toFloatOrNull()
                        }
                    }
                    "TCON" -> if (genre == null) genre = cleanGenre(decodeId3Text(payload))
                }
                if (gain != null && genre != null) break
                offset += 10 + frameSize
            }
            return TrackTags(gain, genre)
        }
    }

    /// TXXX payload: encoding byte, description, 0x00, value.
    private fun decodeText(payload: ByteArray): String {
        if (payload.isEmpty()) return ""
        val charset = when (payload[0].toInt()) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        val body = payload.copyOfRange(1, payload.size)
        return String(body, charset).trim('\u0000')
    }

    /// A plain ID3 text frame: encoding byte followed by the text.
    private fun decodeId3Text(payload: ByteArray): String {
        if (payload.isEmpty()) return ""
        val charset = when (payload[0].toInt()) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        return String(payload, 1, payload.size - 1, charset)
    }

    private fun cleanGenre(raw: String): String? {
        var value = raw.substringBefore('\u0000').trim()
        if (value.isEmpty()) return null
        // TCON often stores "(17)" or "(17)Rock"; a bare numeric genre is skipped.
        val numericPrefix = Regex("^\\((\\d+)\\)(.*)$").matchEntire(value)
        if (numericPrefix != null) {
            value = numericPrefix.groupValues[2].trim()
        } else if (value.matches(Regex("^\\d+$"))) {
            value = ""
        }
        return value.take(60).ifEmpty { null }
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
