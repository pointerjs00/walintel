package pt.walintel.core.xls

import java.math.BigDecimal
import java.util.BitSet
import java.util.TreeMap
import kotlin.math.min

class XlsException(message: String) : Exception(message)

private val CFB_SIGNATURE = intArrayOf(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1)

/** True when [bytes] start with the OLE2 compound file signature used by `.xls`. */
fun isXls(bytes: ByteArray): Boolean =
    bytes.size >= CFB_SIGNATURE.size && CFB_SIGNATURE.indices.all { (bytes[it].toInt() and 0xFF) == CFB_SIGNATURE[it] }

/**
 * Reads the first worksheet of a BIFF8 `.xls` into the same shape as `XlsxReader.readFirstSheet`:
 * rows without cells are skipped, gaps inside a row are `null`, numbers become plain decimal text.
 */
object XlsReader {
    internal const val MAX_INPUT_BYTES = 20 * 1024 * 1024
    internal const val MAX_CELLS = 1_000_000

    fun readFirstSheet(bytes: ByteArray): List<List<String?>> {
        if (bytes.size > MAX_INPUT_BYTES) throw XlsException("File too large")
        if (!isXls(bytes)) throw XlsException("Not an .xls file")
        try {
            return Biff8(CompoundFile(bytes).workbookStream()).readFirstSheet()
        } catch (e: XlsException) {
            throw e
        } catch (e: RuntimeException) {
            throw XlsException("Malformed .xls: ${e.javaClass.simpleName}")
        }
    }
}

/** Minimal reader of the OLE2 compound file (CFB) container. */
private class CompoundFile(private val data: ByteArray) {
    private val sectorShift: Int
    private val sectorSize: Int
    private val version: Int
    private val fat: IntArray

    init {
        if (data.size < HEADER_SIZE) throw XlsException("Truncated header")
        version = u16(data, 0x1A)
        sectorShift = u16(data, 0x1E)
        if (!(version == 3 && sectorShift == 9) && !(version == 4 && sectorShift == 12)) {
            throw XlsException("Unsupported compound file version")
        }
        if (u16(data, 0x20) != MINI_SECTOR_SHIFT) throw XlsException("Unsupported mini sector size")
        sectorSize = 1 shl sectorShift
        fat = readFat()
    }

    fun workbookStream(): ByteArray {
        val entries = readDirectory()
        val root = entries.firstOrNull { it.type == TYPE_ROOT } ?: throw XlsException("Missing root entry")
        val streams = entries.filter { it.type == TYPE_STREAM }
        val workbook = streams.firstOrNull { it.name.equals("Workbook", ignoreCase = true) }
            ?: streams.firstOrNull { it.name.equals("Book", ignoreCase = true) }
            ?: throw XlsException("Missing Workbook stream")
        if (workbook.size >= MINI_STREAM_CUTOFF) return readStream(workbook.start, workbook.size)
        val miniStream = readStream(root.start, root.size)
        val miniFat = sectorsToIds(chain(i32(data, 0x3C), fat, sectorsInFile()))
        return readMiniStream(miniStream, miniFat, workbook.start, workbook.size)
    }

    private fun readFat(): IntArray {
        val fatCount = u32(data, 0x2C)
        if (fatCount > data.size / sectorSize) throw XlsException("Invalid FAT size")
        val fatSectors = ArrayList<Int>()
        for (i in 0 until HEADER_DIFAT_ENTRIES) {
            val s = i32(data, 0x4C + 4 * i)
            if (s != FREESECT) fatSectors.add(s)
        }
        val perDifatSector = sectorSize / 4 - 1
        val visited = HashSet<Int>()
        var difat = i32(data, 0x44)
        while (fatSectors.size < fatCount && difat != ENDOFCHAIN && difat != FREESECT) {
            if (!visited.add(difat)) throw XlsException("Cycle in DIFAT chain")
            val offset = sectorOffset(difat)
            for (i in 0 until perDifatSector) {
                val s = i32(data, offset + 4 * i)
                if (s != FREESECT) fatSectors.add(s)
            }
            difat = i32(data, offset + 4 * perDifatSector)
        }
        if (fatSectors.size < fatCount) throw XlsException("Incomplete FAT")
        return sectorsToIds(fatSectors.subList(0, fatCount.toInt()))
    }

