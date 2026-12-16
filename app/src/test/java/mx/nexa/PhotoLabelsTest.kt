package mx.nexa

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PhotoLabelsTest {
    @Test fun calendarYearBoundary() {
        val today=LocalDate.of(2026,1,1)
        assertEquals("Hoy",PhotoLabels.day(today,today))
        assertEquals("Ayer",PhotoLabels.day(today.minusDays(1),today))
        assertTrue(PhotoLabels.day(today.minusDays(2),today).contains("2025"))
    }
    @Test fun queryUsesAllTermsWithoutAccents() {
        val line=PhotoLabels.normalize("Cancún Cámara enero 2026")
        assertTrue(PhotoLabels.match(PhotoLabels.normalize("  CAMARA    cancun enero"),line))
        assertFalse(PhotoLabels.match("cancun febrero",line))
    }
}
