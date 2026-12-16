package mx.nexa

import android.database.MatrixCursor
import android.os.*
import android.os.storage.StorageManager
import android.provider.DocumentsContract.Document as Doc
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.FileNotFoundException
import android.system.ErrnoException
import android.system.OsConstants

class CloudDocuments:DocumentsProvider() {
    private val app get()=requireNotNull(context).applicationContext as Drive
    override fun onCreate()=true
    private fun enabled()=app.ready.value && !app.pin.value && app.secrets.read("bio")!="yes" &&
        app.secrets.read("system-picker")=="yes" && app.td.owner!=0L
    private fun root()="nx-${app.td.saved}-${app.td.owner}"
    private fun doc(e:Entry)="${root()}-${e.uid}"
    private fun visible(e:Entry)=e.trashed==0L && !e.privateItem
    private fun find(id:String):Entry {
        if(!enabled()) throw FileNotFoundException()
        return app.vault.entries.value.firstOrNull {visible(it) && doc(it)==id} ?: throw FileNotFoundException()
    }
    override fun queryRoots(projection:Array<out String>?):MatrixCursor {
        val c=MatrixCursor(projection?.toList()?.toTypedArray() ?: arrayOf(Root.COLUMN_ROOT_ID,Root.COLUMN_TITLE,Root.COLUMN_DOCUMENT_ID,Root.COLUMN_FLAGS,Root.COLUMN_ICON))
        if(enabled()) c.newRow().add(Root.COLUMN_ROOT_ID,root()).add(Root.COLUMN_TITLE,"NexaDrive")
            .add(Root.COLUMN_DOCUMENT_ID,root()).add(Root.COLUMN_FLAGS,0).add(Root.COLUMN_ICON,R.drawable.nexa)
        return c
    }
    private fun cursor(projection:Array<out String>?)=MatrixCursor(projection?.toList()?.toTypedArray() ?: arrayOf(
        Doc.COLUMN_DOCUMENT_ID,Doc.COLUMN_DISPLAY_NAME,Doc.COLUMN_SIZE,Doc.COLUMN_MIME_TYPE,Doc.COLUMN_FLAGS,Doc.COLUMN_LAST_MODIFIED))
    private fun MatrixCursor.file(e:Entry) {
        newRow().add(Doc.COLUMN_DOCUMENT_ID,doc(e)).add(Doc.COLUMN_DISPLAY_NAME,e.name)
            .add(Doc.COLUMN_SIZE,e.size).add(Doc.COLUMN_MIME_TYPE,e.mime).add(Doc.COLUMN_FLAGS,0).add(Doc.COLUMN_LAST_MODIFIED,e.date)
    }
    override fun queryDocument(documentId:String,projection:Array<out String>?)=cursor(projection).apply {
        if(enabled() && documentId==root()) newRow().add(Doc.COLUMN_DOCUMENT_ID,root()).add(Doc.COLUMN_DISPLAY_NAME,"NexaDrive")
            .add(Doc.COLUMN_FLAGS,0).add(Doc.COLUMN_MIME_TYPE,Doc.MIME_TYPE_DIR)
        else file(find(documentId))
    }
    override fun queryChildDocuments(parentDocumentId:String,projection:Array<out String>?,sortOrder:String?)=cursor(projection).apply {
        if(enabled() && parentDocumentId==root()) app.vault.entries.value.filter(::visible).forEach {file(it)}
    }
    override fun openDocument(documentId:String,mode:String,signal:CancellationSignal?):ParcelFileDescriptor {
        if(mode!="r") throw FileNotFoundException()
        val entry=find(documentId)
        val source=VaultSource(app.vault,entry)
        val worker=HandlerThread("NexaRead").apply {start()}
        val callback=object:ProxyFileDescriptorCallback() {
            override fun onGetSize()=entry.size
            override fun onRead(offset:Long,size:Int,data:ByteArray):Int {
                try {
                    signal?.throwIfCanceled()
                    if(find(documentId).hash!=entry.hash) throw FileNotFoundException()
                    return source.readAt(offset,data,0,size).coerceAtLeast(0)
                } catch(_:Exception) { throw ErrnoException("read",OsConstants.EIO) }
            }
            override fun onRelease() {source.close();worker.quitSafely()}
        }
        return try {app.getSystemService(StorageManager::class.java).openProxyFileDescriptor(
            ParcelFileDescriptor.MODE_READ_ONLY,callback,Handler(worker.looper))}
        catch(e:Exception) {callback.onRelease();throw FileNotFoundException()}
    }
}

fun Drive.notifyPicker() {
    contentResolver.notifyChange(android.provider.DocumentsContract.buildRootsUri("$packageName.documents"),null)
}
