package mx.nexa

object ReleasePolicy {
    fun newer(current:String,tag:String):Boolean {
        fun components(version:String)=version.removePrefix("v").split(".").map { it.toIntOrNull() ?: -1 }
        val a=components(current)
        val b=components(tag)
        if(a.size!=3 || b.size!=3 || (a+b).any {it<0}) return false
        for(i in 0..2) if(a[i]!=b[i]) return b[i]>a[i]
        return false
    }
}
