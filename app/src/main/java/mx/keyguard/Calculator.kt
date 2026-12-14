package mx.keyguard

import java.math.BigDecimal
import java.math.MathContext

class Calculator {
    var display = "0"
        private set
    private var left = BigDecimal.ZERO
    private var op = ""
    private var reset = true
    fun input(key: String) {
        if (key == "C" || display == "Error") {
            display = "0"; reset = true; op = ""
            return
        }
        if (key in listOf("÷","×","−","+","=")) {
            val right = display.toBigDecimalOrNull() ?: return
            try {
                if (!reset || op.isEmpty()) left = when (op) {
                    "+" -> left + right
                    "−" -> left - right
                    "×" -> left * right
                    "÷" -> left.divide(right,MathContext.DECIMAL64)
                    else -> right
                }
                display = left.stripTrailingZeros().toPlainString()
                if (display.length > 32) display = "Error"
            } catch (_: ArithmeticException) { display = "Error" }
            reset = true
            op = if (key == "=") "" else key
        } else {
            if (reset) display = "0"
            reset = false
            if (key == "⌫") display = display.dropLast(1).ifEmpty { "0" }
            else if (display.length < 16 && (key != "." || '.' !in display))
                display = if (display == "0" && key != ".") key else display + key
        }
    }
}
