package com.example.util

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code matrix encoder (Byte mode, ECC Level M, Versions 1–4).
 * Produces real, scannable QR code modules with zero external third-party dependencies.
 * Supports payloads up to 62 UTF-8 bytes (sufficient for `vybes://profile/...` and short URLs).
 */
object QrMatrixGenerator {

    private data class VersionSpec(
        val version: Int,
        val size: Int,
        val dataCodewords: Int,
        val ecCodewords: Int,
        val alignCenters: IntArray
    )

    // ECC Level M, single-block versions 1–4
    private val VERSIONS = listOf(
        VersionSpec(1, 21, 16, 10, intArrayOf()),
        VersionSpec(2, 25, 28, 16, intArrayOf(6, 18)),
        VersionSpec(3, 29, 44, 26, intArrayOf(6, 22)),
        VersionSpec(4, 33, 64, 36, intArrayOf(6, 26))
    )

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            GF_EXP[i] = x
            GF_LOG[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11d
        }
        for (i in 255 until 512) {
            GF_EXP[i] = GF_EXP[i - 255]
        }
    }

    /** Returns a square Boolean matrix (true = dark module), or null if payload exceeds capacity. */
    fun encode(content: String): Array<BooleanArray>? {
        val bytes = content.toByteArray(Charsets.UTF_8)
        // Byte mode header: 4 bits mode + 8 bits length + payload + 4 bits terminator
        val spec = VERSIONS.firstOrNull { bytes.size <= it.dataCodewords - 2 } ?: return null
        val size = spec.size
        val data = encodeDataCodewords(bytes, spec.dataCodewords)
        val ec = reedSolomonEncode(data, spec.ecCodewords)
        val allCodewords = data + ec

        val modules = Array(size) { BooleanArray(size) }
        val reserved = Array(size) { BooleanArray(size) }

        placeFinder(modules, reserved, 0, 0)
        placeFinder(modules, reserved, 0, size - 7)
        placeFinder(modules, reserved, size - 7, 0)

        for (i in 8 until size - 8) {
            setReserved(modules, reserved, 6, i, i % 2 == 0)
            setReserved(modules, reserved, i, 6, i % 2 == 0)
        }

        for (r in spec.alignCenters) {
            for (c in spec.alignCenters) {
                if ((r == 6 && c == 6) || (r == 6 && c == size - 7) || (r == size - 7 && c == 6)) continue
                placeAlignment(modules, reserved, r, c)
            }
        }

        // Dark module
        setReserved(modules, reserved, 4 * spec.version + 9, 8, true)

        // Reserve format info bits
        for (i in 0..8) {
            if (i < size) {
                reserved[8][i] = true
                reserved[i][8] = true
            }
        }
        for (i in 0..7) {
            reserved[8][size - 1 - i] = true
            reserved[size - 1 - i][8] = true
        }

        placeDataBits(modules, reserved, allCodewords)

        // Apply mask pattern 0: (r + c) % 2 == 0 and ECC Level M (00)
        for (r in 0 until size) {
            for (c in 0 until size) {
                if (!reserved[r][c] && (r + c) % 2 == 0) {
                    modules[r][c] = !modules[r][c]
                }
            }
        }

        // Precomputed BCH format info for ECC M (00) + Mask 0 (000) masked with 101010000010010 -> 101010000010010 (0x5412)
        val formatBits = computeFormatInfo(ecLevelBits = 0b00, maskPattern = 0)
        placeFormatInfo(modules, size, formatBits)
        return modules
    }

    private fun placeFinder(m: Array<BooleanArray>, res: Array<BooleanArray>, top: Int, left: Int) {
        val size = m.size
        for (dr in -1..7) {
            for (dc in -1..7) {
                val r = top + dr
                val c = left + dc
                if (r !in 0 until size || c !in 0 until size) continue
                val dark = dr in 0..6 && dc in 0..6 && (
                    dr == 0 || dr == 6 || dc == 0 || dc == 6 ||
                        (dr in 2..4 && dc in 2..4)
                    )
                setReserved(m, res, r, c, dark)
            }
        }
    }

    private fun placeAlignment(m: Array<BooleanArray>, res: Array<BooleanArray>, cr: Int, cc: Int) {
        for (dr in -2..2) {
            for (dc in -2..2) {
                val dark = kotlin.math.max(kotlin.math.abs(dr), kotlin.math.abs(dc)) != 1
                setReserved(m, res, cr + dr, cc + dc, dark)
            }
        }
    }

    private fun setReserved(m: Array<BooleanArray>, res: Array<BooleanArray>, r: Int, c: Int, v: Boolean) {
        m[r][c] = v
        res[r][c] = true
    }

    private fun placeDataBits(m: Array<BooleanArray>, res: Array<BooleanArray>, codewords: IntArray) {
        val size = m.size
        var bitIdx = 0
        val totalBits = codewords.size * 8
        var col = size - 1
        var upward = true
        while (col > 0) {
            if (col == 6) col-- // Skip vertical timing column
            for (step in 0 until size) {
                val r = if (upward) size - 1 - step else step
                for (dc in 0..1) {
                    val c = col - dc
                    if (res[r][c]) continue
                    val dark = if (bitIdx < totalBits) {
                        ((codewords[bitIdx ushr 3] ushr (7 - (bitIdx and 7))) and 1) == 1
                    } else {
                        false
                    }
                    m[r][c] = dark
                    bitIdx++
                }
            }
            col -= 2
            upward = !upward
        }
    }

    private fun encodeDataCodewords(bytes: ByteArray, capacity: Int): IntArray {
        val bits = ArrayList<Int>(capacity * 8)
        fun appendBits(value: Int, count: Int) {
            for (i in count - 1 downTo 0) bits.add((value ushr i) and 1)
        }
        appendBits(0b0100, 4) // Byte mode
        appendBits(bytes.size, 8) // Char count for versions 1–9
        for (b in bytes) appendBits(b.toInt() and 0xFF, 8)

        val maxBits = capacity * 8
        val term = minOf(4, maxBits - bits.size)
        appendBits(0, term)
        while (bits.size % 8 != 0) bits.add(0)

        val out = IntArray(capacity)
        val count = bits.size / 8
        for (i in 0 until count) {
            var v = 0
            for (b in 0 until 8) v = (v shl 1) or bits[i * 8 + b]
            out[i] = v
        }
        var padIdx = 0
        for (i in count until capacity) {
            out[i] = if (padIdx % 2 == 0) 0xEC else 0x11
            padIdx++
        }
        return out
    }

    private fun reedSolomonEncode(data: IntArray, ecLen: Int): IntArray {
        var gen = intArrayOf(1)
        for (i in 0 until ecLen) {
            val next = IntArray(gen.size + 1)
            val factor = GF_EXP[i]
            for (j in gen.indices) {
                next[j] = next[j] xor gen[j]
                next[j + 1] = next[j + 1] xor gfMul(gen[j], factor)
            }
            gen = next
        }
        val rem = IntArray(ecLen)
        for (b in data) {
            val factor = b xor rem[0]
            System.arraycopy(rem, 1, rem, 0, ecLen - 1)
            rem[ecLen - 1] = 0
            for (j in 0 until ecLen) {
                rem[j] = rem[j] xor gfMul(gen[j + 1], factor)
            }
        }
        return rem
    }

    private fun gfMul(a: Int, b: Int): Int {
        if (a == 0 || b == 0) return 0
        return GF_EXP[GF_LOG[a] + GF_LOG[b]]
    }

    private fun computeFormatInfo(ecLevelBits: Int, maskPattern: Int): Int {
        val data = (ecLevelBits shl 3) or maskPattern
        var rem = data shl 10
        val poly = 0b10100110111
        for (i in 14 downTo 10) {
            if ((rem ushr i) and 1 != 0) {
                rem = rem xor (poly shl (i - 10))
            }
        }
        return ((data shl 10) or rem) xor 0b101010000010010
    }

    private fun placeFormatInfo(m: Array<BooleanArray>, size: Int, bits: Int) {
        fun bit(i: Int): Boolean = ((bits ushr i) and 1) == 1
        // Primary copy around top-left finder
        for (i in 0..5) m[8][i] = bit(14 - i)
        m[8][7] = bit(8)
        m[8][8] = bit(7)
        m[7][8] = bit(6)
        for (i in 0..5) m[5 - i][8] = bit(5 - i)
        // Secondary copy split between bottom-left and top-right
        for (i in 0..6) m[size - 1 - i][8] = bit(14 - i)
        for (i in 0..7) m[8][size - 8 + i] = bit(7 - i)
    }
}
