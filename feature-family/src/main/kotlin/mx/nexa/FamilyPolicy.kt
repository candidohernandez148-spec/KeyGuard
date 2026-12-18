package mx.nexa

object FamilyPolicy {
    fun mayRemove(owner:Boolean,write:Boolean,ownFile:Boolean,noRemoval:Boolean)=
        write && (owner || (ownFile && !noRemoval))
    fun alias(raw:String)=raw.trim().filterNot { it.isISOControl() }.take(32)
    fun recent(author:Long,local:Long,trashed:Boolean,id:Long,last:Long)=
        last>0 && id>last && !trashed && author!=local
}
