package com.homestatic.server.provider

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import com.homestatic.server.R
import java.io.File
import java.io.FileNotFoundException

class WorkspaceDocumentsProvider : DocumentsProvider() {

    companion object {
        private const val ROOT_ID = "statichost_workspace"
        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_MIME_TYPES,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
            Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY,
            Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_AVAILABLE_BYTES
        )
        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SIZE
        )
    }

    private fun workspaceRoot(): File {
        val ctx = context ?: throw FileNotFoundException("Context unavailable")
        return File(ctx.filesDir, "workspaces").apply {
            if (!exists()) mkdirs()
        }
    }

    private fun fileForDocId(documentId: String): File {
        val root = workspaceRoot()
        if (documentId == ROOT_ID) return root
        val rel = documentId.removePrefix("$ROOT_ID/").trimStart('/')
        val target = File(root, rel).canonicalFile
        val canonicalRoot = root.canonicalFile
        if (target != canonicalRoot && !target.path.startsWith(canonicalRoot.path + File.separator)) {
            throw FileNotFoundException("Invalid path: $documentId")
        }
        return target
    }

    private fun docIdForFile(file: File): String {
        val root = workspaceRoot().canonicalFile
        val target = file.canonicalFile
        if (target == root) return ROOT_ID
        val rel = target.path.removePrefix(root.path).trimStart(File.separatorChar)
        return "$ROOT_ID/$rel"
    }

    override fun onCreate(): Boolean {
        return try {
            workspaceRoot()
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        val rootDir = workspaceRoot()
        result.newRow().apply {
            add(Root.COLUMN_ROOT_ID, ROOT_ID)
            add(Root.COLUMN_SUMMARY, "Espaço privado do StaticHost")
            add(
                Root.COLUMN_FLAGS,
                Root.FLAG_SUPPORTS_CREATE or
                    Root.FLAG_LOCAL_ONLY or
                    Root.FLAG_SUPPORTS_IS_CHILD
            )
            add(Root.COLUMN_TITLE, context?.getString(R.string.app_name) ?: "StaticHost")
            add(Root.COLUMN_DOCUMENT_ID, ROOT_ID)
            add(Root.COLUMN_MIME_TYPES, "*/*")
            add(Root.COLUMN_AVAILABLE_BYTES, rootDir.usableSpace)
            add(Root.COLUMN_ICON, android.R.mipmap.sym_def_app_icon)
        }
        return result
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        includeFile(result, documentId, fileForDocId(documentId))
        return result
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val parent = fileForDocId(parentDocumentId)
        val children = parent.listFiles()?.sortedWith(
            compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }
        ).orEmpty()
        for (child in children) {
            includeFile(result, docIdForFile(child), child)
        }
        return result
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        return try {
            val parent = fileForDocId(parentDocumentId).canonicalFile
            val child = fileForDocId(documentId).canonicalFile
            child == parent || child.path.startsWith(parent.path + File.separator)
        } catch (_: Exception) {
            false
        }
    }

    override fun createDocument(
        parentDocumentId: String,
        mimeType: String,
        displayName: String
    ): String {
        val parent = fileForDocId(parentDocumentId)
        if (!parent.isDirectory) throw FileNotFoundException("Parent is not a directory")
        var target = File(parent, displayName)
        var counter = 1
        while (target.exists()) {
            val base = displayName.substringBeforeLast('.')
            val ext = displayName.substringAfterLast('.', "")
            val candidate = if (ext.isNotEmpty() && displayName.contains('.')) {
                "$base ($counter).$ext"
            } else {
                "$displayName ($counter)"
            }
            target = File(parent, candidate)
            counter++
        }
        val ok = if (mimeType == Document.MIME_TYPE_DIR) {
            target.mkdirs()
        } else {
            target.createNewFile()
        }
        if (!ok) throw FileNotFoundException("Failed to create $displayName")
        return docIdForFile(target)
    }

    override fun deleteDocument(documentId: String) {
        val target = fileForDocId(documentId)
        if (target == workspaceRoot()) throw FileNotFoundException("Cannot delete root")
        if (!target.deleteRecursively()) {
            throw FileNotFoundException("Failed to delete $documentId")
        }
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val target = fileForDocId(documentId)
        val parent = target.parentFile ?: throw FileNotFoundException("No parent")
        val dest = File(parent, displayName)
        if (!target.renameTo(dest)) {
            throw FileNotFoundException("Failed to rename $documentId")
        }
        return docIdForFile(dest)
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        val file = fileForDocId(documentId)
        val accessMode = ParcelFileDescriptor.parseMode(mode)
        return ParcelFileDescriptor.open(file, accessMode)
    }

    private fun includeFile(result: MatrixCursor, docId: String, file: File) {
        val isDir = file.isDirectory
        val mime = if (isDir) {
            Document.MIME_TYPE_DIR
        } else {
            val ext = file.extension.lowercase()
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }

        var flags = Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
        if (isDir) {
            flags = flags or Document.FLAG_DIR_SUPPORTS_CREATE
        } else {
            flags = flags or Document.FLAG_SUPPORTS_WRITE
        }

        result.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, docId)
            add(Document.COLUMN_DISPLAY_NAME, if (docId == ROOT_ID) "StaticHost" else file.name)
            add(Document.COLUMN_SIZE, if (isDir) 0L else file.length())
            add(Document.COLUMN_MIME_TYPE, mime)
            add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            add(Document.COLUMN_FLAGS, flags)
        }
    }
}
