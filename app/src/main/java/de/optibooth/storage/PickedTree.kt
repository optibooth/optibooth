package de.optibooth.storage

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.IOException

/** The folder the operator picked in Android's file picker, which grants access to the files of an earlier installation. */
internal class PickedTree(private val context: Context, private val tree: Uri) {

    private val rootId = DocumentsContract.getTreeDocumentId(tree)

    /** Only a folder of the booth: the camera folder of a phone has photos with names like ours. */
    val isBoothFolder: Boolean
        get() = rootId.substringAfterLast('/').substringAfterLast(':').startsWith(FOLDER, ignoreCase = true)

    fun files(): List<PickedFile> = list(rootId, FOLDER, depth = 0)

    private fun list(folderId: String, folder: String, depth: Int): List<PickedFile> {
        val result = mutableListOf<PickedFile>()
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId), columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val name = c.getString(1) ?: continue
                if (c.getString(2) == Document.MIME_TYPE_DIR) {
                    if (depth < MAX_DEPTH) result += list(id, name, depth + 1)
                } else {
                    result += picked(id, name, folder, c.getLong(3), c.getLong(4))
                }
            }
        }
        return result
    }

    private fun picked(id: String, name: String, folder: String, size: Long, lastModified: Long): PickedFile {
        val uri = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        val path = if (tree.authority == EXTERNAL_STORAGE && id.startsWith(PRIMARY)) {
            File(Environment.getExternalStorageDirectory(), id.removePrefix(PRIMARY))
        } else {
            null
        }
        return PickedFile(
            name = name, folder = folder, size = size, lastModified = lastModified, path = path,
            open = { context.contentResolver.openInputStream(uri) ?: throw IOException("cannot open $name") },
            delete = if (path != null) ({ DocumentsContract.deleteDocument(context.contentResolver, uri) }) else null
        )
    }

    companion object {
        const val FOLDER = "Optibooth"
        private const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
        private const val PRIMARY = "primary:"
        private const val MAX_DEPTH = 1

        /** Where the picker opens. */
        fun startFolder(): Uri = DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE, "$PRIMARY${Environment.DIRECTORY_DOCUMENTS}/$FOLDER")
    }
}
