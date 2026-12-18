package mx.nexa

import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max

object TransferTools {
    const val block=8*1024*1024
    fun lanes(metered:Boolean,memoryMb:Int)=if(!metered && memoryMb>=256) 2 else 1
    fun canSkip(previous:Long,oldest:Long,full:Boolean)=!full && previous>0 && oldest>0 && oldest<=previous
    fun memoryDay(date:Long,today:LocalDate,zone:ZoneId=ZoneId.systemDefault()):Boolean {
        if(date<=0) return false
        val d=Instant.ofEpochMilli(date).atZone(zone).toLocalDate()
        return d.year<today.year && d.month==today.month && d.dayOfMonth==today.dayOfMonth
    }
    fun partOffset(position:Long)=position/block to (position%block).toInt()
    fun delayMs(bytes:Long,kib:Int,elapsed:Long)=if(kib<=0) 0L else max(0L,bytes*1000L/1024/kib-elapsed)
    fun rate(bytes:Long,ms:Long)=if(ms<=0) 0L else bytes*1000L/ms
    fun eta(total:Long,done:Long,rate:Long)=if(rate<=0 || total<=done) 0L else (total-done+rate-1)/rate
}
data class TransferMeter(val name:String,val done:Long,val total:Long,val speed:Long,val seconds:Long)
