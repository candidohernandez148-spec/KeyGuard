package mx.nexa

object Rules {
    private val hex=Regex("[0-9a-fA-F]{32}")
    fun valid(id:String,hash:String)=(id.trim().toIntOrNull() ?: 0)>0 && hex.matches(hash.trim())
    fun matches(query:String,path:String,name:String,folder:String,starredOnly:Boolean,star:Boolean)=
        name.contains(query.trim(),true) && (!starredOnly || star) && (path.isBlank() || path.trim()==folder)
    fun part(uid:String,n:Int):String {
        require(n>=0)
        return "NX1/$uid/$n"
    }
    fun safeName(raw:String):String {
        val name=raw.substringAfterLast('/').substringAfterLast('\\').filterNot { it.isISOControl() }.trim().take(160)
        return if(name.isBlank() || name=="." || name=="..") "Archivo" else name
    }
}
