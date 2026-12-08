package com.aol.calculator.config

import java.io.ByteArrayOutputStream
import java.io.OutputStream

object AxmlPatcher {

    private const val RES_XML_TYPE = 0x0003
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val POOL_HEADER_SIZE = 28
    private const val FLAG_UTF8 = 0x100
    private const val LENGTH_HIGH_BIT = 0x8000
    private const val ALIGN = 4

    class Result(val xml: ByteArray, val hits: Int)

    fun patch(xml: ByteArray, old: String, new: String): Result? {
        if (xml.size < 8 || u16(xml, 0) != RES_XML_TYPE) return null
        val xmlHeader = u16(xml, 2)
        val xmlSize = i32(xml, 4)
        if (xmlSize <= 0 || xmlSize > xml.size || xmlHeader < 8) return null

        val pool = xmlHeader
        if (pool + POOL_HEADER_SIZE > xml.size || u16(xml, pool) != RES_STRING_POOL_TYPE) return null
        val poolHeader = u16(xml, pool + 2)
        val poolSize = i32(xml, pool + 4)
        val stringCount = i32(xml, pool + 8)
        val styleCount = i32(xml, pool + 12)
        val flags = i32(xml, pool + 16)
        val stringsStart = i32(xml, pool + 20)
        if (stringCount <= 0 || styleCount > 0) return null
        if (poolHeader < POOL_HEADER_SIZE || pool + poolSize > xml.size) return null
        if (stringsStart < poolHeader + stringCount * 4) return null

        val table = pool + poolHeader
        val strings = ArrayList<String>(stringCount)
        for (k in 0 until stringCount) {
            val offsetAt = table + k * 4
            if (offsetAt + 4 > xml.size) return null
            val at = pool + stringsStart + i32(xml, offsetAt)
            val s = readString(xml, at, (flags and FLAG_UTF8) != 0) ?: return null
            strings += s
        }

        var hits = 0
        val patched = strings.map { s ->
            val found = countOccurrences(s, old)
            if (found == 0) s else { hits += found; s.replace(old, new) }
        }
        if (hits == 0) return Result(xml, 0)

        val utf8 = (flags and FLAG_UTF8) != 0
        val newPool = buildPool(patched, utf8)
        val rest = xml.copyOfRange(pool + poolSize, xmlSize)
        val out = ByteArray(xmlHeader + newPool.size + rest.size)
        putU16(out, 0, RES_XML_TYPE)
        putU16(out, 2, xmlHeader)
        putI32(out, 4, out.size)
        newPool.copyInto(out, xmlHeader)
        rest.copyInto(out, xmlHeader + newPool.size)
        return Result(out, hits)
    }

    private fun readString(buf: ByteArray, at: Int, utf8: Boolean): String? {
        if (at < 0 || at >= buf.size) return null
        return if (utf8) {
            val utf16Len = readUleb(buf, at) ?: return null
            val byteLen = readUleb(buf, utf16Len.next) ?: return null
            val start = byteLen.next
            val needed = start + byteLen.value
            if (needed > buf.size) return null
            val terminator = indexOfZero(buf, start, needed + 8)
            val end = if (terminator < 0 || terminator > needed) needed else terminator
            String(buf, start, end - start, Charsets.UTF_8)
        } else {
            if (at + 2 > buf.size) return null
            var length = u16(buf, at)
            var p = at + 2
            if (length and LENGTH_HIGH_BIT != 0) {
                if (p + 2 > buf.size) return null
                length = ((length and LENGTH_HIGH_BIT.inv()) shl 16) or u16(buf, p)
                p += 2
            }
            if (length < 0 || p + length * 2 + 2 > buf.size) return null
            val chars = CharArray(length) { u16(buf, p + it * 2).toChar() }
            String(chars)
        }
    }

    private fun buildPool(strings: List<String>, utf8: Boolean): ByteArray {
        val data = ByteArrayOutputStream(1 shl 16)
        val offsets = IntArray(strings.size)
        strings.forEachIndexed { index, s ->
            offsets[index] = data.size()
            if (utf8) {
                val encoded = s.toByteArray(Charsets.UTF_8)
                writeUleb(data, s.length)
                writeUleb(data, encoded.size)
                data.write(encoded)
                data.write(0)
            } else {
                writeU16(data, s.length)
                s.forEach { writeU16(data, it.code) }
                data.write(0)
                data.write(0)
            }
        }
        while (data.size() % ALIGN != 0) data.write(0)
        val payload = data.toByteArray()
        val stringsStart = POOL_HEADER_SIZE + offsets.size * 4
        val total = stringsStart + payload.size
        val out = ByteArrayOutputStream(total)
        writeU16(out, RES_STRING_POOL_TYPE)
        writeU16(out, POOL_HEADER_SIZE)
        writeI32(out, total)
        writeI32(out, offsets.size)
        writeI32(out, 0)
        writeI32(out, if (utf8) FLAG_UTF8 else 0)
        writeI32(out, stringsStart)
        writeI32(out, 0)
        offsets.forEach { writeI32(out, it) }
        out.write(payload)
        return out.toByteArray()
    }

    private class Uleb(val value: Int, val next: Int)

    private fun readUleb(buf: ByteArray, at: Int): Uleb? {
        var value = 0
        var shift = 0
        var i = at
        while (i < buf.size) {
            val b = buf[i].toInt() and 0xFF
            value = value or ((b and 0x7F) shl shift)
            i++
            if (b and 0x80 == 0) return Uleb(value, i)
            shift += 7
            if (shift > 28) return null
        }
        return null
    }

    private fun writeUleb(out: OutputStream, value: Int) {
        var v = value
        while (true) {
            val b = v and 0x7F
            v = v ushr 7
            if (v == 0) { out.write(b); return }
            out.write(b or 0x80)
        }
    }

    private fun indexOfZero(buf: ByteArray, from: Int, limit: Int): Int {
        var i = from
        val stop = minOf(limit, buf.size - 1)
        while (i <= stop) { if (buf[i] == 0.toByte()) return i; i++ }
        return -1
    }

    private fun countOccurrences(hay: String, needle: String): Int {
        if (needle.isEmpty()) return 0
        var n = 0
        var i = 0
        while (true) {
            val j = hay.indexOf(needle, i)
            if (j < 0) return n
            n++
            i = j + needle.length
        }
    }

    private fun u16(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)

    private fun i32(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 0xFF) or
            ((b[at + 1].toInt() and 0xFF) shl 8) or
            ((b[at + 2].toInt() and 0xFF) shl 16) or
            ((b[at + 3].toInt() and 0xFF) shl 24)

    private fun putU16(b: ByteArray, at: Int, v: Int) {
        b[at] = (v and 0xFF).toByte()
        b[at + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun putI32(b: ByteArray, at: Int, v: Int) {
        b[at] = (v and 0xFF).toByte()
        b[at + 1] = ((v ushr 8) and 0xFF).toByte()
        b[at + 2] = ((v ushr 16) and 0xFF).toByte()
        b[at + 3] = ((v ushr 24) and 0xFF).toByte()
    }

    private fun writeU16(out: OutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    private fun writeI32(out: OutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }
}
