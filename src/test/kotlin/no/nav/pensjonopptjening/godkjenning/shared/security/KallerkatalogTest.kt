package no.nav.pensjonopptjening.godkjenning.shared.security

import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class KallerkatalogTest {
    private val klient = UUID.randomUUID()
    private val katalog = Kallerkatalog(setOf(Miljø.Q1, Miljø.Q2))

    @Test
    fun `gyldig aktivt miljøscope gir riktig miljø og bevarer avsender-ID`() {
        assertEquals(Opphav(Miljø.Q1, KlientId(klient)), katalog.opphav("miljo.q1 defaultaccess", klient.toString()))
        assertEquals(Opphav(Miljø.Q2, KlientId(klient)), katalog.opphav("defaultaccess miljo.q2", klient.toString()))
    }

    @Test
    fun `manglende inaktivt eller flertydig miljøscope avvises`() {
        assertNull(katalog.opphav(null, klient.toString()))
        assertNull(katalog.opphav("defaultaccess", klient.toString()))
        assertNull(katalog.opphav("miljo.q0 defaultaccess", klient.toString()))
        assertNull(katalog.opphav("miljo.prod defaultaccess", klient.toString()))
        assertNull(katalog.opphav("miljo.q1 miljo.q2 defaultaccess", klient.toString()))
        assertNull(katalog.opphav("miljo.q2 miljo.prod defaultaccess", klient.toString()))
        assertNull(katalog.opphav("MILJO.Q2", klient.toString()))
    }

    @Test
    fun `manglende eller ugyldig klient-ID avvises`() {
        assertNull(katalog.opphav("miljo.q2 defaultaccess", null))
        assertNull(katalog.opphav("miljo.q2 defaultaccess", "1-1-1-1-1"))
    }

    @Test
    fun `tom miljøliste i kallerkatalogen avvises`() {
        assertFailsWith<IllegalArgumentException> {
            Kallerkatalog(emptySet())
        }
    }
}
