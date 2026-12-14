package ai.driveguard

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract as Documents
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

internal class BackupFolder(private val resolver: ContentResolver, private val tree: Uri) : LocalBackup.Target {
    private val parentId = Documents.getTreeDocumentId(tree)
    private val parent = Documents.buildDocumentUriUsingTree(tree, parentId)
    private val documents = mutableMapOf<String, Uri>()

    override fun names(): Set<String> {
        val children = Documents.buildChildDocumentsUriUsingTree(tree, parentId)
        val columns = arrayOf(Documents.Document.COLUMN_DOCUMENT_ID, Documents.Document.COLUMN_DISPLAY_NAME)
        documents.clear()
        val cursor = resolver.query(children, columns, null, null, null)
            ?: throw IOException("Cannot list backup folder")
        cursor.use {
            while (it.moveToNext()) {
                if (!it.isNull(0) && !it.isNull(1)) {
                    documents[it.getString(1)] = Documents.buildDocumentUriUsingTree(tree, it.getString(0))
                }
            }
        }
        return documents.keys.toSet()
    }

    override fun open(name: String): InputStream =
        resolver.openInputStream(documents[name] ?: throw IOException("Cannot find existing backup"))
            ?: throw IOException("Cannot read existing backup")

    override fun publish(
        name: String, write: (OutputStream) -> Unit, verify: (InputStream) -> Boolean, continueWork: () -> Boolean,
    ) {
        if (!continueWork()) throw IOException("Backup cancelled")
        val temporary = Documents.createDocument(resolver, parent, "application/octet-stream",
            "DriveGuard-${UUID.randomUUID()}.partial") ?: throw IOException("Cannot create temporary backup")
        var published = false
        try {
            (resolver.openOutputStream(temporary, "w") ?: throw IOException("Cannot write backup")).use(write)
            val checksumValid = (resolver.openInputStream(temporary)
                ?: throw IOException("Cannot verify backup")).use(verify)
            if (!checksumValid) throw IOException("Backup verification failed")
            if (name in names()) throw IOException("Backup exists already")
            if (!continueWork()) throw IOException("Backup cancelled")
            val completed = Documents.renameDocument(resolver, temporary, name)
                ?: throw IOException("Cannot finalize backup")
            published = true
            names()
            if (documents[name]?.let(Documents::getDocumentId) != Documents.getDocumentId(completed)) {
                throw IOException("Storage provider assigned a different backup name")
            }
        } finally {
            if (!published) runCatching { Documents.deleteDocument(resolver, temporary) }
        }
    }
}
