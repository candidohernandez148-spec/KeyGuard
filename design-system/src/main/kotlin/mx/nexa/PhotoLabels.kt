package mx.nexa

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.text.Normalizer

object PhotoLabels {
    private val locale=Locale.forLanguageTag("es-MX")
    private val short=DateTimeFormatter.ofPattern("EEE, d 'de' MMM",locale)
    private val long=DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy",locale)
    fun day(date:LocalDate,today:LocalDate)=when(date) {
        today -> "Hoy"
        today.minusDays(1) -> "Ayer"
        else -> date.format(if(today.year==date.year) short else long).replaceFirstChar { it.uppercase(locale) }
    }
    private val accents=Regex("\\p{M}+")
    fun normalize(value:String)=Normalizer.normalize(value.trim(),Normalizer.Form.NFD).replace(accents,"").lowercase(locale)
    fun match(normalizedQuery:String,index:String)=normalizedQuery.split(' ').all { index.contains(it) }
}
