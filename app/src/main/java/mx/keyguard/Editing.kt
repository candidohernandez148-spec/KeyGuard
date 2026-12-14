package mx.keyguard

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** A short-lived snapshot. Never save this in preferences, logs or the dictionary. */
internal data class WordWindow(val offset: Int, val left: String, val right: String) {
    val raw = left.takeLastWhile { it.isLetter() }
    private val preceding = left.dropLast(raw.length)
    val previous = preceding.trimEnd().takeLastWhile { it.isLetter() }
    val valid = raw.length <= 30 &&
        (preceding.isEmpty() || preceding.last().isWhitespace() || preceding.last() in "¡¿(") &&
        (right.isEmpty() || right.first().isWhitespace() || right.first() in ".,;:!?)]}»”")
    fun completion(word: String, caps: Boolean, upper: Boolean): String {
        val result = when {
            caps || (raw.length > 1 && raw.all { it.isUpperCase() }) -> word.uppercase()
            upper || raw.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { it.uppercase() }
            else -> word
        }
        return if (right.isEmpty()) "$result " else result
    }
}

internal object Editing {
    fun addressKey(type: Int): String? {
        if ((type and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return null
        return when (type and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> "@"
            InputType.TYPE_TEXT_VARIATION_URI -> "/"
            else -> null
        }
    }

    fun allowWords(type: Int, options: Int): Boolean {
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        val flags = InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE
        if (type and flags != 0 || options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return false
        return when (type and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_NORMAL, InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
            InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE, InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT,
            InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT, InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS -> true
            else -> false
        }
    }
    fun canAddPeriod(left: String, right: String): Boolean =
        left.length >= 2 && left.last() == ' ' && left[left.lastIndex-1].isLetterOrDigit() &&
            (right.isEmpty() || right.first().isWhitespace())
}
