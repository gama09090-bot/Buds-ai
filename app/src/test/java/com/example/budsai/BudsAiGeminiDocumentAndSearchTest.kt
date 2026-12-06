package com.example.budsai

import com.example.budsai.core.ai.OfficeDocumentExtractor
import com.example.budsai.core.ai.SmartSearchCandidate
import com.example.budsai.core.ai.SupportedDocFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BudsAiGeminiDocumentAndSearchTest {

    @Test
    fun detectsPdfWordExcelPowerPointAndTextFormats() {
        assertEquals(
            SupportedDocFormat.PDF,
            OfficeDocumentExtractor.detectFormat("report.pdf", "application/pdf")
        )
        assertEquals(
            SupportedDocFormat.DOCX,
            OfficeDocumentExtractor.detectFormat(
                "proposal.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            )
        )
        assertEquals(
            SupportedDocFormat.XLSX,
            OfficeDocumentExtractor.detectFormat(
                "budget.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            )
        )
        assertEquals(
            SupportedDocFormat.PPTX,
            OfficeDocumentExtractor.detectFormat(
                "pitch.pptx",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            )
        )
        assertEquals(
            SupportedDocFormat.TEXT,
            OfficeDocumentExtractor.detectFormat("notes.csv", "text/csv")
        )
        assertNull(
            OfficeDocumentExtractor.detectFormat("archive.bin", "application/octet-stream")
        )
    }

    @Test
    fun extractsParagraphsFromDocxArchive() {
        val docxBytes = buildZipBytes(
            mapOf(
                "word/document.xml" to """
                    <w:document>
                      <w:body>
                        <w:p><w:r><w:t>BUDS AI Quarterly Plan</w:t></w:r></w:p>
                        <w:p><w:r><w:t>Budget &amp; Goals: 12000 USD</w:t></w:r></w:p>
                      </w:body>
                    </w:document>
                """.trimIndent()
            )
        )
        val extracted = OfficeDocumentExtractor.extractText(SupportedDocFormat.DOCX, docxBytes)
        assertTrue(extracted.contains("BUDS AI Quarterly Plan"))
        assertTrue(extracted.contains("Budget & Goals: 12000 USD"))
    }

    @Test
    fun extractsSharedStringsAndRowsFromXlsxArchive() {
        val xlsxBytes = buildZipBytes(
            mapOf(
                "xl/sharedStrings.xml" to """
                    <sst>
                      <si><t>Item</t></si>
                      <si><t>Cost</t></si>
                      <si><t>Earbuds Pro</t></si>
                    </sst>
                """.trimIndent(),
                "xl/worksheets/sheet1.xml" to """
                    <worksheet><sheetData>
                      <row r="1">
                        <c r="A1" t="s"><v>0</v></c>
                        <c r="B1" t="s"><v>1</v></c>
                      </row>
                      <row r="2">
                        <c r="A2" t="s"><v>2</v></c>
                        <c r="B2"><v>4999</v></c>
                      </row>
                    </sheetData></worksheet>
                """.trimIndent()
            )
        )
        val extracted = OfficeDocumentExtractor.extractText(SupportedDocFormat.XLSX, xlsxBytes)
        assertTrue(extracted.contains("Item | Cost"))
        assertTrue(extracted.contains("Earbuds Pro | 4999"))
    }

    @Test
    fun extractsOrderedSlidesFromPptxArchive() {
        val pptxBytes = buildZipBytes(
            mapOf(
                "ppt/slides/slide2.xml" to "<p:sld><a:t>Roadmap Slide Two</a:t></p:sld>",
                "ppt/slides/slide1.xml" to "<p:sld><a:t>Cover Slide One</a:t></p:sld>"
            )
        )
        val extracted = OfficeDocumentExtractor.extractText(SupportedDocFormat.PPTX, pptxBytes)
        val slide1Idx = extracted.indexOf("Cover Slide One")
        val slide2Idx = extracted.indexOf("Roadmap Slide Two")
        assertTrue(slide1Idx >= 0 && slide2Idx > slide1Idx)
    }

    @Test
    fun parsesSmartSearchJsonAndSortsByDescendingSimilarity() {
        val candidates = listOf(
            SmartSearchCandidate("app_com.whatsapp", "WhatsApp", "APP", "Messaging app", "com.whatsapp"),
            SmartSearchCandidate("app_com.spotify.music", "Spotify", "APP", "Music streaming", "com.spotify.music")
        )
        val json = """
            {
              "querySummary": "Looking for music playback apps.",
              "matches": [
                {
                  "itemId": "app_com.whatsapp",
                  "title": "WhatsApp",
                  "category": "APP",
                  "similarityScore": 0.32,
                  "matchReason": "Can share audio clips.",
                  "suggestedAction": "Open App"
                },
                {
                  "itemId": "app_com.spotify.music",
                  "title": "Spotify",
                  "category": "APP",
                  "similarityScore": 0.96,
                  "matchReason": "Primary music streaming app.",
                  "suggestedAction": "Open Spotify"
                }
              ]
            }
        """.trimIndent()

        val result = OfficeDocumentExtractor.parseSmartSearchJson(json, candidates)
        assertEquals("Looking for music playback apps.", result.querySummary)
        assertEquals(2, result.matches.size)
        assertEquals("Spotify", result.matches.first().title)
        assertEquals("com.spotify.music", result.matches.first().actionTarget)
        assertEquals(0.96, result.matches.first().similarityScore, 0.001)
    }

    @Test
    fun parsesStructuredDocumentAnalysisJson() {
        val json = """
            {
              "documentTitle": "Q4 Launch Brief",
              "summary": "Outlines earbuds launch schedule and revenue goals.",
              "keyPoints": ["Launch on Nov 12", "Target 50k units"],
              "extractedFields": [
                {"label": "Launch Date", "value": "Nov 12"},
                {"label": "Target Units", "value": "50,000"}
              ],
              "actionItems": ["Finalize QA sign-off"],
              "suggestedQuestions": ["What is the marketing budget?"]
            }
        """.trimIndent()

        val analysis = OfficeDocumentExtractor.parseDocumentAnalysisJson(json, "fallback.pdf")
        assertEquals("Q4 Launch Brief", analysis.documentTitle)
        assertEquals(2, analysis.keyPoints.size)
        assertEquals(2, analysis.extractedFields.size)
        assertEquals("Launch Date", analysis.extractedFields[0].label)
        assertEquals("Nov 12", analysis.extractedFields[0].value)
        assertEquals(1, analysis.actionItems.size)
        assertEquals(1, analysis.suggestedQuestions.size)
    }

    private fun buildZipBytes(entries: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
