package io.legado.app.utils

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import splitties.init.appCtx
import java.io.File
import java.text.Collator
import java.util.Locale

data class FileDoc(val uri: Uri, val name: String, val isDir: Boolean, val size: Long, val lastModified: Long) {
    companion object {
        fun fromFile(file: File) = FileDoc(Uri.fromFile(file), file.name, file.isDirectory, file.length(), file.lastModified())
        fun fromDocumentFile(file: DocumentFile) = FileDoc(file.uri, file.name.orEmpty(), file.isDirectory, file.length(), file.lastModified())
        fun fromUri(uri: Uri): FileDoc = if (uri.scheme == "file") fromFile(File(requireNotNull(uri.path)))
        else DocumentFile.fromSingleUri(appCtx, uri)?.let(::fromDocumentFile)
            ?: FileDoc(uri, uri.lastPathSegment.orEmpty(), false, 0, 0)
    }
}

fun FileDoc.openInputStream() = uri.inputStream(appCtx)
fun File.listFileDocs(predicate: (FileDoc) -> Boolean) = listFiles().orEmpty().map(FileDoc::fromFile).filter(predicate)
fun String.cnCompare(other: String): Int = Collator.getInstance(Locale.SIMPLIFIED_CHINESE).compare(this, other)

fun treeChildren(context: Context, tree: Uri, id: String): List<FileDoc> {
    val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED)
    return context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)
        ?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(FileDoc(DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)),
                        cursor.getString(1).orEmpty(), cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                        cursor.getLong(3), cursor.getLong(4)))
                }
            }
        }.orEmpty()
}
