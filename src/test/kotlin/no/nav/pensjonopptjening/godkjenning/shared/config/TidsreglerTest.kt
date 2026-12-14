package no.nav.pensjonopptjening.godkjenning.shared.config

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test

class TidsreglerTest {
    @Test
    fun `uten konfigurert utløpsfrist gjelder 30 dager`() {
        assertEquals(Tidsregler(Duration.ofDays(30)), Tidsregler.fra { null })
    }

    @Test
    fun `konfigurert utløpsfrist leses som dager`() {
        val verdier = mapOf("godkjenning.utlop-dager" to "14")

        assertEquals(Tidsregler(Duration.ofDays(14)), Tidsregler.fra(verdier::get))
    }

    @Test
    fun `utløp utenfor 1 til 30 dager eller ikke-heltall stopper oppstarten`() {
        listOf("0", "31", "tretti").forEach { dager ->
            assertFailsWith<IllegalArgumentException> { Tidsregler.fra(mapOf("godkjenning.utlop-dager" to dager)::get) }
        }
    }
}
