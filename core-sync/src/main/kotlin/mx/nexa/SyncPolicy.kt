package mx.nexa

object SyncPolicy {
    const val fallbackMs=15*60*1000L
    const val burstMs=1400L
    fun relevant(caption:String)=caption in setOf("NF1/event","NF1/access","NX1/index","NX1/excluded")
    fun lanes(metered:Boolean,memoryMb:Int,rate:Long):Int=when {
        metered || memoryMb<256 || rate in 1..524287L -> 1
        memoryMb>=384 && rate>=4194304L -> 3
        else -> 2
    }
    fun quickMatch(size:Long,otherSize:Long,prefix:String?,otherPrefix:String?)=
        size==otherSize && (prefix.isNullOrBlank() || otherPrefix.isNullOrBlank() || prefix==otherPrefix)
}
