package com.teslahub.app

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Locale

/** Converts Annex B to one-sample ISO BMFF fragments. Video bytes are never decoded. */
internal class AvcFragmentMuxer(private val canvas: Boolean = false) {
    sealed interface Segment {
        data class Init(val mime: String, val width: Int, val height: Int, val bytes: ByteArray) : Segment
        data class Media(val bytes: ByteArray, val keyframeTimeUs: Long?) : Segment
        data class Audio(val bytes: ByteArray) : Segment
    }
    private data class Picture(val timestampUs: Long, val idr: Boolean, val data: ByteArray)
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var pending: Picture? = null
    private var firstTimestampUs = -1L
    private var width = 0
    private var height = 0
    private var sequence = 1

    /** The next source PTS determines the pending sample's duration. */
    fun accept(data: ByteArray, timestampUs: Long, width: Int, height: Int): List<Segment> {
        val nals = AnnexB.units(data)
        var changed = this.width != width || this.height != height
        this.width = width
        this.height = height
        for (nal in nals) {
            if (nal.type == 7 && nal.end - nal.start in 4..4096) {
                val value = data.copyOfRange(nal.start, nal.end)
                changed = changed || !value.contentEquals(sps)
                sps = value
            }
            if (nal.type == 8 && nal.end - nal.start in 2..4096) {
                val value = data.copyOfRange(nal.start, nal.end)
                changed = changed || !value.contentEquals(pps)
                pps = value
            }
        }
        if (changed) resetTimeline()
        if (timestampUs < 0 || nals.none { it.type in 1..5 }) return emptyList()
        val idr = nals.any { it.type == 5 }
        val output = ArrayList<Segment>(2)
        val previous = pending
        if (previous != null) {
            val duration = timestampUs - previous.timestampUs
            if (duration !in 1L..5_000_000L) resetTimeline()
            else {
                val timeUs = previous.timestampUs - firstTimestampUs
                val payload = if (canvas) bytes {
                    writeBytes("AVC1"); writeDouble(timeUs.toDouble()); writeInt(duration.toInt())
                    writeBoolean(previous.idr); write(previous.data)
                } else fragment(sequence++, timeUs, duration.toInt(), previous.idr, previous.data)
                output.add(Segment.Media(payload,
                    timeUs.takeIf { previous.idr }))
            }
        }
        if (firstTimestampUs < 0) {
            val configSps = sps
            val configPps = pps
            if (!idr || configSps == null || configPps == null || width !in 1..4096 || height !in 1..4096) return output
            firstTimestampUs = timestampUs
            val codec = (1..3).joinToString("") { "%02X".format(Locale.ROOT, configSps[it].toInt() and 255) }
            val description = bytes {
                writeByte(1); write(configSps, 1, 3)
                writeByte(255); writeByte(225); writeShort(configSps.size); write(configSps)
                writeByte(1); writeShort(configPps.size); write(configPps)
            }
            output.add(Segment.Init("video/mp4; codecs=\"avc1.$codec\"", width, height,
                if (canvas) description else initialization(width, height, description)))
        }
        val sample = bytes {
            for (nal in nals) {
                if (nal.type == 7 || nal.type == 8) continue
                writeInt(nal.end - nal.start)
                write(data, nal.start, nal.end - nal.start)
            }
        }
        pending = Picture(timestampUs, idr, sample)
        return output
    }

    private fun resetTimeline() {
        firstTimestampUs = -1L
        pending = null
        sequence = 1
    }

    fun audio(timestampUs: Long, track: Int, pcm: ByteArray): Segment.Audio? {
        if (firstTimestampUs < 0 || timestampUs < firstTimestampUs || track !in 1..3 ||
            pcm.isEmpty() || pcm.size > ReceiverBridge.MAX_PCM || pcm.size % (if (track == 1) 4 else 2) != 0) return null
        return Segment.Audio(bytes {
            writeBytes("PCM1"); writeDouble((timestampUs - firstTimestampUs).toDouble()); writeByte(track); write(pcm)
        })
    }

    private fun initialization(w: Int, h: Int, description: ByteArray): ByteArray {
        val ftyp = box("ftyp") {
            writeBytes("iso6"); writeInt(1); writeBytes("isomiso6avc1mp41")
        }
        val avcC = box("avcC") { write(description) }
        val avc1 = box("avc1") {
            write(ByteArray(6)); writeShort(1)
            write(ByteArray(16)); writeShort(w); writeShort(h)
            writeInt(0x00480000); writeInt(0x00480000); writeInt(0); writeShort(1)
            write(ByteArray(32)); writeShort(24); writeShort(-1); write(avcC)
        }
        val stbl = box("stbl") {
            write(full("stsd", 0) { writeInt(1); write(avc1) })
            for (name in listOf("stts", "stsc", "stco")) write(full(name, 0) { writeInt(0) })
            write(full("stsz", 0) { writeInt(0); writeInt(0) })
        }
        val minf = box("minf") {
            write(full("vmhd", 1) { writeLong(0) })
            write(box("dinf") { write(full("dref", 0) { writeInt(1); write(full("url ", 1) {}) }) })
            write(stbl)
        }
        val mdia = box("mdia") {
            write(full("mdhd", 0) { writeLong(0); writeInt(TIMESCALE); writeInt(0); writeShort(0x55c4); writeShort(0) })
            write(full("hdlr", 0) { writeInt(0); writeBytes("vide"); write(ByteArray(12)); writeBytes("Video"); writeByte(0) })
            write(minf)
        }
        val moov = box("moov") {
            write(full("mvhd", 0) {
                writeLong(0); writeInt(TIMESCALE); writeInt(0); writeInt(0x10000); writeShort(0x100)
                write(ByteArray(10)); matrix(); write(ByteArray(24)); writeInt(2)
            })
            write(box("trak") {
                write(full("tkhd", 7) {
                    writeLong(0); writeInt(1); writeInt(0); writeInt(0); write(ByteArray(16))
                    matrix(); writeInt(w shl 16); writeInt(h shl 16)
                })
                write(mdia)
            })
            write(box("mvex") {
                write(full("trex", 0) {
                    writeInt(1); writeInt(1); writeInt(0); writeInt(0); writeInt(0)
                })
            })
        }
        return ftyp + moov
    }

    private fun fragment(sequence: Int, time: Long, duration: Int, key: Boolean, sample: ByteArray): ByteArray {
        fun moof(offset: Int) = box("moof") {
            write(full("mfhd", 0) { writeInt(sequence) })
            write(box("traf") {
                write(full("tfhd", 0x020000) { writeInt(1) })
                write(full("tfdt", 0x01000000) { writeLong(time) })
                write(full("trun", 0x000701) {
                    writeInt(1); writeInt(offset); writeInt(duration); writeInt(sample.size)
                    writeInt(if (key) 0x02000000 else 0x01010000)
                })
            })
        }
        return moof(moof(0).size + 8) + box("mdat") { write(sample) }
    }

    private fun DataOutputStream.matrix() {
        for (value in intArrayOf(65536, 0, 0, 0, 65536, 0, 0, 0, 0x40000000)) writeInt(value)
    }

    private fun full(type: String, flags: Int, body: DataOutputStream.() -> Unit) =
        box(type) { writeInt(flags); body() }

    private fun box(type: String, body: DataOutputStream.() -> Unit): ByteArray {
        val payload = bytes(body)
        return bytes { writeInt(payload.size + 8); writeBytes(type); write(payload) }
    }

    private fun bytes(body: DataOutputStream.() -> Unit): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use(body)
        return buffer.toByteArray()
    }

    private companion object { const val TIMESCALE = 1_000_000 }
}
