package pt.walintel.core.xls

import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.round

/**
 * Writes a minimal `.xls` (BIFF8 `Workbook` stream inside a version 3 compound file) for tests.
 * Strings go to the SST (or to LABEL records with [inlineLabels]); numbers go to RK, MULRK or NUMBER.
 */
object TestXls {
    const val BOF = 0x0809
    const val EOF = 0x000A
    const val BOUNDSHEET = 0x0085
    const val SST = 0x00FC
    const val CONTINUE = 0x003C
    const val LABELSST = 0x00FD
    const val LABEL = 0x0204
    const val NUMBER = 0x0203
    const val RK = 0x027E
    const val MULRK = 0x00BD

    private const val MAX_RECORD_DATA = 8224
    private const val SECTOR = 512
    private const val MINI_SECTOR = 64
    private const val MINI_CUTOFF = 4096
    private const val IDS_PER_SECTOR = SECTOR / 4
    private const val HEADER_DIFAT = 109
    private const val FREESECT = -1
    private const val ENDOFCHAIN = -2
    private const val FATSECT = -3
    private const val DIFSECT = -4

    fun build(rows: List<List<Any?>>, utf16: Boolean = false, inlineLabels: Boolean = false): ByteArray =
        cfb(workbook(rows, utf16, inlineLabels))

    /** The BIFF8 workbook stream alone. */
    fun workbook(rows: List<List<Any?>>, utf16: Boolean = false, inlineLabels: Boolean = false): ByteArray {
        val strings = LinkedHashMap<String, Int>()
        if (!inlineLabels) {
            for (row in rows) for (v in row) if (v is String) strings.getOrPut(v) { strings.size }
        }

        val globals = Bytes()
        globals.record(BOF, bof(0x0005))
        val boundSheetAt = globals.size + 4
        globals.record(BOUNDSHEET, Bytes().u32(0).u8(0).u8(0).u8(6).u8(0).ascii("Folha1"))
        if (!inlineLabels) {
            val total = rows.sumOf { row -> row.count { it is String } }
            val parts = sstParts(total, strings.keys, utf16)
            globals.record(SST, parts[0])
            for (part in parts.drop(1)) globals.record(CONTINUE, part)
        }
        globals.record(EOF, Bytes())
        globals.patchU32(boundSheetAt, globals.size)

        val sheet = Bytes()
        sheet.record(BOF, bof(0x0010))
        for ((r, row) in rows.withIndex()) {
            var c = 0
            while (c < row.size) {
                when (val v = row[c]) {
                    null -> c++
                    is String -> {
                        if (inlineLabels) {
                            val high = utf16 || v.any { it.code > 0xFF }
                            sheet.record(LABEL, cell(r, c).u16(v.length).u8(if (high) 1 else 0).chars(v, high))
                        } else {
                            sheet.record(LABELSST, cell(r, c).u32(strings.getValue(v)))
                        }
                        c++
                    }
                    is Number -> {
                        var end = c
                        while (end < row.size && (row[end] as? Number)?.let { rk(it.toDouble()) } != null) end++
                        val d = v.toDouble()
                        when {
                            end - c >= 2 -> {
                                val data = Bytes().u16(r).u16(c)
                                for (k in c until end) data.u16(0).u32(rk((row[k] as Number).toDouble())!!)
                                sheet.record(MULRK, data.u16(end - 1))
                                c = end
                            }
                            rk(d) != null -> { sheet.record(RK, cell(r, c).u32(rk(d)!!)); c++ }
                            else -> { sheet.record(NUMBER, cell(r, c).u64(d.toRawBits())); c++ }
                        }
                    }
                    else -> error("Unsupported cell value: $v")
                }
            }
        }
        sheet.record(EOF, Bytes())
        return globals.toByteArray() + sheet.toByteArray()
    }

    /** RK encoding of [d], or null when it cannot be represented exactly. */
    fun rk(d: Double): Int? {
        if (d == round(d) && abs(d) < (1 shl 29)) return (d.toInt() shl 2) or 2
        val bits = d.toRawBits()
        if (bits and 0x3_FFFF_FFFFL == 0L) return (bits ushr 32).toInt()
        val hundred = Math.round(d * 100)
        if (abs(hundred) < (1L shl 29) && hundred / 100.0 == d) return (hundred.toInt() shl 2) or 3
        return null
    }

