package pt.walintel.core.testing

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds a minimal valid .xlsx. `null` cells are omitted (like the bank's file does).
 * With [inline] true, strings are written as inline strings instead of shared strings.
 */
fun xlsxOf(rows: List<List<String?>>, inline: Boolean = false): ByteArray {
    val shared = ArrayList<String>()
    val sheet = StringBuilder()
    sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
    rows.forEachIndexed { r, row ->
        sheet.append("""<row r="${r + 1}">""")
        row.forEachIndexed { c, value ->
            if (value == null) return@forEachIndexed
            val ref = columnName(c) + (r + 1)
            if (inline) {
                sheet.append("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">${escape(value)}</t></is></c>""")
            } else {
                sheet.append("""<c r="$ref" t="s"><v>${shared.size}</v></c>""")
                shared.add(value)
            }
        }
        sheet.append("</row>")
    }
    sheet.append("</sheetData></worksheet>")

    val sst = StringBuilder()
    sst.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    sst.append("""<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="${shared.size}" uniqueCount="${shared.size}">""")
    shared.forEach { sst.append("""<si><t xml:space="preserve">${escape(it)}</t></si>""") }
    sst.append("</sst>")

    val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/></Types>"""
    val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""
    val workbook = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets></workbook>"""
    val workbookRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/></Relationships>"""

    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        fun put(name: String, content: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        put("[Content_Types].xml", contentTypes)
        put("_rels/.rels", rootRels)
        put("xl/workbook.xml", workbook)
        put("xl/_rels/workbook.xml.rels", workbookRels)
        put("xl/worksheets/sheet1.xml", sheet.toString())
        if (!inline) put("xl/sharedStrings.xml", sst.toString())
    }
    return out.toByteArray()
}

private fun columnName(index: Int): String {
    var n = index
    val sb = StringBuilder()
    do {
        sb.append('A' + n % 26)
        n = n / 26 - 1
    } while (n >= 0)
    return sb.reverse().toString()
}

private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
