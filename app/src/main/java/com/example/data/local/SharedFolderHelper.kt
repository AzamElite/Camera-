package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import com.example.data.model.SharedFolderPhotoItem
import java.io.ByteArrayOutputStream

/**
 * Zero-storage-permission helper that operates exclusively on a single folder explicitly granted
 * once by the Host via Android Storage Access Framework (ACTION_OPEN_DOCUMENT_TREE) with
 * takePersistableUriPermission.
 */
object SharedFolderHelper {

    fun resolveFolderDisplayName(context: Context, treeUri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        val label = docId?.substringAfterLast(":")?.substringAfterLast("/")?.takeIf { it.isNotBlank() }
        if (label != null) return label
        return runCatching {
            val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId ?: return@runCatching null)
            context.contentResolver.query(
                childUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Shared Folder"
    }

    fun listImagesInTree(context: Context, treeUriString: String, maxItems: Int = 200): List<SharedFolderPhotoItem> {
        if (treeUriString.isBlank()) return emptyList()
        return runCatching {
            val treeUri = Uri.parse(treeUriString)
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )
            val results = mutableListOf<SharedFolderPhotoItem>()
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                while (cursor.moveToNext() && results.size < maxItems) {
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    if (mime.startsWith("image/", ignoreCase = true)) {
                        val docId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else ""
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else "Photo"
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        if (docId.isNotBlank()) {
                            results.add(SharedFolderPhotoItem(docId = docId, displayName = name, sizeBytes = size))
                        }
                    }
                }
            }
            results.sortedByDescending { it.displayName }
        }.getOrDefault(emptyList())
    }

    fun readImageAsJpeg(
        context: Context,
        treeUriString: String,
        docId: String,
        maxDimension: Int = 1280,
        quality: Int = 82
    ): ByteArray? {
        if (treeUriString.isBlank() || docId.isBlank()) return null
        return runCatching {
            val treeUri = Uri.parse(treeUriString)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(docUri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = context.contentResolver.openInputStream(docUri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bmp.recycle()
            out.toByteArray()
        }.getOrNull()
    }
}
