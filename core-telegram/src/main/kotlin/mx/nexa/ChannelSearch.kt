package mx.nexa

import java.util.concurrent.CancellationException

data class Destination(val id:Long,val name:String,val groupId:Long?=null)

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
                for(id in search(term,server)) {
                    if(id<0) ids.add(id)
                    if(ids.size==LIMIT) break
                }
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
