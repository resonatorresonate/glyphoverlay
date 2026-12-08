package com.aol.calculator.config

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater

object ZipRewriter {

    private const val STORED = 0
    private const val LOCAL_HEADER_SIZE = 30
    private const val CENTRAL_HEADER_SIZE = 46
    private const val EOCD_SIZE = 22
    private const val LOCAL_SIGNATURE = 0x04034b50
    private const val CENTRAL_SIGNATURE = 0x02014b50
    private const val EOCD_SIGNATURE = 0x06054b50
    private const val ALIGNMENT_EXTRA_ID = 0xd935
    private const val VERSION_NEEDED = 20
    private const val ALIGN = 4

    private const val FLAG_DATA_DESCRIPTOR = 0x0008

    class Item(
        val name: ByteArray,
        val method: Int,
        val flags: Int,
        val dosTime: Int,
        val dosDate: Int,
        val externalAttrs: Int,
        val data: ByteArray
    )

    private class Done(
        val item: Item,
        val payload: ByteArray,
        val crc: Long,
        val extra: ByteArray,
        val localOffset: Long,
        val uncompressedSize: Int
    )

    fun rewrite(src: File, dst: File, patch: (Item) -> ByteArray) {
        val done = ArrayList<Done>()
        val counting = Counting(BufferedOutputStream(dst.outputStream()))
        counting.use { out ->
            read(src).forEach { item ->
                val data = patch(item)
                val payload = if (item.method == STORED) data else deflate(data)
                val crc = CRC32().apply { update(data) }.value
                val localOffset = out.size()
                val extra = alignExtra(item.name.size, localOffset, item.method)
                writeLocal(out, item, payload, crc, extra, data.size)
                done += Done(item, payload, crc, extra, localOffset, data.size)
            }
            val centralStart = out.size()
            done.forEach { writeCentral(out, it) }
            writeEocd(out, done.size, centralStart, out.size())
        }
    }

    private fun read(src: File): List<Item> {
        val result = ArrayList<Item>()
        RandomAccessFile(src, "r").use { raf ->
            val eocdAt = findEocd(raf)
            val count = u16At(raf, eocdAt + 10)
            var pos = u32At(raf, eocdAt + 16).toLong()
            repeat(count) {
                if (u32At(raf, pos) != CENTRAL_SIGNATURE) {
                    throw IllegalStateException("ZIP-Zentralverzeichnis beschadigt")
                }
                val flags = u16At(raf, pos + 8)
                val method = u16At(raf, pos + 10)
                val dosTime = u16At(raf, pos + 12)
                val dosDate = u16At(raf, pos + 14)
                val csize = u32At(raf, pos + 20)
                val usize = u32At(raf, pos + 24)
                val nameLen = u16At(raf, pos + 28)
                val extraLen = u16At(raf, pos + 30)
                val commentLen = u16At(raf, pos + 32)
                val attrs = u32At(raf, pos + 38)
                val localAt = u32At(raf, pos + 42).toLong()
                val name = ByteArray(nameLen).also { raf.seek(pos + 46); raf.readFully(it) }
                val dataAt = localDataOffset(raf, localAt)
                raf.seek(dataAt)
                val raw = ByteArray(csize).also { raf.readFully(it) }
                result += Item(name, method, flags and FLAG_DATA_DESCRIPTOR.inv(), dosTime, dosDate, attrs,
                    if (method == STORED) raw else inflate(raw, usize))
                pos += CENTRAL_HEADER_SIZE + nameLen + extraLen + commentLen
            }
        }
        return result
    }

    private fun localDataOffset(raf: RandomAccessFile, localAt: Long): Long {
        if (u32At(raf, localAt) != LOCAL_SIGNATURE) {
            throw IllegalStateException("ZIP-Lokalkopf beschadigt")
        }
        return localAt + LOCAL_HEADER_SIZE + u16At(raf, localAt + 26) + u16At(raf, localAt + 28)
    }

    private fun findEocd(raf: RandomAccessFile): Long {
        val tail = minOf(raf.length(), 65_536L).toInt()
        val buf = ByteArray(tail)
        raf.seek(raf.length() - tail)
        raf.readFully(buf)
        var i = buf.size - EOCD_SIZE
        while (i >= 0) {
            if (le32(buf, i) == EOCD_SIGNATURE) return raf.length() - tail + i
            i--
        }
        throw IllegalStateException("ZIP-Ende nicht gefunden")
    }

    private fun writeLocal(
        out: Counting, item: Item, payload: ByteArray, crc: Long, extra: ByteArray, uncompressedSize: Int
    ) {
        out.i32(LOCAL_SIGNATURE)
        out.u16(VERSION_NEEDED); out.u16(item.flags); out.u16(item.method)
        out.u16(item.dosTime); out.u16(item.dosDate)
        out.i32(crc)
        out.i32(payload.size.toLong()); out.i32(uncompressedSize.toLong())
        out.u16(item.name.size); out.u16(extra.size)
        out.write(item.name); out.write(extra); out.write(payload)
    }

