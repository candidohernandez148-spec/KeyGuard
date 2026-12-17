package mx.nexa

object FolderRules {
    fun id(volume:String,path:String,bucket:String):String {
        val directory=path.trimEnd('/')
        return if(directory.isNotEmpty()) "$volume/$directory" else "$volume/#$bucket"
    }
    fun selected(id:String,name:String,selected:Set<String>?):Boolean =
        selected?.contains(id) ?: name.equals("Camera",ignoreCase=true)
    fun pending(selected:Boolean,stamp:String,known:Set<String>)=selected && stamp !in known
}

data class BackupFolder(val id:String,val name:String,val photos:Int,val videos:Int) {
    val count get()=photos+videos
    val path get()=id.substringAfter('/')
    val storage get()=when(val volume=id.substringBefore('/')) {
        "external_primary" -> "Interna"
        "external" -> "Dispositivo"
        else -> "Externa · $volume"
    }
    val search=fold("$name $id $storage")
    companion object {
        private val marks=Regex("\\p{M}+")
        fun fold(text:String)=marks.replace(java.text.Normalizer.normalize(text.trim(),java.text.Normalizer.Form.NFD),"").lowercase()
    }
}

class FolderCatalog {
    private val counts=linkedMapOf<String,IntArray>()
    private val names=mutableMapOf<String,String>()
    fun add(volume:String,path:String,bucket:String,name:String?,mime:String,size:Long) {
        if(size<=0 || !GalleryRules.media(mime)) return
        val id=FolderRules.id(volume,path,bucket)
        val totals=counts.getOrPut(id) { intArrayOf(0,0) }
        if(id !in names) names[id]=name?.takeIf {it.isNotBlank()} ?: path.trimEnd('/').substringAfterLast('/').ifBlank {"Sin nombre"}
        totals[if(mime.startsWith("image/")) 0 else 1]++
    }
    fun rows()=counts.map { (id,n)-> BackupFolder(id,names.getValue(id),n[0],n[1]) }
        .sortedWith(compareBy({ BackupFolder.fold(it.name) },{it.id}))
}

fun matchingFolders(rows:List<BackupFolder>,query:String,onlyChecked:Boolean,checked:Set<String>):List<BackupFolder> {
    val term=BackupFolder.fold(query)
    return rows.filter { (!onlyChecked || it.id in checked) && term in it.search }
}

object MediaRules {
    fun allows(kind:String?,mime:String)=when(kind) {
        "photos"->mime.startsWith("image/")
        "videos"->mime.startsWith("video/")
        null,"all"->GalleryRules.media(mime)
        else->false
    }
    fun sizeMatches(filter:Int,bytes:Long)=when(filter) {
        1 -> bytes<1048576L
        2 -> bytes in 1048576L until 10485760L
        3 -> bytes>=10485760L
        else -> true
    }
    fun album(input:String):String? {
        val parts=input.split('/').map { it.trim() }
        if(parts.any { it.isBlank() || it=="." || it==".." || it.any(Char::isISOControl) }) return null
        return parts.joinToString("/").takeIf { it.length<=100 }
    }
    fun duration(ms:Long):String {
        if(ms<=0) return ""
        val sec=maxOf(1L,ms/1000L)
        return if(sec<3600) "%d:%02d".format(java.util.Locale.ROOT,sec/60,sec%60)
        else "%d:%02d:%02d".format(java.util.Locale.ROOT,sec/3600,sec/60%60,sec%60)
    }
}