    /** Wraps [stream] in a version 3 compound file as a stream called [name]. */
    fun cfb(stream: ByteArray, name: String = "Workbook"): ByteArray {
        val mini = stream.size < MINI_CUTOFF
        val miniSectors = if (mini) ceil(stream.size, MINI_SECTOR) else 0
        val miniFatSectors = ceil(miniSectors, IDS_PER_SECTOR)
        val miniStreamSize = miniSectors * MINI_SECTOR
        val miniStreamSectors = ceil(miniStreamSize, SECTOR)
        val streamSectors = if (mini) 0 else ceil(stream.size, SECTOR)
        val dataSectors = 1 + miniFatSectors + miniStreamSectors + streamSectors

        var fatCount = 1
        var difatCount = 0
        while (true) {
            val needFat = ceil(fatCount + difatCount + dataSectors, IDS_PER_SECTOR)
            val needDifat = if (needFat > HEADER_DIFAT) ceil(needFat - HEADER_DIFAT, IDS_PER_SECTOR - 1) else 0
            if (needFat == fatCount && needDifat == difatCount) break
            fatCount = needFat
            difatCount = needDifat
        }
        val dirSector = fatCount + difatCount
        val miniFatStart = dirSector + 1
        val miniStreamStart = miniFatStart + miniFatSectors
        val streamStart = miniStreamStart + miniStreamSectors
        val totalSectors = streamStart + streamSectors

        val fat = IntArray(fatCount * IDS_PER_SECTOR) { FREESECT }
        for (i in 0 until fatCount) fat[i] = FATSECT
        for (i in fatCount until dirSector) fat[i] = DIFSECT
        fun chain(start: Int, count: Int) {
            for (i in 0 until count) fat[start + i] = if (i == count - 1) ENDOFCHAIN else start + i + 1
        }
        chain(dirSector, 1)
        chain(miniFatStart, miniFatSectors)
        chain(miniStreamStart, miniStreamSectors)
        chain(streamStart, streamSectors)

        val out = ByteArray((1 + totalSectors) * SECTOR)
        val header = Bytes()
            .u32(0xE011CFD0.toInt()).u32(0xE11AB1A1.toInt())
            .zeros(16).u16(0x3E).u16(3).u16(0xFFFE).u16(9).u16(6).zeros(6)
            .u32(0).u32(fatCount).u32(dirSector).u32(0).u32(MINI_CUTOFF)
            .u32(if (mini) miniFatStart else ENDOFCHAIN).u32(miniFatSectors)
            .u32(if (difatCount > 0) fatCount else ENDOFCHAIN).u32(difatCount)
        for (i in 0 until HEADER_DIFAT) header.u32(if (i < fatCount) i else FREESECT)
        header.toByteArray().copyInto(out, 0)

        fun sectorAt(s: Int) = (s + 1) * SECTOR
        for (i in 0 until fatCount) {
            val b = Bytes()
            for (k in 0 until IDS_PER_SECTOR) b.u32(fat[i * IDS_PER_SECTOR + k])
            b.toByteArray().copyInto(out, sectorAt(i))
        }
        var nextFat = HEADER_DIFAT
        for (d in 0 until difatCount) {
            val b = Bytes()
            for (k in 0 until IDS_PER_SECTOR - 1) b.u32(if (nextFat < fatCount) nextFat++ else FREESECT)
            b.u32(if (d == difatCount - 1) ENDOFCHAIN else fatCount + d + 1)
            b.toByteArray().copyInto(out, sectorAt(fatCount + d))
        }

        val dir = Bytes()
        dir.dirEntry("Root Entry", 5, child = 1, start = if (mini) miniStreamStart else ENDOFCHAIN, size = miniStreamSize)
        dir.dirEntry(name, 2, child = -1, start = if (mini) 0 else streamStart, size = stream.size)
        repeat(2) { dir.dirEntry("", 0, child = -1, start = 0, size = 0) }
        dir.toByteArray().copyInto(out, sectorAt(dirSector))

        if (mini) {
            val miniFat = Bytes()
            for (i in 0 until miniFatSectors * IDS_PER_SECTOR) {
                miniFat.u32(if (i < miniSectors - 1) i + 1 else if (i == miniSectors - 1) ENDOFCHAIN else FREESECT)
            }
            miniFat.toByteArray().copyInto(out, sectorAt(miniFatStart))
            stream.copyInto(out, sectorAt(miniStreamStart))
        } else {
            stream.copyInto(out, sectorAt(streamStart))
        }
        return out
    }

    // --- helpers for hostile tests (version 3 files written by [cfb]) ---

    fun headerInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    fun setInt(bytes: ByteArray, offset: Int, value: Int) {
        for (k in 0 until 4) bytes[offset + k] = (value ushr (8 * k)).toByte()
    }

