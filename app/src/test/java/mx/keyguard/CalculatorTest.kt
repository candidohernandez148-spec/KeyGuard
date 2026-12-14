package mx.keyguard

import org.junit.Assert.assertEquals
import org.junit.Test

class CalculatorTest {
    private fun result(keys: String): String {
        val calculator = Calculator()
        keys.forEach { calculator.input(it.toString()) }
        return calculator.display
    }
    @Test fun arithmetic() {
        assertEquals("0.3",result("0.1+0.2="))
        assertEquals("35",result("7×5="))
        assertEquals("-2",result("3−5="))
        assertEquals("Error",result("1÷0="))
        assertEquals("7",result("1÷0=C7"))
    }
}