    private fun sectorsToIds(sectors: List<Int>): IntArray {
        val perSector = sectorSize / 4
        val ids = IntArray(sectors.size * perSector)
        for ((k, s) in sectors.withIndex()) {
            val offset = sectorOffset(s)
            for (i in 0 until perSector) ids[k * perSector + i] = i32(data, offset + 4 * i)
        }
        return ids
    }

    private fun readDirectory(): List<DirEntry> {
        val entries = ArrayList<DirEntry>()
        for (s in chain(i32(data, 0x30), fat, sectorsInFile())) {
            val offset = sectorOffset(s)
            for (e in offset until offset + sectorSize step DIR_ENTRY_SIZE) {
                val nameLength = u16(data, e + 0x40)
                val name = if (nameLength in 2..64) String(data, e, nameLength - 2, Charsets.UTF_16LE) else ""
                val size = if (version == 3) u32(data, e + 0x78) else u64(data, e + 0x78)
                entries.add(DirEntry(name, data[e + 0x42].toInt() and 0xFF, i32(data, e + 0x74), size))
            }
        }
        return entries
    }

    private fun readStream(start: Int, size: Long): ByteArray {
        val out = allocate(size)
        var pos = 0
        for (s in chain(start, fat, ceilDiv(out.size, sectorSize))) {
            val n = min(sectorSize, out.size - pos)
            data.copyInto(out, pos, sectorOffset(s), sectorOffset(s) + n)
            pos += n
        }
        if (pos < out.size) throw XlsException("Truncated stream")
        return out
    }

    private fun readMiniStream(miniStream: ByteArray, miniFat: IntArray, start: Int, size: Long): ByteArray {
        val out = allocate(size)
        var pos = 0
        for (s in chain(start, miniFat, ceilDiv(out.size, MINI_SECTOR_SIZE))) {
            val n = min(MINI_SECTOR_SIZE, out.size - pos)
            val offset = s.toLong() * MINI_SECTOR_SIZE
            if (offset + n > miniStream.size) throw XlsException("Mini sector out of range")
            miniStream.copyInto(out, pos, offset.toInt(), offset.toInt() + n)
            pos += n
        }
        if (pos < out.size) throw XlsException("Truncated stream")
        return out
    }

    private fun allocate(size: Long): ByteArray {
        if (size < 0 || size > data.size) throw XlsException("Invalid stream size")
        return ByteArray(size.toInt())
    }

    private fun sectorsInFile(): Int = data.size / sectorSize

    private fun ceilDiv(n: Int, d: Int): Int = (n + d - 1) / d

    /**
     * Follows a sector chain for at most [maxLength] sectors (what the caller can use), so a long
     * chain is never walked past that. Every sector is visited at most once: cycles end with an error.
     */
    private fun chain(start: Int, table: IntArray, maxLength: Int): List<Int> {
        val result = ArrayList<Int>(min(maxLength, 1024))
        val visited = BitSet()
        var s = start
        while (s != ENDOFCHAIN && result.size < maxLength) {
            if (s < 0 || s >= table.size) throw XlsException("Sector out of range")
            if (visited.get(s)) throw XlsException("Cycle in sector chain")
            visited.set(s)
            result.add(s)
            s = table[s]
        }
        return result
    }

    private fun sectorOffset(sector: Int): Int {
        if (sector < 0) throw XlsException("Sector out of range")
        val offset = (sector.toLong() + 1) shl sectorShift
        if (offset + sectorSize > data.size) throw XlsException("Sector out of range")
        return offset.toInt()
    }

    private class DirEntry(val name: String, val type: Int, val start: Int, val size: Long)

    private companion object {
        const val HEADER_SIZE = 512
        const val HEADER_DIFAT_ENTRIES = 109
        const val DIR_ENTRY_SIZE = 128
        const val MINI_SECTOR_SHIFT = 6
        const val MINI_SECTOR_SIZE = 1 shl MINI_SECTOR_SHIFT
        const val MINI_STREAM_CUTOFF = 4096L
        const val TYPE_STREAM = 2
        const val TYPE_ROOT = 5
        const val FREESECT = -1
        const val ENDOFCHAIN = -2
    }
}

