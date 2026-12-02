package pt.walintel.core.xlsx

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.StringReader
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.ParserConfigurationException
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

class XlsxException(message: String) : Exception(message)

object XlsxReader {
    private const val MAX_UNCOMPRESSED_BYTES = 20L * 1024 * 1024
    private const val MAX_COLUMNS = 16384
    private const val DEFAULT_SHEET = "xl/worksheets/sheet1.xml"

    fun readFirstSheet(bytes: ByteArray): List<List<String?>> {
        try {
            val entries = unzip(bytes)
            val sheetPath = firstSheetPath(entries)
            val sheet = entries[sheetPath] ?: throw XlsxException("Missing sheet: $sheetPath")
            val shared = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()
            return parseSheet(sheet, shared)
        } catch (e: XlsxException) {
            throw e
        } catch (e: RuntimeException) {
            throw XlsxException("Malformed .xlsx: ${e.javaClass.simpleName}")
        }
    }

    private fun normalizePath(path: String): String {
        val parts = ArrayList<String>()
        for (part in path.split('/')) {
            when (part) {
                "", "." -> {}
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                else -> parts.add(part)
            }
        }
        return parts.joinToString("/")
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val result = HashMap<String, ByteArray>()
        var total = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                val buffer = ByteArray(8192)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val out = ByteArrayOutputStream()
                    while (true) {
                        val n = zip.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_UNCOMPRESSED_BYTES) throw XlsxException("File too large")
                        out.write(buffer, 0, n)
                    }
                    if (!entry.isDirectory) result[entry.name] = out.toByteArray()
                }
            }
        } catch (e: ZipException) {
            throw XlsxException("Not an .xlsx file")
        } catch (e: IOException) {
            throw XlsxException("Not an .xlsx file")
        }
        if (result.isEmpty()) throw XlsxException("Not an .xlsx file")
        return result
    }

    private fun firstSheetPath(entries: Map<String, ByteArray>): String {
        val workbook = entries["xl/workbook.xml"]
        val rels = entries["xl/_rels/workbook.xml.rels"]
        if (workbook != null && rels != null) {
            val rid = parse(workbook, object : BoundedHandler() {
                var id: String? = null
                override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
                    if (id == null && name(local, q) == "sheet") id = a.getValue("r:id") ?: attr(a, "id")
                }
            }).id
            if (rid != null) {
                val target = parse(rels, object : BoundedHandler() {
                    var target: String? = null
                    override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
                        if (name(local, q) == "Relationship" && a.getValue("Id") == rid) target = a.getValue("Target")
                    }
                }).target
                if (target != null) {
                    return normalizePath(if (target.startsWith("/")) target else "xl/$target")
                }
            }
        }
        return DEFAULT_SHEET
    }

    private fun parseSharedStrings(data: ByteArray): List<String> {
        val handler = object : BoundedHandler() {
            val items = ArrayList<String>()
            val current = StringBuilder()
            var inT = false
            var inRPh = false
            override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
                when (name(local, q)) {
                    "si" -> current.setLength(0)
                    "rPh" -> inRPh = true
                    "t" -> inT = true
                }
            }
            override fun endElement(uri: String?, local: String?, q: String?) {
                when (name(local, q)) {
                    "si" -> items.add(current.toString())
                    "rPh" -> inRPh = false
                    "t" -> inT = false
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                charge(length)
                if (inT && !inRPh) current.append(ch, start, length)
            }
        }
        return parse(data, handler).items
    }

    private fun parseSheet(data: ByteArray, shared: List<String>): List<List<String?>> {
        val handler = object : BoundedHandler() {
            val rows = ArrayList<List<String?>>()
            var cells = ArrayList<String?>()
            var rowHasCells = false
            var col = 0
            var type: String? = null
            val text = StringBuilder()
            var inV = false
            var inT = false
            var autoCol = 0
            override fun startElement(uri: String?, local: String?, q: String?, a: Attributes) {
                when (name(local, q)) {
                    "row" -> { cells = ArrayList(); rowHasCells = false; autoCol = 0 }
                    "c" -> {
                        val ref = a.getValue("r")
                        col = if (ref != null) columnIndex(ref) else autoCol
                        autoCol = col + 1
                        type = a.getValue("t")
                        text.setLength(0)
                        // position 'col' reserved; value filled in endElement
                    }
                    "v" -> inV = true
                    "t" -> inT = true
                }
            }
            override fun endElement(uri: String?, local: String?, q: String?) {
                when (name(local, q)) {
                    "v" -> inV = false
                    "t" -> inT = false
                    "c" -> {
                        val raw = text.toString()
                        val value: String? = when (type) {
                            "s" -> raw.trim().toIntOrNull()?.let { shared.getOrNull(it) }
                            "inlineStr", "str", "b" -> if (type == "inlineStr" || raw.isNotEmpty()) raw else null
                            else -> raw.ifEmpty { null }
                        }
                        if (value != null) {
                            while (cells.size <= col) cells.add(null)
                            cells[col] = value
                            rowHasCells = true
                        }
                    }
                    "row" -> if (rowHasCells) rows.add(cells)
                }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                charge(length)
                if (inV || inT) text.append(ch, start, length)
            }
        }
        return parse(data, handler).rows
    }

    private val refPattern = Regex("[A-Z]+[0-9]*")

    private fun columnIndex(ref: String): Int {
        if (!refPattern.matches(ref)) throw SAXException("Invalid cell reference")
        var n = 0
        for (ch in ref) {
            if (ch !in 'A'..'Z') break
            n = n * 26 + (ch - 'A' + 1)
            if (n > MAX_COLUMNS) throw SAXException("Invalid cell reference")
        }
        return n - 1
    }

    private fun name(local: String?, q: String?): String =
        if (!local.isNullOrEmpty()) local else (q ?: "").substringAfter(':')

    private fun attr(a: Attributes, local: String): String? {
        for (i in 0 until a.length) {
            if (a.getLocalName(i) == local || a.getQName(i).substringAfter(':') == local) return a.getValue(i)
        }
        return null
    }

    internal fun <H : DefaultHandler> parse(data: ByteArray, handler: H, factory: SAXParserFactory = SAXParserFactory.newInstance()): H {
        rejectDoctype(data)
        try {
            configure(factory)
            val reader = factory.newSAXParser().xmlReader
            reader.contentHandler = handler
            reader.entityResolver = org.xml.sax.EntityResolver { _, _ -> InputSource(StringReader("")) }
            reader.parse(InputSource(ByteArrayInputStream(data)))
        } catch (e: ParserConfigurationException) {
            throw XlsxException("XML parser cannot be configured safely")
        } catch (e: SAXException) {
            throw XlsxException("Invalid XML")
        } catch (e: IOException) {
            throw XlsxException("Invalid XML")
        }
        return handler
    }

    /**
     * Best-effort hardening: unsupported features (e.g. on Android's Expat) are ignored; DOCTYPEs
     * are rejected up front.
     */
    internal fun configure(factory: SAXParserFactory) {
        try {
            factory.isNamespaceAware = true
        } catch (_: Exception) {
        }
        trySet(factory, XMLConstants.FEATURE_SECURE_PROCESSING, true)
        trySet(factory, "http://apache.org/xml/features/disallow-doctype-decl", true)
        trySet(factory, "http://xml.org/sax/features/external-general-entities", false)
        trySet(factory, "http://xml.org/sax/features/external-parameter-entities", false)
        trySet(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
    }

    /** Scans the prolog (up to the root element) and rejects any DOCTYPE; platform independent. */
    private fun rejectDoctype(data: ByteArray) {
        if (data.size >= 2) {
            val b0 = data[0].toInt() and 0xFF
            val b1 = data[1].toInt() and 0xFF
            if ((b0 == 0xFE && b1 == 0xFF) || (b0 == 0xFF && b1 == 0xFE)) throw XlsxException("Unsupported XML encoding")
        }
        var i = 0
        val n = data.size
        fun startsWith(at: Int, s: String): Boolean {
            if (at + s.length > n) return false
            for (k in s.indices) if (data[at + k].toInt().toChar() != s[k]) return false
            return true
        }
        while (i < n) {
            if (data[i] != '<'.code.toByte()) { i++; continue }
            when {
                startsWith(i, "<?") -> {
                    val end = indexOf(data, "?>", i + 2)
                    if (end < 0) return
                    i = end + 2
                }
                startsWith(i, "<!--") -> {
                    val end = indexOf(data, "-->", i + 4)
                    if (end < 0) return
                    i = end + 3
                }
                startsWith(i, "<!") -> throw XlsxException("DOCTYPE not allowed")
                else -> return // root element reached
            }
        }
    }

    private fun indexOf(data: ByteArray, s: String, from: Int): Int {
        var i = from
        while (i + s.length <= data.size) {
            var ok = true
            for (k in s.indices) if (data[i + k].toInt().toChar() != s[k]) { ok = false; break }
            if (ok) return i
            i++
        }
        return -1
    }

    private fun trySet(factory: SAXParserFactory, feature: String, value: Boolean) {
        try {
            factory.setFeature(feature, value)
        } catch (_: Exception) {
            // Feature unsupported by this parser (e.g. on Android): the entity resolver still blocks loading.
        }
    }
}

private const val MAX_TOTAL_CHARS = 20_000_000L

/** Handler base that caps the total characters delivered by the parser (defence in depth). */
internal abstract class BoundedHandler : DefaultHandler() {
    private var total = 0L

    protected fun charge(n: Int) {
        total += n
        if (total > MAX_TOTAL_CHARS) throw SAXException("XML text too large")
    }
}
