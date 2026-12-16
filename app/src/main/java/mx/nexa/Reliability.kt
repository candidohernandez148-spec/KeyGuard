package mx.nexa

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

object Reliability {
    fun destination(saved:Long,previous:Long?)=previous?.takeIf { it<0L } ?: saved
    fun canRetry(attempt:Int,cause:Throwable)=attempt<2 && (cause is java.io.IOException ||
        cause is kotlinx.coroutines.TimeoutCancellationException || (cause is TelegramFailure && (cause.code==429 || cause.code in 500..599)))

    // An empty page is not confirmation of deletion. Keep cached IDs until a separate check.
    suspend fun <T> scan(
        fetch:suspend (Long)->List<T>,
        id:(T)->Long,
        wait:suspend ()->Unit={ delay(600) },
        visit:suspend (T)->Unit
    ):Boolean {
        var before=0L
        val seen=hashSetOf<Long>()
        while(true) {
            var page=fetch(before)
            if(page.isEmpty()) {
                wait()
                page=fetch(before)
                if(page.isEmpty()) return before!=0L
            }
            val next=id(page.last())
            if(next<=0L || (before!=0L && next>=before)) return false
            for(row in page) {
                val n=id(row)
                if(n>0L && seen.add(n)) visit(row)
            }
            before=next
        }
    }
    suspend fun <T> merge(old:Map<Long,T>,fresh:Map<Long,T>,complete:Boolean,
        missing:suspend (Long)->Boolean):Map<Long,T> {
        val combined=old.toMutableMap()
        combined.putAll(fresh)
        if(complete && fresh.isNotEmpty()) {
            for(n in (old.keys-fresh.keys).take(30)) {
                try { if(missing(n)) combined.remove(n) }
                catch(cancel:CancellationException) { throw cancel }
                catch(_:Exception) { break }
            }
        }
        return combined.toSortedMap(reverseOrder())
    }
}
class TelegramFailure(val code:Int,description:String):IllegalStateException(description)
