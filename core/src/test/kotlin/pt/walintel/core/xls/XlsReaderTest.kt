package pt.walintel.core.xls

import org.junit.Test
import pt.walintel.core.testing.xlsxOf
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class XlsReaderTest {
    private fun assertRejected(bytes: ByteArray) {
        assertFailsWith<XlsException> { XlsReader.readFirstSheet(bytes) }
    }

    private fun shops(count: Int, length: Int, prefix: String = "LOJA EXEMPLO") =
        (0 until count).map { i -> listOf<Any?>("$prefix %04d ".format(i).padEnd(length, 'x'), i.toDouble()) }

    private fun asText(rows: List<List<Any?>>) =
        rows.map { row -> row.map { v -> if (v is Double) "%.0f".format(v) else v as String? } }

    private val largeRows = shops(300, 60)

    @Test
    fun readsTextAndNumbers() {
        val rows = listOf(
            listOf<Any?>("Data Operação", "Montante"),
            listOf<Any?>("01-02-2026", "-12,50 EUR"),
            listOf<Any?>(null, 3.0),
        )
        val expected = listOf(
            listOf<String?>("Data Operação", "Montante"),
            listOf<String?>("01-02-2026", "-12,50 EUR"),
            listOf<String?>(null, "3"),
        )
        assertEquals(expected, XlsReader.readFirstSheet(TestXls.build(rows)))
    }

    @Test
    fun readsNumbersInEveryEncoding() {
        val rows = listOf(
            listOf<Any?>(3.0, 0.5, -12.34, 3.14159, 1250000.0, -7.0),
            listOf<Any?>("x", 42.0, "y", 1e20, 12.5),
        )
        val workbook = TestXls.workbook(rows)
        val types = TestXls.recordTypes(workbook)
        assertTrue(TestXls.MULRK in types && TestXls.RK in types && TestXls.NUMBER in types)
        val expected = listOf(
            listOf<String?>("3", "0.5", "-12.34", "3.14159", "1250000", "-7"),
            listOf<String?>("x", "42", "y", "100000000000000000000", "12.5"),
        )
        assertEquals(expected, XlsReader.readFirstSheet(TestXls.cfb(workbook)))
    }

    @Test
    fun readsSharedStringsAcrossContinue() {
        for (utf16 in listOf(false, true)) {
            val workbook = TestXls.workbook(largeRows, utf16 = utf16)
            assertTrue(TestXls.recordTypes(workbook).count { it == TestXls.CONTINUE } >= 2)
            assertEquals(asText(largeRows), XlsReader.readFirstSheet(TestXls.cfb(workbook)), "utf16=$utf16")
        }
    }

    @Test
    fun readsUtf16Strings() {
        val rows = listOf(
            listOf<Any?>("Data Operação", "Descrição"),
            listOf<Any?>("Mãe", "-12,50 €"),
        )
        val expected = asText(rows)
        assertEquals(expected, XlsReader.readFirstSheet(TestXls.build(rows, utf16 = true)))
        assertEquals(expected, XlsReader.readFirstSheet(TestXls.build(rows)))
    }

    @Test
    fun readsInlineLabels() {
        val rows = listOf(listOf<Any?>("Descrição", "INÊS EXEMPLO", "-12,50 €"), listOf<Any?>(null, null, 2.0))
        val workbook = TestXls.workbook(rows, inlineLabels = true)
        assertTrue(TestXls.LABEL in TestXls.recordTypes(workbook))
        assertEquals(asText(rows), XlsReader.readFirstSheet(TestXls.cfb(workbook)))
    }

    @Test
    fun skipsEmptyRowsAndKeepsGapsLikeXlsx() {
        val rows = listOf(listOf<Any?>("a"), emptyList(), listOf<Any?>(null, null), listOf<Any?>(null, "b", null, "d"))
        val expected = listOf(listOf<String?>("a"), listOf<String?>(null, "b", null, "d"))
        assertEquals(expected, XlsReader.readFirstSheet(TestXls.build(rows)))
        val asStrings = rows.map { row -> row.map { it as String? } }
        assertEquals(expected, pt.walintel.core.xlsx.XlsxReader.readFirstSheet(xlsxOf(asStrings)))
    }

    @Test
    fun readsSmallWorkbookFromMiniStream() {
        val rows = shops(10, 30)
        assertTrue(TestXls.workbook(rows).size < 4096)
        assertEquals(asText(rows), XlsReader.readFirstSheet(TestXls.build(rows)))
    }

    @Test
    fun readsLargeWorkbook() {
        assertTrue(TestXls.workbook(largeRows).size >= 4096)
        assertEquals(asText(largeRows), XlsReader.readFirstSheet(TestXls.build(largeRows)))
    }

    @Test(timeout = 30000)
    fun readsWorkbookThatNeedsExtendedDifat() {
        // More than 109 FAT sectors (about 7 MB) forces DIFAT sectors after the header.
        val rows = shops(3000, 2500)
        val bytes = TestXls.build(rows)
        assertTrue(TestXls.headerInt(bytes, 0x48) > 0)
        assertEquals(asText(rows), XlsReader.readFirstSheet(bytes))
    }

    @Test
    fun readsStreamNamedBook() {
        val rows = listOf(listOf<Any?>("Loja Fictícia", 5.0))
        assertEquals(asText(rows), XlsReader.readFirstSheet(TestXls.cfb(TestXls.workbook(rows), name = "Book")))
    }

    @Test(timeout = 5000)
    fun rejectsNonCfb() {
        assertRejected(ByteArray(0))
        assertRejected("Data;Montante\n".toByteArray())
        assertRejected(xlsxOf(listOf(listOf("a"))))
        val badVersion = TestXls.build(listOf(listOf("a")))
        badVersion[0x1A] = 7
        assertRejected(badVersion)
        assertRejected(TestXls.cfb(ByteArray(100) { 7 }))
        assertRejected(TestXls.cfb(ByteArray(100) { 7 }, name = "Outro"))
    }

    @Test(timeout = 5000)
    fun rejectsTruncated() {
        for (full in listOf(TestXls.build(shops(10, 30)), TestXls.build(largeRows))) {
            for (size in listOf(8, 100, 511, 600, full.size / 2, full.size - 512)) {
                assertRejected(full.copyOf(size))
            }
        }
    }

    @Test(timeout = 5000)
    fun rejectsFatCycle() {
        val large = TestXls.build(largeRows)
        val start = TestXls.streamStartSector(large)
        large.copyOf().also { TestXls.setFatEntry(it, start + 1, start) }.let(::assertRejected)
        large.copyOf().also { TestXls.setFatEntry(it, start, start) }.let(::assertRejected)
        large.copyOf().also {
            val dir = TestXls.directorySector(it)
            TestXls.setFatEntry(it, dir, dir)
        }.let(::assertRejected)

        val small = TestXls.build(shops(10, 30))
        small.copyOf().also { TestXls.setMiniFatEntry(it, 1, 0) }.let(::assertRejected)
        small.copyOf().also { TestXls.setMiniFatEntry(it, 0, 0) }.let(::assertRejected)
    }

    @Test(timeout = 5000)
    fun rejectsSectorOutOfRange() {
        val large = TestXls.build(largeRows)
        val start = TestXls.streamStartSector(large)
        large.copyOf().also { TestXls.setFatEntry(it, start, 1_000_000) }.let(::assertRejected)
        large.copyOf().also { TestXls.setFatEntry(it, start, 0x7FFF_FFF0) }.let(::assertRejected)
        large.copyOf().also { TestXls.setInt(it, 0x30, 999_999) }.let(::assertRejected)
        large.copyOf().also { TestXls.setInt(it, 0x4C, 999_999) }.let(::assertRejected)

        val small = TestXls.build(shops(10, 30))
        small.copyOf().also { TestXls.setMiniFatEntry(it, 0, 500) }.let(::assertRejected)
    }

    @Test(timeout = 5000)
    fun rejectsOversized() {
        val bytes = ByteArray(XlsReader.MAX_INPUT_BYTES + 1)
        TestXls.build(listOf(listOf("a"))).copyInto(bytes)
        assertRejected(bytes)
    }

    @Test(timeout = 30000)
    fun rejectsTooManyCells() {
        val one: Any = 1.0
        val row = List(256) { one }
        val rows = List(XlsReader.MAX_CELLS / 256 + 1) { row }
        assertRejected(TestXls.build(rows))
    }

    @Test(timeout = 5000)
    fun rejectsTooMuchNumberText() {
        // Each 6-byte MULRK cell holds a float RK whose plain text is over 300 characters.
        val tiny: Any = java.lang.Double.MIN_NORMAL
        assertTrue(TestXls.rk(tiny as Double) != null)
        val row = List(256) { tiny }
        val bytes = TestXls.build(List(300) { row })
        assertTrue(bytes.size < 1024 * 1024)
        assertRejected(bytes)
    }

    @Test(timeout = 5000)
    fun stopsFollowingChainOnceStreamIsRead() {
        // The FAT chain goes on past the stream's last sector into a FAT sector (an invalid link).
        // It must not be followed: the reader only walks as many sectors as the stream needs.
        val bytes = TestXls.build(largeRows)
        val start = TestXls.streamStartSector(bytes)
        val sectors = (TestXls.workbook(largeRows).size + 511) / 512
        TestXls.setFatEntry(bytes, start + sectors - 1, 0)
        assertEquals(asText(largeRows), XlsReader.readFirstSheet(bytes))
    }

    @Test
    fun isXlsDetectsSignature() {
        assertTrue(isXls(TestXls.build(listOf(listOf("a")))))
        assertFalse(isXls(xlsxOf(listOf(listOf("a")))))
        assertFalse(isXls(byteArrayOf(0xD0.toByte(), 0xCF.toByte())))
        assertFalse(isXls(ByteArray(0)))
    }
}
