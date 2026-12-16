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
