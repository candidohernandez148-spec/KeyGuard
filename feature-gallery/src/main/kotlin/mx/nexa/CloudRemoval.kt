package mx.nexa

object CloudRemoval {
    const val action="Eliminar de la nube"
    fun daysLeft(trashed:Long,now:Long,period:Int=30):Int {
        if(trashed<=0L) return 0
        val elapsed=(now-trashed).coerceIn(0L,GalleryRules.days(period)*86400000L)
        return GalleryRules.days(period)-(elapsed/86400000L).toInt()
    }
    fun bindOriginal(source:String,trashed:Long)=source.isNotBlank() && trashed==0L
    fun exclusionKey(account:Long,chat:Long)="cloud-exclusions-$account-$chat"
    fun blocked(deletedAt:Long,manualAt:Long)=deletedAt>0 && manualAt<=deletedAt
    fun confirmation(count:Int,withoutLocal:Int,period:Int=30):String {
        val title=if(count==1) "Se moverá una copia de Telegram a la papelera." else "Se moverán $count copias de Telegram a la papelera."
        val warning=if(withoutLocal==0) "" else " No hay copia local identificada para $withoutLocal. Descarga lo que quieras conservar antes de continuar."
        if(period==0) return "$title No se borrará ningún archivo del teléfono. Sin vencimiento automático.$warning"
        return "$title No se borrará ningún archivo del teléfono. Puedes restaurar durante ${GalleryRules.days(period)} días. Después se eliminarán los datos al sincronizar.$warning"
    }
}