/** Reader of the BIFF8 records needed to get the first worksheet's cell values. */
private class Biff8(private val s: ByteArray) {
    private var totalChars = 0L
    private var cellCount = 0
    private val rows = TreeMap<Int, ArrayList<String?>>()

    private class Record(val type: Int, val offset: Int, val length: Int) {
        val end get() = offset + length
    }

    fun readFirstSheet(): List<List<String?>> {
        var record = record(0)
        checkBof(record, DT_GLOBALS)
        var sheetOffset = -1L
        var sst: List<String> = emptyList()
        var pos = record.end
        while (true) {
            record = record(pos)
            pos = record.end
            when (record.type) {
                EOF -> break
                BOUNDSHEET -> if (sheetOffset < 0 && record.length >= 6 && byte(record.offset + 5) == SHEET_WORKSHEET) {
                    sheetOffset = u32(s, record.offset)
                }
                SST -> {
                    val parts = arrayListOf(s.copyOfRange(record.offset, record.end))
                    while (pos + 4 <= s.size && u16(s, pos) == CONTINUE) {
                        val next = record(pos)
                        parts.add(s.copyOfRange(next.offset, next.end))
                        pos = next.end
                    }
                    sst = parseSst(parts)
                }
            }
        }
        if (sheetOffset < 0 || sheetOffset >= s.size) throw XlsException("Missing worksheet")
        readSheet(sheetOffset.toInt(), sst)
        return rows.values.toList()
    }

    private fun readSheet(start: Int, sst: List<String>) {
        var record = record(start)
        checkBof(record, DT_WORKSHEET)
        var depth = 1
        var pos = record.end
        while (depth > 0) {
            record = record(pos)
            pos = record.end
            val o = record.offset
            when (record.type) {
                BOF -> depth++
                EOF -> depth--
                else -> if (depth == 1) when (record.type) {
                    LABELSST -> if (record.length >= 10) {
                        val index = u32(s, o + 6)
                        if (index < sst.size) put(u16(s, o), u16(s, o + 2), sst[index.toInt()])
                    }
                    LABEL -> if (record.length >= 9) {
                        val count = u16(s, o + 6)
                        val high = byte(o + 8) and 1 != 0
                        if (9 + count * (if (high) 2 else 1) > record.length) throw XlsException("Malformed LABEL")
                        put(u16(s, o), u16(s, o + 2), decode(s, o + 9, count, high))
                    }
                    NUMBER -> if (record.length >= 14) {
                        put(u16(s, o), u16(s, o + 2), formatNumber(Double.fromBits(u64(s, o + 6))))
                    }
                    RK -> if (record.length >= 10) {
                        put(u16(s, o), u16(s, o + 2), formatNumber(rkValue(i32(s, o + 6))))
                    }
                    MULRK -> if (record.length >= 6) {
                        val row = u16(s, o)
                        val firstCol = u16(s, o + 2)
                        for (i in 0 until (record.length - 6) / 6) {
                            put(row, firstCol + i, formatNumber(rkValue(i32(s, o + 4 + 6 * i + 2))))
                        }
                    }
                }
            }
        }
    }

    private fun put(row: Int, col: Int, value: String) {
        if (col >= MAX_COLUMNS) throw XlsException("Invalid column")
        if (++cellCount > XlsReader.MAX_CELLS) throw XlsException("Too many cells")
        // Every placed value counts, numbers included; SST text alone is bounded by the input size.
        totalChars += value.length
        if (totalChars > MAX_TOTAL_CHARS) throw XlsException("Too much text")
        val cells = rows.getOrPut(row) { ArrayList() }
        while (cells.size <= col) cells.add(null)
        cells[col] = value
    }

    private fun parseSst(parts: List<ByteArray>): List<String> {
        val reader = ContinuedReader(parts)
        reader.u32() // total references
        val unique = reader.u32()
        val strings = ArrayList<String>()
        while (strings.size < unique && reader.hasMore()) {
            val count = reader.u16()
            val flags = reader.u8()
            val runs = if (flags and 0x08 != 0) reader.u16() else 0
            val extended = if (flags and 0x04 != 0) reader.u32() else 0L
            strings.add(reader.chars(count, flags and 0x01 != 0))
            reader.skip(4L * runs + extended)
        }
        return strings
    }