    private fun writeCentral(out: Counting, d: Done) {
        out.i32(CENTRAL_SIGNATURE)
        out.u16(VERSION_NEEDED); out.u16(VERSION_NEEDED); out.u16(d.item.flags); out.u16(d.item.method)
        out.u16(d.item.dosTime); out.u16(d.item.dosDate)
        out.i32(d.crc)
        out.i32(d.payload.size.toLong()); out.i32(d.uncompressedSize.toLong())
        out.u16(d.item.name.size); out.u16(d.extra.size); out.u16(0)
        out.u16(0); out.u16(0)
        out.i32(d.item.externalAttrs.toLong())
        out.i32(d.localOffset)
        out.write(d.item.name); out.write(d.extra)
    }

    private fun writeEocd(out: Counting, count: Int, centralStart: Long, centralEnd: Long) {
        out.i32(EOCD_SIGNATURE)
        out.u16(0); out.u16(0); out.u16(count); out.u16(count)
        out.i32(centralEnd - centralStart)
        out.i32(centralStart)
        out.u16(0)
    }

    private fun alignExtra(nameLen: Int, offset: Long, method: Int): ByteArray {
        if (method != STORED) return ByteArray(0)
        val fixed = offset + LOCAL_HEADER_SIZE + nameLen + 6
        val pad = ((ALIGN - (fixed % ALIGN)) % ALIGN).toInt()
        val block = ByteArray(6 + pad)
        block[0] = (ALIGNMENT_EXTRA_ID and 0xFF).toByte()
        block[1] = ((ALIGNMENT_EXTRA_ID ushr 8) and 0xFF).toByte()
        block[2] = ((2 + pad) and 0xFF).toByte()
        block[3] = (((2 + pad) ushr 8) and 0xFF).toByte()
        block[4] = (ALIGN and 0xFF).toByte()
        block[5] = ((ALIGN ushr 8) and 0xFF).toByte()
        return block
    }

    private fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArrayOutputStream(data.size / 2 + 64)
        val buf = ByteArray(16384)
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        return out.toByteArray()
    }

    private fun inflate(data: ByteArray, expectedSize: Int): ByteArray {
        val inflater = Inflater(true)
        inflater.setInput(data)
        val out = ByteArray(expectedSize)
        var written = 0
        while (written < expectedSize && !inflater.finished()) {
            val n = inflater.inflate(out, written, expectedSize - written)
            if (n == 0 && inflater.needsInput()) break
            written += n
        }
        inflater.end()
        if (written != expectedSize) throw IllegalStateException("ZIP-Eintrag unvollstandig entpackt")
        return out
    }

    private class Counting(private val sink: OutputStream) : OutputStream() {
        private var bytes = 0L
        fun size(): Long = bytes
        override fun write(b: Int) { sink.write(b); bytes++ }
        override fun write(b: ByteArray, off: Int, len: Int) { sink.write(b, off, len); bytes += len }
        override fun flush() { sink.flush() }
        override fun close() { sink.close() }
        fun u16(v: Int) { write(v and 0xFF); write((v ushr 8) and 0xFF) }
        fun i32(v: Long) {
            write(v.toInt() and 0xFF)
            write(((v ushr 8) and 0xFF).toInt())
            write(((v ushr 16) and 0xFF).toInt())
            write(((v ushr 24) and 0xFF).toInt())
        }
        fun i32(v: Int) = i32(v.toLong())
    }

    private fun u16(raf: RandomAccessFile): Int =
        (raf.readByte().toInt() and 0xFF) or ((raf.readByte().toInt() and 0xFF) shl 8)

    private fun u16At(raf: RandomAccessFile, at: Long): Int {
        raf.seek(at)
        return u16(raf)
    }

    private fun u32(raf: RandomAccessFile): Int =
        (raf.readByte().toInt() and 0xFF) or
            ((raf.readByte().toInt() and 0xFF) shl 8) or
            ((raf.readByte().toInt() and 0xFF) shl 16) or
            ((raf.readByte().toInt() and 0xFF) shl 24)

    private fun u32At(raf: RandomAccessFile, at: Long): Int {
        raf.seek(at)
        return u32(raf)
    }

    private fun le32(buf: ByteArray, at: Int): Int =
        (buf[at].toInt() and 0xFF) or
            ((buf[at + 1].toInt() and 0xFF) shl 8) or
            ((buf[at + 2].toInt() and 0xFF) shl 16) or
            ((buf[at + 3].toInt() and 0xFF) shl 24)
}
