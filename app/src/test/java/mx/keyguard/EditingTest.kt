package mx.keyguard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.*
import org.junit.Test

class EditingTest {
    @Test fun respectsEditorPolicy() {
        val text = InputType.TYPE_CLASS_TEXT
        assertTrue(Editing.allowWords(text,0))
        for (flag in listOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE)) {
            assertFalse(Editing.allowWords(text or flag,0))
        }
        assertFalse(Editing.allowWords(text,EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        assertFalse(Editing.allowWords(InputType.TYPE_CLASS_NUMBER,0))
    }

    @Test fun completionAtWordEdges() {
        assertFalse(WordWindow(2,"ma","ñana").valid)
        assertFalse(WordWindow(5,"a@dom","").valid)
        assertFalse(WordWindow(4,"hola","@").valid)
        assertEquals("hola ",WordWindow(2,"ho","").completion("hola",false,false))
        assertEquals("Hola",WordWindow(2,"Ho",",").completion("hola",false,false))
        assertEquals("HOLA",WordWindow(2,"HO"," ya").completion("hola",false,false))
        assertNotEquals(WordWindow(2,"ho",""),WordWindow(5,"ho ho",""))
    }

    @Test fun addressRows() {
        val text = InputType.TYPE_CLASS_TEXT
        assertEquals("@", Editing.addressKey(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertEquals("@", Editing.addressKey(text or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS))
        assertEquals("/", Editing.addressKey(text or InputType.TYPE_TEXT_VARIATION_URI))
        assertNull(Editing.addressKey(text or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertNull(Editing.addressKey(InputType.TYPE_CLASS_NUMBER))
    }

    @Test fun punctuation() {
        assertTrue(Editing.canAddPeriod("í ",""))
        assertFalse(Editing.canAddPeriod("! ",""))
        assertFalse(Editing.canAddPeriod("a ","b"))
    }
}
