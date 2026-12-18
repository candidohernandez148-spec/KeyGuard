package mx.nexa

object GalleryRules {
    const val retention=30L*86400000
    fun days(value:Int)=if(value in listOf(0,60,90)) value else 30
    fun expired(trashed:Long,now:Long,period:Int=30)=period!=0 && trashed>0 && now>=trashed && now-trashed>=days(period)*86400000L
    fun media(mime:String)=mime.startsWith("image/") || mime.startsWith("video/")
    fun nextColumns(columns:Int)=when(columns) { 3->4;4->5;else->3 }
    fun permitted(privateItem:Boolean,unlocked:Boolean,trash:Boolean,bin:Boolean)=
        (!privateItem || unlocked) && trash==bin
}
