package com.phoneuse.documents

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Real document writer for Markdown, HTML, minimal DOCX and simple text PDF. */
object DocumentGenerator {
    enum class Format(val extension: String) {
        MARKDOWN("md"), HTML("html"), DOCX("docx"), PDF("pdf"), XLSX("xlsx"), PPTX("pptx"), CSV("csv");

        companion object {
            fun parse(value: String): Format = entries.firstOrNull { it.name.equals(value, true) || it.extension.equals(value, true) }
                ?: throw IllegalArgumentException("format must be markdown, html, docx, pdf, xlsx, pptx, or csv")
        }
    }

    fun write(format: Format, title: String, content: String, output: File): File {
        require(title.isNotBlank()) { "title is required" }
        require(content.isNotBlank()) { "content is required" }
        output.parentFile?.mkdirs()
        when (format) {
            Format.MARKDOWN -> output.writeText(markdown(title, content), Charsets.UTF_8)
            Format.HTML -> output.writeText(html(title, content), Charsets.UTF_8)
            Format.DOCX -> writeDocx(output, title, content)
            Format.PDF -> writePdf(output, title, content)
            Format.XLSX -> writeXlsx(output, title, content)
            Format.PPTX -> writePptx(output, title, content)
            Format.CSV -> output.writeText(csv(content), Charsets.UTF_8)
        }
        return output
    }

    fun markdown(title: String, content: String): String =
        if (content.trimStart().startsWith("#")) content.trim() + "\n" else "# ${title.trim()}\n\n${content.trim()}\n"

    fun html(title: String, content: String): String {
        val body = content.trim().lines().joinToString("\n") { line ->
            when {
                line.startsWith("### ") -> "<h3>${esc(line.removePrefix("### "))}</h3>"
                line.startsWith("## ") -> "<h2>${esc(line.removePrefix("## "))}</h2>"
                line.startsWith("# ") -> "<h1>${esc(line.removePrefix("# "))}</h1>"
                line.isBlank() -> ""
                else -> "<p>${esc(line)}</p>"
            }
        }
        return """<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(title)}</title>
<style>body{font-family:sans-serif;max-width:820px;margin:32px auto;padding:0 16px;line-height:1.55}h1,h2,h3{line-height:1.25}</style></head>
<body><h1>${esc(title)}</h1>
$body
</body></html>
"""
    }

