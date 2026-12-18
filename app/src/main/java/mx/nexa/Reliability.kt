package mx.nexa

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

object Reliability {
    fun destination(saved:Long,previous:Long?)=previous?.takeIf { it<0L } ?: saved
    fun canRetry(attempt:Int,cause:Throwable)=attempt<2 && (cause is java.io.IOException ||
        cause is kotlinx.coroutines.TimeoutCancellationException || (cause is TelegramFailure && (cause.code==429 || cause.code in 500..599)))

    // Reads only. Never repeat writes or retry a flood limit here.
    suspend fun <T> read(wait:suspend (Long)->Unit={delay(it)},request:suspend ()->T):T {
        var attempt=0
        while(true) {
            currentCoroutineContext().ensureActive()
            try { return request() }
            catch(e:Exception) {
                currentCoroutineContext().ensureActive()
                if(!canRetry(attempt,e) || (e is TelegramFailure && e.code==429)) throw e
                wait(600L shl attempt)
                attempt++
            }
        }
    }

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
            var page=read { fetch(before) }
            if(page.isEmpty()) {
                wait()
                page=read { fetch(before) }
                if(page.isEmpty()) return before!=0L
            }
            val next=id(page.last())
            if(next<=0L || (before!=0L && next>=before)) return false
            if(page.zipWithNext().any { (a,b)->id(a)<id(b) } || page.any { id(it)<=0 }) return false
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
                catch(e:TelegramFailure) { if(e.code==429) throw e else break }
                catch(_:Exception) { break }
            }
        }
        return combined.toSortedMap(reverseOrder())
    }
}
class TelegramFailure(val code:Int,description:String):IllegalStateException(description)
