package mx.keyguard

import org.junit.Assert.*
import org.junit.Test

class PanelStateTest {
    @Test fun retention() {
        val state = PanelState()
        assertFalse(state.add(" ",0L))
        assertFalse(state.add("x".repeat(2001),0L))
        state.add("texto",0L)
        state.add("texto",10L)
        assertEquals(1,state.cards.size)
        state.toggle(state.cards.first(),20L)
        repeat(14) { state.add("nuevo $it",30L) }
        assertEquals(12,state.cards.size)
        state.prune(60030L)
        assertEquals("texto",state.cards.single().text)
        state.prune(600020L)
        assertTrue(state.cards.isEmpty())
    }
    @Test fun recentAndFavorite() {
        val state=PanelState()
        for (emoji in listOf("🇲🇽","😂","🇲🇽")) state.remember(emoji)
        assertEquals(listOf("🇲🇽","😂"),state.recent)
        state.star("🇲🇽")
        assertEquals("🇲🇽",state.favorites.single())
        state.star("🇲🇽")
        assertTrue(state.favorites.isEmpty())
    }
}