    fun writeDocx(output: File, title: String, content: String) {
        ZipOutputStream(output.outputStream().buffered()).use { zip ->
            fun entry(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
            entry("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            entry("word/document.xml", docxDocument(title, content))
        }
    }

    fun docxDocument(title: String, content: String): String {
        fun para(text: String, style: String? = null): String {
            val pPr = style?.let { "<w:pPr><w:pStyle w:val=\"$it\"/></w:pPr>" }.orEmpty()
            return "<w:p>$pPr<w:r><w:t xml:space=\"preserve\">${esc(text)}</w:t></w:r></w:p>"
        }
        val paragraphs = buildString {
            append(para(title, "Title"))
            content.trim().lines().forEach { line ->
                when {
                    line.startsWith("# ") -> append(para(line.removePrefix("# "), "Heading1"))
                    line.startsWith("## ") -> append(para(line.removePrefix("## "), "Heading2"))
                    else -> append(para(line))
                }
            }
        }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$paragraphs<w:sectPr/></w:body></w:document>"""
    }

    fun writePdf(output: File, title: String, content: String) {
        val doc = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f
            typeface = Typeface.DEFAULT
        }
        val titlePaint = Paint(paint).apply {
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        }
        val width = 595
        val height = 842
        val margin = 48f
        val lineHeight = 16
        val lines = ArrayList<String>()
        lines += title
        lines += ""
        content.trim().lines().forEach { raw ->
            if (raw.isBlank()) {
                lines += ""
            } else {
                var rest = raw.removePrefix("### ").removePrefix("## ").removePrefix("# ")
                while (rest.isNotEmpty()) {
                    val count = paint.breakText(rest, true, width - margin * 2, null)
                    if (count <= 0) break
                    lines += rest.take(count)
                    rest = rest.drop(count).trimStart()
                }
            }
        }
        var pageNo = 1
        var index = 0
        while (index < lines.size) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(width, height, pageNo).create())
            var y = 68f
            while (index < lines.size && y < height - margin) {
                val line = lines[index]
                page.canvas.drawText(line, margin, y, if (pageNo == 1 && index == 0) titlePaint else paint)
                y += if (pageNo == 1 && index == 0) 26 else lineHeight
                index++
            }
            doc.finishPage(page)
            pageNo++
        }
        output.outputStream().buffered().use { doc.writeTo(it) }
        doc.close()
    }

    fun csv(content: String): String = parseRows(content).joinToString("\n") { row ->
        row.joinToString(",") { cell ->
            val safe = if (csvFormulaLike(cell)) "'" + cell else cell
            if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
        }
    } + "\n"

    /** Spreadsheet formula injection guard: a leading apostrophe keeps external text as text in common readers. */
    private fun csvFormulaLike(cell: String): Boolean {
        val trimmed = cell.trim()
        // A plain negative number is safe to keep numeric; positive/formula-like prefixes remain neutralized.
        if (trimmed.matches(PLAIN_NUMBER)) return false
        val first = trimmed.firstOrNull() ?: return false
        return first == '=' || first == '+' || first == '-' || first == '@' || first == '\t'
    }

    private val PLAIN_NUMBER = Regex("""^-(?:\d+(?:\.\d+)?|\.\d+)$""")

    fun writeXlsx(output: File, title: String, content: String) {
        ZipOutputStream(output.outputStream().buffered()).use { zip ->
            fun entry(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>""")
            entry("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            entry("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${esc(title.take(31).ifBlank { "Sheet1" })}" sheetId="1" r:id="rId1"/></sheets></workbook>""")
            entry("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            entry("xl/styles.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="1"><font><sz val="11"/><name val="Calibri"/></font></fonts><fills count="1"><fill><patternFill patternType="none"/></fill></fills><borders count="1"><border/></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/></cellXfs></styleSheet>""")
            entry("xl/worksheets/sheet1.xml", xlsxSheet(content))
        }
    }

    fun xlsxSheet(content: String): String {
        val rows = parseRows(content)
        val xmlRows = rows.mapIndexed { r, row ->
            val cells = row.mapIndexed { c, value ->
                val ref = columnName(c) + (r + 1)
                "<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(value)}</t></is></c>"
            }.joinToString("")
            "<row r=\"${r + 1}\">$cells</row>"
        }.joinToString("")
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>$xmlRows</sheetData></worksheet>"""
    }

    fun writePptx(output: File, title: String, content: String) {
        ZipOutputStream(output.outputStream().buffered()).use { zip ->
            fun entry(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/><Override PartName="/ppt/slides/slide1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/><Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/><Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/><Override PartName="/ppt/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/></Types>""")
            entry("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/></Relationships>""")
            entry("ppt/presentation.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst><p:sldIdLst><p:sldId id="256" r:id="rId2"/></p:sldIdLst><p:sldSz cx="9144000" cy="5143500" type="screen16x9"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>""")
            entry("ppt/_rels/presentation.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide1.xml"/><Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="theme/theme1.xml"/></Relationships>""")
            entry("ppt/slides/slide1.xml", pptxSlide(title, content))
            entry("ppt/slides/_rels/slide1.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/></Relationships>""")
            entry("ppt/slideMasters/slideMaster1.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldMaster xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><p:cSld><p:bg><p:bgPr><a:solidFill xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:schemeClr val="bg1"/></a:solidFill></p:bgPr></p:bg><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld><p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/><p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst></p:sldMaster>""")
            entry("ppt/slideMasters/_rels/slideMaster1.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="../theme/theme1.xml"/></Relationships>""")
            entry("ppt/slideLayouts/slideLayout1.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldLayout xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="blank" preserve="1"><p:cSld name="Blank"><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld><p:clrMapOvr><a:overrideClrMapping xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/></p:clrMapOvr></p:sldLayout>""")
            entry("ppt/slideLayouts/_rels/slideLayout1.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/></Relationships>""")
            entry("ppt/theme/theme1.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="OpenPhoneUse"><a:themeElements><a:clrScheme name="Office"><a:dk1><a:sysClr val="windowText" lastClr="000000"/></a:dk1><a:lt1><a:sysClr val="window" lastClr="FFFFFF"/></a:lt1><a:dk2><a:srgbClr val="1F497D"/></a:dk2><a:lt2><a:srgbClr val="EEECE1"/></a:lt2><a:accent1><a:srgbClr val="4F81BD"/></a:accent1><a:accent2><a:srgbClr val="C0504D"/></a:accent2><a:accent3><a:srgbClr val="9BBB59"/></a:accent3><a:accent4><a:srgbClr val="8064A2"/></a:accent4><a:accent5><a:srgbClr val="4BACC6"/></a:accent5><a:accent6><a:srgbClr val="F79646"/></a:accent6><a:hlink><a:srgbClr val="0000FF"/></a:hlink><a:folHlink><a:srgbClr val="800080"/></a:folHlink></a:clrScheme><a:fontScheme name="Office"><a:majorFont><a:latin typeface="Calibri"/></a:majorFont><a:minorFont><a:latin typeface="Calibri"/></a:minorFont></a:fontScheme><a:fmtScheme name="Office"><a:fillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:fillStyleLst><a:lnStyleLst><a:ln w="9525"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln></a:lnStyleLst><a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst><a:bgFillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>""")
        }
    }

    fun pptxSlide(title: String, content: String): String {
        fun paragraph(text: String, size: Int, bold: Boolean = false): String =
            "<a:p><a:r><a:rPr lang=\"pt-BR\" sz=\"$size\"${if (bold) " b=\"1\"" else ""}/><a:t>${esc(text)}</a:t></a:r></a:p>"
        val body = content.trim().lines().filter { it.isNotBlank() }.take(24).joinToString("") { line ->
            paragraph(line.removePrefix("- ").removePrefix("## ").removePrefix("# "), 1800)
        }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/><p:sp><p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr><a:spLocks noGrp="1"/></p:cNvSpPr><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="457200" y="274320"/><a:ext cx="8229600" cy="731520"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr><p:txBody><a:bodyPr/><a:lstStyle/>${paragraph(title, 3600, true)}</p:txBody></p:sp><p:sp><p:nvSpPr><p:cNvPr id="3" name="Content"/><p:cNvSpPr><a:spLocks noGrp="1"/></p:cNvSpPr><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="457200" y="1188720"/><a:ext cx="8229600" cy="3429000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr><p:txBody><a:bodyPr wrap="square"/><a:lstStyle/>$body</p:txBody></p:sp></p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"""
    }

    fun parseRows(content: String): List<List<String>> = content.trim().lines().filter { it.isNotBlank() }.map { line ->
        val delimiter = when {
            line.contains('\t') -> '\t'
            line.contains('|') -> '|'
            else -> ','
        }
        parseDelimitedLine(line, delimiter)
    }

    private fun parseDelimitedLine(line: String, delimiter: Char): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && quoted && i + 1 < line.length && line[i + 1] == '"' -> {
                    cur.append('"'); i++
                }
                ch == '"' -> quoted = !quoted
                ch == delimiter && !quoted -> {
                    out += cur.toString().trim(); cur.clear()
                }
                else -> cur.append(ch)
            }
            i++
        }
        out += cur.toString().trim()
        return out
    }

    private fun columnName(index: Int): String {
        var n = index + 1
        var out = ""
        while (n > 0) {
            val rem = (n - 1) % 26
            out = ('A' + rem) + out
            n = (n - 1) / 26
        }
        return out
    }

    fun safeFileName(title: String): String = title.lowercase()
        .replace(Regex("""[^a-z0-9\p{IsLatin}]+"""), "-")
        .trim('-')
        .ifBlank { "document" }
        .take(60)

    private fun esc(text: String): String = buildString(text.length) {
        text.forEach { ch ->
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
}
