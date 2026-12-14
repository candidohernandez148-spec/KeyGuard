package mx.keyguard

class PanelState {
    data class Card(val text: String, var expires: Long, var pinned: Boolean = false)
    val cards = mutableListOf<Card>()
    val recent = mutableListOf<String>()
    val favorites = mutableListOf<String>()
    var tab = 1
    var filter = ""
    var action = ""
    var expanded = true
    fun reset() {
        action = ""
        filter = ""
        tab = 1
        expanded = true
    }
    fun remember(emoji: String) {
        recent.remove(emoji)
        recent.add(0,emoji)
        if (recent.size > 32) recent.removeAt(32)
    }
    fun star(emoji: String) {
        if (!favorites.remove(emoji)) favorites.add(0,emoji)
    }
    fun prune(now: Long) = cards.removeAll { it.expires <= now }
    fun add(text: String, now: Long): Boolean {
        prune(now)
        if (text.isBlank() || text.length > 2000) return false
        val old = cards.find { it.text == text }
        if (old?.pinned == true) return true
        if (old != null) cards.remove(old)
        if (cards.size >= 12) {
            val last = cards.lastOrNull { !it.pinned } ?: return false
            cards.remove(last)
        }
        cards.add(0,Card(text,now+60_000L))
        return true
    }
    fun toggle(card: Card, now: Long) {
        if (card !in cards || card.expires <= now) return
        card.pinned = !card.pinned
        card.expires = now + if (card.pinned) 600_000L else 60_000L
    }
}
