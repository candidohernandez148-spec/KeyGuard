package mx.nexa

object IndexPages {
    const val size=192
    fun <T,V:Any> read(fetch:(Long)->List<T>,id:(T)->Long,decode:(T)->V?):List<V> {
        val rows=ArrayList<V>()
        var cursor=Long.MAX_VALUE
        while(true) {
            val page=fetch(cursor)
            for(row in page) {
                val n=id(row)
                require(n>0L && n<cursor) { "El índice tiene registros fuera de orden" }
                cursor=n
                decode(row)?.let {rows.add(it)}
            }
            if(page.size<size) break
        }
        return rows
    }
}
