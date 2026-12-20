package com.teslahub.app

/** Views into one complete Annex B access unit. The caller owns the byte array. */
object AnnexB {
    data class Nal(val start: Int, val end: Int, val type: Int)

    fun units(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size): List<Nal> {
        if (offset < 0 || length < 4 || offset > bytes.size - length) return emptyList()
        val end = offset + length
        val result = ArrayList<Nal>()
        var start = -1
        var zeros = 0
        for (i in offset until end) {
            val value = bytes[i].toInt()
            if (value == 1 && zeros >= 2) {
                val previousEnd = i - zeros
                if (start in 0 until previousEnd) result.add(Nal(start, previousEnd, bytes[start].toInt() and 31))
                start = i + 1
                if (result.size >= 256) return emptyList()
            }
            zeros = if (value == 0) zeros + 1 else 0
        }
        val last = end - zeros
        if (start in 0 until last) result.add(Nal(start, last, bytes[start].toInt() and 31))
        return result
    }
}
