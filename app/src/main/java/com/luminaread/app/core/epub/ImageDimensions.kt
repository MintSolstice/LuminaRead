package com.luminaread.app.core.epub

import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * 纯 Kotlin 字节头图片尺寸探测工具（PNG / JPEG / GIF / WEBP）。
 * 零 Bitmap 内存分配，完全兼容纯 JVM 单元测试。
 */
object ImageDimensions {

    data class Size(val width: Int, val height: Int) {
        val aspectRatio: Float get() = if (height > 0) width.toFloat() / height.toFloat() else 0.75f
    }

    fun probeFile(file: File): Size? {
        if (!file.exists() || !file.isFile || file.length() < 10) return null
        return runCatching {
            FileInputStream(file).use { stream ->
                val header = readUpTo(stream, 65536)
                probeBytes(header)
            }
        }.getOrNull()
    }

    fun probeBytes(bytes: ByteArray): Size? {
        if (bytes.size < 10) return null
        return probePng(bytes)
            ?: probeGif(bytes)
            ?: probeWebp(bytes)
            ?: probeJpeg(bytes)
    }

    private fun probePng(b: ByteArray): Size? {
        if (b.size < 24) return null
        if (b[0] != 0x89.toByte() || b[1] != 0x50.toByte() ||
            b[2] != 0x4E.toByte() || b[3] != 0x47.toByte() ||
            b[4] != 0x0D.toByte() || b[5] != 0x0A.toByte() ||
            b[6] != 0x1A.toByte() || b[7] != 0x0A.toByte()
        ) return null
        val w = readInt32BE(b, 16)
        val h = readInt32BE(b, 20)
        return validSize(w, h)
    }

    private fun probeGif(b: ByteArray): Size? {
        if (b.size < 10) return null
        if (b[0] != 'G'.code.toByte() || b[1] != 'I'.code.toByte() || b[2] != 'F'.code.toByte()) return null
        val w = readUInt16LE(b, 6)
        val h = readUInt16LE(b, 8)
        return validSize(w, h)
    }

    private fun probeWebp(b: ByteArray): Size? {
        if (b.size < 30) return null
        if (b[0] != 'R'.code.toByte() || b[1] != 'I'.code.toByte() ||
            b[2] != 'F'.code.toByte() || b[3] != 'F'.code.toByte() ||
            b[8] != 'W'.code.toByte() || b[9] != 'E'.code.toByte() ||
            b[10] != 'B'.code.toByte() || b[11] != 'P'.code.toByte()
        ) return null
        val c0 = b[12].toInt().toChar()
        val c1 = b[13].toInt().toChar()
        val c2 = b[14].toInt().toChar()
        val c3 = b[15].toInt().toChar()
        val chunkType = "$c0$c1$c2$c3"
        return when (chunkType) {
            "VP8 " -> {
                if (b.size < 30) return null
                // 关键帧标识 0x9D 0x01 0x2A
                if (b[23] == 0x9D.toByte() && b[24] == 0x01.toByte() && b[25] == 0x2A.toByte()) {
                    val w = readUInt16LE(b, 26) and 0x3FFF
                    val h = readUInt16LE(b, 28) and 0x3FFF
                    validSize(w, h)
                } else null
            }
            "VP8L" -> {
                if (b.size < 25 || b[20] != 0x2F.toByte()) return null
                val b1 = b[21].toInt() and 0xFF
                val b2 = b[22].toInt() and 0xFF
                val b3 = b[23].toInt() and 0xFF
                val b4 = b[24].toInt() and 0xFF
                val w = 1 + (((b2 and 0x3F) shl 8) or b1)
                val h = 1 + (((b4 and 0x0F) shl 10) or (b3 shl 2) or ((b2 and 0xC0) shr 6))
                validSize(w, h)
            }
            "VP8X" -> {
                if (b.size < 30) return null
                val w = 1 + readUInt24LE(b, 24)
                val h = 1 + readUInt24LE(b, 27)
                validSize(w, h)
            }
            else -> null
        }
    }

    private fun probeJpeg(b: ByteArray): Size? {
        if (b.size < 4 || b[0] != 0xFF.toByte() || b[1] != 0xD8.toByte()) return null
        var i = 2
        while (i + 3 < b.size) {
            if (b[i] != 0xFF.toByte()) {
                i++
                continue
            }
            while (i < b.size && b[i] == 0xFF.toByte()) i++
            if (i >= b.size) break
            val marker = b[i].toInt() and 0xFF
            i++
            if (marker == 0xD8 || marker == 0xD9 || marker == 0x01 || marker in 0xD0..0xD7) {
                continue
            }
            if (i + 1 >= b.size) break
            val segLen = readUInt16BE(b, i)
            if (segLen < 2) break
            // SOF0..SOF3, SOF5..SOF7, SOF9..SOF11, SOF13..SOF15
            val isSof = marker in setOf(
                0xC0, 0xC1, 0xC2, 0xC3,
                0xC5, 0xC6, 0xC7,
                0xC9, 0xCA, 0xCB,
                0xCD, 0xCE, 0xCF
            )
            if (isSof) {
                if (i + 6 >= b.size) return null
                val h = readUInt16BE(b, i + 3)
                val w = readUInt16BE(b, i + 5)
                return validSize(w, h)
            }
            i += segLen
        }
        return null
    }

    private fun validSize(w: Int, h: Int): Size? =
        if (w in 1..20_000 && h in 1..20_000) Size(w, h) else null

    private fun readUInt16BE(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0xFF) shl 8) or (b[offset + 1].toInt() and 0xFF)

    private fun readUInt16LE(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or ((b[offset + 1].toInt() and 0xFF) shl 8)

    private fun readUInt24LE(b: ByteArray, offset: Int): Int =
        (b[offset].toInt() and 0xFF) or
            ((b[offset + 1].toInt() and 0xFF) shl 8) or
            ((b[offset + 2].toInt() and 0xFF) shl 16)

    private fun readInt32BE(b: ByteArray, offset: Int): Int =
        ((b[offset].toInt() and 0xFF) shl 24) or
            ((b[offset + 1].toInt() and 0xFF) shl 16) or
            ((b[offset + 2].toInt() and 0xFF) shl 8) or
            (b[offset + 3].toInt() and 0xFF)

    private fun readUpTo(stream: InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buffer, total, maxBytes - total)
            if (read <= 0) break
            total += read
        }
        return if (total == maxBytes) buffer else buffer.copyOf(total)
    }
}
