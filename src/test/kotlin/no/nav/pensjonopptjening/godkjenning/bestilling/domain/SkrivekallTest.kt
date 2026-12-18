package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import no.nav.pensjonopptjening.godkjenning.shared.http.RelativePath
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import org.junit.jupiter.api.Test
import kotlin.test.assertNull

class SkrivekallTest {
    @Test
    fun `alle mottakere aksepterer skrivemetoder uavhengig av sti`() {
        Mottaker.entries.forEach { mottaker ->
            listOf(Skrivemetode.POST, Skrivemetode.PUT, Skrivemetode.PATCH, Skrivemetode.DELETE).forEach { metode ->
                Skrivekall(mottaker, metode, RelativePath.fra("/behandling"), null, null, RequestBody.Empty)
            }
        }
    }

    @Test
    fun `alle mottakere avviser GET og HEAD i skrivekall`() {
        Mottaker.entries.forEach { mottaker ->
            listOf("GET", "HEAD").forEach { metode ->
                assertNull(Skrivekall.fraRåfelter(mottaker, metode, "/behandling", null, null, RequestBody.Empty))
            }
        }
    }
}
