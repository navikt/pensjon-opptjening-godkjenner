package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import no.nav.pensjonopptjening.godkjenning.shared.http.RelativePath
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import kotlin.test.assertFailsWith

class SkrivekallTest {
    @Test
    fun `alle mottakere aksepterer skrivemetoder uavhengig av sti`() {
        Mottaker.entries.forEach { mottaker ->
            listOf(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH, HttpMethod.DELETE).forEach { metode ->
                Skrivekall(mottaker, metode, RelativePath.fra("/behandling"), null, null, RequestBody.Empty)
            }
        }
    }

    @Test
    fun `alle mottakere avviser GET og HEAD i skrivekall`() {
        Mottaker.entries.forEach { mottaker ->
            listOf(HttpMethod.GET, HttpMethod.HEAD).forEach { metode ->
                assertFailsWith<IllegalArgumentException>("$mottaker ${metode.name()}") {
                    Skrivekall(mottaker, metode, RelativePath.fra("/behandling"), null, null, RequestBody.Empty)
                }
            }
        }
    }
}
