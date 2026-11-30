package com.phoneuse.documents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipInputStream

class DocumentGeneratorTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun markdownAddsTitleAndHtmlEscapesContent() {
        val md = DocumentGenerator.markdown("Relatório", "Achados <reais>")
        assertTrue(md.startsWith("# Relatório"))
        val html = DocumentGenerator.html("T & C", "# Achados\nTexto <seguro>")
        assertTrue(html.contains("T &amp; C"))
        assertTrue(html.contains("Texto &lt;seguro&gt;"))
    }

    @Test fun docxIsValidZipPackageWithEscapedText() {
        val out = File(tmp.root, "report.docx")
        DocumentGenerator.write(DocumentGenerator.Format.DOCX, "Relatório", "# Título\nConteúdo <real>", out)
        val names = mutableListOf<String>()
        var documentXml = ""
        ZipInputStream(out.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                names += e.name
                if (e.name == "word/document.xml") documentXml = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertTrue("[Content_Types].xml" in names)
        assertTrue("_rels/.rels" in names)
        assertTrue("word/document.xml" in names)
        assertTrue(documentXml.contains("Conteúdo &lt;real&gt;"))
    }

    @Test fun filenamesAreSafeAndFormatParsingIsCaseInsensitive() {
        assertEquals(DocumentGenerator.Format.PDF, DocumentGenerator.Format.parse("pdf"))
        assertTrue(DocumentGenerator.safeFileName("../Relatório Final!").endsWith("relatório-final"))
    }
    @Test fun xlsxPptxAndCsvAreRealUsableOfficeArtifacts() {
        val rows = DocumentGenerator.parseRows("Name,Value\nAlpha,42")
        assertEquals(listOf("Name", "Value"), rows[0])
        assertTrue(DocumentGenerator.csv("a,b\n\"x,y\",2").contains("\"x,y\""))
        assertTrue(DocumentGenerator.csv("=cmd()\n+1\n-normal\n@sum").lineSequence().take(4).all { it.startsWith("\'") })
        assertTrue(DocumentGenerator.csv("-12.50").startsWith("-12.50"))
        assertTrue(DocumentGenerator.csv("-1+cmd()").startsWith("\'-1+cmd()"))

        val xlsx = File(tmp.root, "sheet.xlsx")
        DocumentGenerator.write(DocumentGenerator.Format.XLSX, "Plan", "Name,Value\nAlpha,42", xlsx)
        val xlsxNames = zipNames(xlsx)
        assertTrue("xl/workbook.xml" in xlsxNames)
        assertTrue("xl/worksheets/sheet1.xml" in xlsxNames)
        assertTrue(zipText(xlsx, "xl/worksheets/sheet1.xml").contains("Alpha"))

        val pptx = File(tmp.root, "slides.pptx")
        DocumentGenerator.write(DocumentGenerator.Format.PPTX, "Roadmap", "- implement\n- validate", pptx)
        val pptxNames = zipNames(pptx)
        assertTrue("ppt/presentation.xml" in pptxNames)
        assertTrue("ppt/slides/slide1.xml" in pptxNames)
        assertTrue(zipText(pptx, "ppt/slides/slide1.xml").contains("Roadmap"))
    }

    private fun zipNames(file: File): List<String> {
        val names = mutableListOf<String>()
        ZipInputStream(file.inputStream()).use { zip ->
            while (true) names += (zip.nextEntry ?: break).name
        }
        return names
    }

    private fun zipText(file: File, wanted: String): String {
        ZipInputStream(file.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == wanted) return zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        error("missing zip entry $wanted")
    }

}
