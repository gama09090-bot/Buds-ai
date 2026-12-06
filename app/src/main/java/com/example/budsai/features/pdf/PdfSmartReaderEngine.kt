package com.example.budsai.features.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.budsai.data.database.PdfDocumentEntity
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PdfPageContent(
    val uriString: String,
    val fileName: String,
    val pageIndex: Int,
    val totalPages: Int,
    val renderedBitmap: Bitmap?,
    val extractedText: String,
    val isScannedImagePage: Boolean,
    val errorMessage: String? = null
)

class PdfSmartReaderEngine(context: Context) {
    private val appContext = context.applicationContext

    @Volatile
    private var pdfBoxInitialized = false

    private fun ensurePdfBoxReady() {
        if (!pdfBoxInitialized) {
            synchronized(this) {
                if (!pdfBoxInitialized) {
                    runCatching { PDFBoxResourceLoader.init(appContext) }
                    pdfBoxInitialized = true
                }
            }
        }
    }

    fun takePersistentPermission(uri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
    }

    /**
     * Scans a SAF-granted folder (and 1 nested level) for local PDF files without broad storage permissions.
     */
    suspend fun indexFolder(treeUri: Uri): List<PdfDocumentEntity> = withContext(Dispatchers.IO) {
        takePersistentPermission(treeUri)
        val rootDoc = DocumentFile.fromTreeUri(appContext, treeUri) ?: return@withContext emptyList()
        val folderName = rootDoc.name ?: "Selected Folder"
        val results = mutableListOf<PdfDocumentEntity>()

        fun scanDir(dir: DocumentFile, depth: Int, currentFolder: String) {
            if (depth > 2) return
            dir.listFiles().forEach { child ->
                if (child.isDirectory) {
                    scanDir(child, depth + 1, child.name ?: currentFolder)
                } else {
                    val name = child.name.orEmpty()
                    val mime = child.type.orEmpty()
                    if (name.endsWith(".pdf", ignoreCase = true) || mime == "application/pdf") {
                        results += PdfDocumentEntity(
                            uriString = child.uri.toString(),
                            fileName = name.ifBlank { "Document.pdf" },
                            normalizedName = name.lowercase().removeSuffix(".pdf").trim(),
                            folderName = currentFolder,
                            sizeBytes = child.length().coerceAtLeast(0L),
                            lastModified = child.lastModified()
                        )
                    }
                }
            }
        }

        scanDir(rootDoc, 0, folderName)
        results.distinctBy { it.uriString }
    }

    suspend fun inspectSinglePdf(uri: Uri): PdfDocumentEntity? = withContext(Dispatchers.IO) {
        takePersistentPermission(uri)
        var displayName = "Document.pdf"
        var sizeBytes = 0L
        runCatching {
            appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        }
        PdfDocumentEntity(
            uriString = uri.toString(),
            fileName = displayName,
            normalizedName = displayName.lowercase().removeSuffix(".pdf").trim(),
            folderName = "Imported File",
            sizeBytes = sizeBytes,
            lastModified = System.currentTimeMillis()
        )
    }

    fun findBestMatchingPdf(query: String, library: List<PdfDocumentEntity>): PdfDocumentEntity? =
        matchPdf(query, library)

    companion object {
        fun matchPdf(query: String, library: List<PdfDocumentEntity>): PdfDocumentEntity? {
            val clean = query.trim().lowercase().removeSuffix(".pdf").trim()
            if (clean.isEmpty()) return library.firstOrNull()
            return library.firstOrNull { it.normalizedName == clean }
                ?: library.firstOrNull { it.normalizedName.startsWith(clean) }
                ?: library.firstOrNull { it.normalizedName.contains(clean) }
                ?: library.firstOrNull { doc ->
                    clean.split(" ").filter { it.length > 2 }.any { token -> doc.normalizedName.contains(token) }
                }
        }
    }

    /**
     * Renders the requested 0-based page using Android PdfRenderer and extracts embedded text
     * strictly locally via Apache PDFBox-Android (never uploads anything to the internet).
     */
    suspend fun loadPage(
        uriString: String,
        fileName: String,
        requestedPageIndex: Int
    ): PdfPageContent = withContext(Dispatchers.IO) {
        ensurePdfBoxReady()
        val uri = Uri.parse(uriString)
        var bitmap: Bitmap? = null
        var totalPages = 0
        var clampedPage = requestedPageIndex.coerceAtLeast(0)

        // 1. Render page visually with native PdfRenderer (capped bitmap width for 2GB-4GB RAM safety)
        val renderResult = runCatching {
            appContext.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    totalPages = renderer.pageCount
                    if (totalPages <= 0) return@use
                    clampedPage = requestedPageIndex.coerceIn(0, totalPages - 1)
                    renderer.openPage(clampedPage).use { page ->
                        val maxWidth = 960
                        val scale = if (page.width > 0) (maxWidth.toFloat() / page.width.toFloat()).coerceIn(0.5f, 2.0f) else 1f
                        val bmpWidth = (page.width * scale).toInt().coerceIn(240, 1080)
                        val bmpHeight = (page.height * scale).toInt().coerceIn(240, 1600)
                        val rendered = Bitmap.createBitmap(bmpWidth, bmpHeight, Bitmap.Config.ARGB_8888)
                        rendered.eraseColor(Color.WHITE)
                        page.render(rendered, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap = rendered
                    }
                }
            }
        }

        if (renderResult.isFailure) {
            return@withContext PdfPageContent(
                uriString = uriString,
                fileName = fileName,
                pageIndex = 0,
                totalPages = 0,
                renderedBitmap = null,
                extractedText = "",
                isScannedImagePage = false,
                errorMessage = "Could not open PDF (${renderResult.exceptionOrNull()?.localizedMessage ?: "Permission expired — re-select folder"})."
            )
        }

        if (totalPages == 0) {
            return@withContext PdfPageContent(
                uriString = uriString,
                fileName = fileName,
                pageIndex = 0,
                totalPages = 0,
                renderedBitmap = null,
                extractedText = "",
                isScannedImagePage = false,
                errorMessage = "This PDF contains zero readable pages."
            )
        }

        // 2. Extract embedded text locally for ONLY this single page via PDFBox-Android
        val extractedText = runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                PDDocument.load(stream).use { document ->
                    val stripper = PDFTextStripper().apply {
                        startPage = clampedPage + 1
                        endPage = clampedPage + 1
                    }
                    stripper.getText(document).trim()
                }
            }.orEmpty()
        }.getOrDefault("")

        val cleanedText = extractedText
            .replace(Regex("[\\r\\n]{3,}"), "\n\n")
            .trim()
        val alphaNumCount = cleanedText.count { it.isLetterOrDigit() }
        val isScanned = alphaNumCount < 12

        PdfPageContent(
            uriString = uriString,
            fileName = fileName,
            pageIndex = clampedPage,
            totalPages = totalPages,
            renderedBitmap = bitmap,
            extractedText = cleanedText,
            isScannedImagePage = isScanned,
            errorMessage = null
        )
    }
}
