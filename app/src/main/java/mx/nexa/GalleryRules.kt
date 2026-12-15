package mx.nexa

object GalleryRules {
    const val retention=30L*86400000
    fun expired(trashed:Long,now:Long)=trashed>0 && now>=trashed && now-trashed>=retention
    fun media(mime:String)=mime.startsWith("image/") || mime.startsWith("video/")
    fun mayRemove(local:String,remote:String,manifest:String,trashed:Boolean)=
        !trashed && local.isNotBlank() && local==remote && remote==manifest
    fun nextColumns(columns:Int)=when(columns) { 3->4;4->5;else->3 }
    fun permitted(privateItem:Boolean,unlocked:Boolean,trash:Boolean,bin:Boolean)=
        (!privateItem || unlocked) && trash==bin
}
