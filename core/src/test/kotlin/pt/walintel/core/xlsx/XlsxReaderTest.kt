package pt.walintel.core.xlsx

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import pt.walintel.core.testing.xlsxOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class XlsxReaderTest {
    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun sheetXml(body: String) =
        """<?xml version="1.0" encoding="UTF-8"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>$body</sheetData></worksheet>"""

    @Test
    fun roundTripsRows() {
        val rows = listOf(
            listOf<String?>("Data Movimento", "Descrição"),
            listOf<String?>("29/11/2026", "COMPRA X 1/1"),
        )
        assertEquals(rows, XlsxReader.readFirstSheet(xlsxOf(rows)))
    }

    @Test
    fun omittedCellsBecomeNull() {
        val row = listOf("a", "b", "c", null, null, "f")
        val result = XlsxReader.readFirstSheet(xlsxOf(listOf(row)))
        assertEquals(1, result.size)
        assertEquals(6, result[0].size)
        assertNull(result[0][3])
        assertNull(result[0][4])
        assertEquals(row, result[0])
    }

    @Test
    fun inlineStringsGiveSameResult() {
        val row = listOf("a", "b", "c", null, null, "f")
        assertEquals(listOf(row), XlsxReader.readFirstSheet(xlsxOf(listOf(row), inline = true)))
    }

    @Test
    fun columnAAIsIndex26() {
        val xml = sheetXml("""<row r="1"><c r="AA1" t="inlineStr"><is><t>x</t></is></c></row>""")
        val result = XlsxReader.readFirstSheet(zipOf("xl/worksheets/sheet1.xml" to xml.toByteArray()))
        assertEquals(27, result[0].size)
        assertEquals("x", result[0][26])
        assertNull(result[0][25])
    }

    @Test
    fun richTextSharedStringsAreJoined() {
        val sst = """<?xml version="1.0"?><sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><si><r><t>Des</t></r><r><t>crição</t></r></si></sst>"""
        val xml = sheetXml("""<row r="1"><c r="A1" t="s"><v>0</v></c></row>""")
        val result = XlsxReader.readFirstSheet(
            zipOf(
                "xl/worksheets/sheet1.xml" to xml.toByteArray(),
                "xl/sharedStrings.xml" to sst.toByteArray(),
            ),
        )
        assertEquals(listOf(listOf<String?>("Descrição")), result)
    }

    @Test
    fun numbersBooleansAndFormulaStrings() {
        val xml = sheetXml(
            """<row r="1"><c r="A1"><v>12.5</v></c><c r="B1" t="b"><v>1</v></c><c r="C1" t="str"><v>txt</v></c></row>""",
        )
        val result = XlsxReader.readFirstSheet(zipOf("xl/worksheets/sheet1.xml" to xml.toByteArray()))
        assertEquals(listOf(listOf<String?>("12.5", "1", "txt")), result)
    }

    @Test
    fun emptyRowsAreIgnored() {
        val xml = sheetXml("""<row r="1"/><row r="2"><c r="A2"><v>1</v></c></row>""")
        val result = XlsxReader.readFirstSheet(zipOf("xl/worksheets/sheet1.xml" to xml.toByteArray()))
        assertEquals(listOf(listOf<String?>("1")), result)
    }

    @Test
    fun firstSheetComesFromWorkbookRels() {
        val wb = """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="S" sheetId="1" r:id="rId9"/></sheets></workbook>"""
        val rels = """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId9" Type="x" Target="worksheets/other.xml"/></Relationships>"""
        val xml = sheetXml("""<row r="1"><c r="A1"><v>7</v></c></row>""")
        val result = XlsxReader.readFirstSheet(
            zipOf(
                "xl/workbook.xml" to wb.toByteArray(),
                "xl/_rels/workbook.xml.rels" to rels.toByteArray(),
                "xl/worksheets/other.xml" to xml.toByteArray(),
            ),
        )
        assertEquals(listOf(listOf<String?>("7")), result)
    }

    @Test
    fun externalEntitiesAreNotResolved() {
        val xml = """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///C:/Windows/win.ini">]><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>&e;</t></is></c></row></sheetData></worksheet>"""
        assertFailsWith<XlsxException> {
            XlsxReader.readFirstSheet(zipOf("xl/worksheets/sheet1.xml" to xml.toByteArray()))
        }
    }

    @Test
    fun doctypeAfterCommentOrLowercaseIsRejected() {
        val xml = """<?xml version="1.0"?><!-- c --><!doctype x><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData/></worksheet>"""
        assertFailsWith<XlsxException> {
            XlsxReader.readFirstSheet(zipOf("xl/worksheets/sheet1.xml" to xml.toByteArray()))
        }
    }

    @Test
    fun worksWhenParserFeaturesAreUnsupported() {
        val throwing = object : javax.xml.parsers.SAXParserFactory() {
            private val delegate = javax.xml.parsers.SAXParserFactory.newInstance()
            override fun newSAXParser() = delegate.newSAXParser()
            override fun setFeature(name: String?, value: Boolean) {
                throw javax.xml.parsers.ParserConfigurationException("unsupported $name")
            }
            override fun getFeature(name: String?) = delegate.getFeature(name)
            override fun setNamespaceAware(awareness: Boolean) {
                delegate.isNamespaceAware = awareness
            }
        }
        val xml = sheetXml("""<row r="1"><c r="A1"><v>5</v></c></row>""")
        val handler = object : BoundedHandler() {
            var seen = false
            override fun startElement(uri: String?, local: String?, q: String?, a: org.xml.sax.Attributes) {
                if (q == "c") seen = true
            }
        }
        XlsxReader.parse(xml.toByteArray(), handler, throwing)
        assertEquals(true, handler.seen)
    }

    @Test
    fun billionLaughsFails() {
        val xml = """<?xml version="1.0"?><!DOCTYPE lolz [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;"><!ENTITY c "&b;&b;&b;&b;&b;&b;&b;&b;&b;&b;"><!ENTITY d "&c;&c;&c;&c;&c;&c;&c;&c;&c;&c;">]><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>&d;</t></is></c></row></sheetData></worksheet>"""
        assertFailsWith<XlsxException> {
            XlsxReader.readFirstSheet(zipOf("xl/worksheets/sheet1.xml" to xml.toByteArray()))
        }
    }

    @Test
    fun missingRefFallsBackToNextColumn() {
        val xml = sheetXml("""<row r="1"><c t="inlineStr"><is><t>a</t></is></c><c t="inlineStr"><is><t>b</t></is></c><c r="D1" t="inlineStr"><is><t>d</t></is></c><c t="inlineStr"><is><t>e</t></is></c></row>""")
        val result = XlsxReader.readFirstSheet(zipOf("xl/worksheets/sheet1.xml" to xml.toByteArray()))
        assertEquals(listOf(listOf<String?>("a", "b", null, "d", "e")), result)
    }

    @Test
    fun invalidCellRefsFail() {
        for (ref in listOf("1", "", "a1", "\$A1", "ZZZZZZZZ1", "XFE1", "A1B")) {
            val xml = sheetXml("""<row r="1"><c r="$ref"><v>1</v></c></row>""")
            assertFailsWith<XlsxException>("ref '$ref'") {
                XlsxReader.readFirstSheet(zipOf("xl/worksheets/sheet1.xml" to xml.toByteArray()))
            }
        }
    }

    @Test
    fun lastColumnXfdIsAccepted() {
        val xml = sheetXml("""<row r="1"><c r="XFD1"><v>1</v></c></row>""")
        val result = XlsxReader.readFirstSheet(zipOf("xl/worksheets/sheet1.xml" to xml.toByteArray()))
        assertEquals(16384, result[0].size)
        assertEquals("1", result[0][16383])
    }

    @Test
    fun truncatedZipFails() {
        val bytes = xlsxOf(listOf(listOf("a", "b")))
        assertFailsWith<XlsxException> { XlsxReader.readFirstSheet(bytes.copyOf(bytes.size / 2)) }
    }

    @Test
    fun corruptSheetXmlFails() {
        assertFailsWith<XlsxException> {
            XlsxReader.readFirstSheet(zipOf("xl/worksheets/sheet1.xml" to "<worksheet><sheetData><row>".toByteArray()))
        }
    }

    @Test
    fun relationshipTargetsAreNormalized() {
        val wb = """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="S" sheetId="1" r:id="rId1"/></sheets></workbook>"""
        val xml = sheetXml("""<row r="1"><c r="A1"><v>7</v></c></row>""").toByteArray()
        for (target in listOf("/xl/worksheets/s.xml", "./worksheets/s.xml", "../xl/worksheets/s.xml")) {
            val rels = """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="x" Target="$target"/></Relationships>"""
            val result = XlsxReader.readFirstSheet(
                zipOf(
                    "xl/workbook.xml" to wb.toByteArray(),
                    "xl/_rels/workbook.xml.rels" to rels.toByteArray(),
                    "xl/worksheets/s.xml" to xml,
                ),
            )
            assertEquals(listOf(listOf<String?>("7")), result, target)
        }
    }

    @Test
    fun notAZipFails() {
        assertFailsWith<XlsxException> { XlsxReader.readFirstSheet("olá".toByteArray()) }
    }

    @Test
    fun zipWithoutSheetFails() {
        assertFailsWith<XlsxException> { XlsxReader.readFirstSheet(zipOf("other.txt" to "x".toByteArray())) }
    }

    @Test
    fun oversizedZipFails() {
        val big = ByteArray(25 * 1024 * 1024)
        assertFailsWith<XlsxException> { XlsxReader.readFirstSheet(zipOf("xl/worksheets/sheet1.xml" to big)) }
    }
}