    private fun record(pos: Int): Record {
        if (pos < 0 || pos + 4 > s.size) throw XlsException("Truncated workbook")
        val record = Record(u16(s, pos), pos + 4, u16(s, pos + 2))
        if (record.end > s.size) throw XlsException("Truncated workbook")
        return record
    }

    private fun checkBof(record: Record, expectedType: Int) {
        if (record.type != BOF || record.length < 4) throw XlsException("Not a BIFF8 workbook")
        if (u16(s, record.offset) != BIFF8_VERSION) throw XlsException("Unsupported BIFF version")
        if (u16(s, record.offset + 2) != expectedType) throw XlsException("Unexpected substream")
    }

    private fun byte(at: Int) = s[at].toInt() and 0xFF

    /**
     * Reads data split over an SST record and its CONTINUE records. Raw fields cross record
     * boundaries freely; string characters that cross one restart with a new option-flags byte.
     */
    private class ContinuedReader(private val parts: List<ByteArray>) {
        private var part = 0
        private var pos = 0

        private fun skipExhausted() {
            while (part < parts.size && pos >= parts[part].size) {
                part++
                pos = 0
            }
        }

        fun hasMore(): Boolean {
            skipExhausted()
            return part < parts.size
        }

        fun u8(): Int {
            if (!hasMore()) throw XlsException("Truncated SST")
            return parts[part][pos++].toInt() and 0xFF
        }

        fun u16(): Int = u8() or (u8() shl 8)

        fun u32(): Long = u16().toLong() or (u16().toLong() shl 16)

        fun skip(n: Long) {
            var left = n
            while (left > 0) {
                if (!hasMore()) throw XlsException("Truncated SST")
                val take = min(left, (parts[part].size - pos).toLong()).toInt()
                pos += take
                left -= take
            }
        }

        fun chars(count: Int, highByte: Boolean): String {
            val sb = StringBuilder(count)
            var high = highByte
            while (sb.length < count) {
                if (part >= parts.size) throw XlsException("Truncated SST")
                val bytes = parts[part]
                if (pos >= bytes.size) {
                    part++
                    pos = 0
                    high = u8() and 0x01 != 0
                    continue
                }
                val width = if (high) 2 else 1
                val n = min((bytes.size - pos) / width, count - sb.length)
                if (n == 0) throw XlsException("Malformed SST string")
                sb.append(decode(bytes, pos, n, high))
                pos += n * width
            }
            return sb.toString()
        }
    }

    private companion object {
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
        const val BIFF8_VERSION = 0x0600
        const val DT_GLOBALS = 0x0005
        const val DT_WORKSHEET = 0x0010
        const val SHEET_WORKSHEET = 0
        const val MAX_COLUMNS = 256
        const val MAX_TOTAL_CHARS = 20_000_000L
    }
}

private fun rkValue(rk: Int): Double {
    val value = if (rk and 0x02 != 0) (rk shr 2).toDouble() else Double.fromBits((rk.toLong() and 0xFFFF_FFFCL) shl 32)
    return if (rk and 0x01 != 0) value / 100 else value
}

/** Plain decimal text without exponent or trailing zeros: 3.0 → "3", 12.50 → "12.5". */
private fun formatNumber(d: Double): String =
    if (d.isNaN() || d.isInfinite()) d.toString() else BigDecimal.valueOf(d).stripTrailingZeros().toPlainString()

/** Characters stored as single bytes (Latin-1, "compressed") or as UTF-16LE. */
private fun decode(bytes: ByteArray, offset: Int, count: Int, high: Boolean): String =
    if (high) String(bytes, offset, count * 2, Charsets.UTF_16LE) else String(bytes, offset, count, Charsets.ISO_8859_1)

private fun u16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)

private fun i32(b: ByteArray, at: Int): Int = u16(b, at) or (u16(b, at + 2) shl 16)

private fun u32(b: ByteArray, at: Int): Long = i32(b, at).toLong() and 0xFFFF_FFFFL

private fun u64(b: ByteArray, at: Int): Long = u32(b, at) or (u32(b, at + 4) shl 32)
