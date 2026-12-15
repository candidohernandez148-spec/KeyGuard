package mx.nexa

import kotlinx.coroutines.CancellationException

data class Destination(val id:Long,val name:String)

object ChannelSearch {
    const val LIMIT=12
    suspend fun find(
        query:String,
        search:suspend (String,Boolean)->List<Long>,
        resolve:suspend (Long)->Destination
    ):List<Destination> {
        val term=query.trim()
        val ids=linkedSetOf<Long>()
        var failed:Exception?=null
        var completed=false
        for (server in listOf(false,true)) {
            if(server && (term.isEmpty() || ids.size>=LIMIT)) break
            try {
                ids.addAll(search(term,server).filter { it<0 }.take(LIMIT))
                completed=true
            } catch(cancel:CancellationException) { throw cancel }
              catch(e:Exception) { failed=e }
        }
        if(!completed) throw requireNotNull(failed)
        val results=mutableListOf<Destination>()
        for(id in ids.take(LIMIT)) {
            try { results.add(resolve(id)) }
            catch(cancel:CancellationException) { throw cancel }
            catch(_:IllegalArgumentException) { /* Ineligible channel */ }
            catch(e:Exception) { failed=e }
        }
        if(results.isEmpty() && failed!=null) throw failed
        return results
    }
}