    fun directorySector(bytes: ByteArray): Int = headerInt(bytes, 0x30)

    /** First sector of the workbook stream (a mini sector when the stream is in the mini stream). */
    fun streamStartSector(bytes: ByteArray): Int = headerInt(bytes, (directorySector(bytes) + 1) * SECTOR + 128 + 0x74)

    fun setFatEntry(bytes: ByteArray, sector: Int, value: Int) {
        val fatSector = headerInt(bytes, 0x4C + 4 * (sector / IDS_PER_SECTOR))
        setInt(bytes, (fatSector + 1) * SECTOR + 4 * (sector % IDS_PER_SECTOR), value)
    }

    fun setMiniFatEntry(bytes: ByteArray, miniSector: Int, value: Int) {
        val miniFatSector = headerInt(bytes, 0x3C)
        setInt(bytes, (miniFatSector + 1) * SECTOR + 4 * miniSector, value)
    }

    /** Record types of a BIFF8 stream, in order. */
    fun recordTypes(workbook: ByteArray): List<Int> {
        val types = ArrayList<Int>()
        var pos = 0
        while (pos + 4 <= workbook.size) {
            types.add((workbook[pos].toInt() and 0xFF) or ((workbook[pos + 1].toInt() and 0xFF) shl 8))
            pos += 4 + ((workbook[pos + 2].toInt() and 0xFF) or ((workbook[pos + 3].toInt() and 0xFF) shl 8))
        }
        return types
    }

    private fun sstParts(total: Int, strings: Collection<String>, utf16: Boolean): List<Bytes> {
        val parts = ArrayList<Bytes>()
        var cur = Bytes().u32(total).u32(strings.size)
        for (s in strings) {
            val high = utf16 || s.any { it.code > 0xFF }
            val width = if (high) 2 else 1
            if (MAX_RECORD_DATA - cur.size < 3 + width) {
                parts.add(cur)
                cur = Bytes()
            }
            cur.u16(s.length).u8(if (high) 1 else 0)
            var i = 0
            while (i < s.length) {
                val room = (MAX_RECORD_DATA - cur.size) / width
                if (room == 0) {
                    parts.add(cur)
                    cur = Bytes().u8(if (high) 1 else 0)
                    continue
                }
                val n = min(room, s.length - i)
                cur.chars(s.substring(i, i + n), high)
                i += n
            }
        }
        parts.add(cur)
        return parts
    }

    private fun bof(type: Int) = Bytes().u16(0x0600).u16(type).u16(0x0DBB).u16(0x07CC).u32(0).u32(0x0006)

    private fun cell(r: Int, c: Int) = Bytes().u16(r).u16(c).u16(0)

    private fun ceil(n: Int, d: Int) = (n + d - 1) / d

    private class Bytes {
        private val out = ByteArrayOutputStream()
        val size get() = out.size()
        private var patches = ArrayList<Pair<Int, Int>>()

        fun u8(v: Int) = apply { out.write(v and 0xFF) }
        fun u16(v: Int) = apply { u8(v); u8(v ushr 8) }
        fun u32(v: Int) = apply { u16(v); u16(v ushr 16) }
        fun u64(v: Long) = apply { u32(v.toInt()); u32((v ushr 32).toInt()) }
        fun zeros(n: Int) = apply { repeat(n) { u8(0) } }
        fun ascii(s: String) = apply { for (ch in s) u8(ch.code) }
        fun chars(s: String, high: Boolean) = apply { for (ch in s) if (high) u16(ch.code) else u8(ch.code) }
        fun bytes(b: ByteArray) = apply { out.write(b) }

        fun record(type: Int, data: Bytes) = apply {
            val b = data.toByteArray()
            check(b.size <= MAX_RECORD_DATA) { "Record too long" }
            u16(type).u16(b.size).bytes(b)
        }

        fun patchU32(at: Int, v: Int) = apply { patches.add(at to v) }

        fun dirEntry(name: String, type: Int, child: Int, start: Int, size: Int) = apply {
            val nameBytes = Bytes().chars(name, high = true)
            if (name.isNotEmpty()) nameBytes.u16(0)
            bytes(nameBytes.toByteArray()).zeros(64 - nameBytes.size)
            u16(nameBytes.size).u8(type).u8(1)
            u32(-1).u32(-1).u32(child).zeros(16).u32(0).zeros(16)
            u32(start).u32(size).u32(0)
        }

        fun toByteArray(): ByteArray {
            val b = out.toByteArray()
            for ((at, v) in patches) setInt(b, at, v)
            return b
        }
    }
}
