package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Mottaker
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Skrivekall
import no.nav.pensjonopptjening.godkjenning.shared.http.QueryString
import no.nav.pensjonopptjening.godkjenning.shared.http.RelativePath
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Skrivemetode
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsgrunnlag
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import org.springframework.http.MediaType
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper
import kotlin.test.assertFailsWith

class SkrivekallJsonTest {
    private val objectMapper = JsonMapper.builder().build()

    @Test
    fun `ugyldig JSON manglende sti eller ikke-skrivemetode feiler hardt ved lesing`() {
        val json = SkrivekallJson(objectMapper)

        assertFailsWith<JacksonException> { json.les("not-json") }
        assertFailsWith<JacksonException> { json.les("""{"target":"POPP","method":"POST"}""") }
        assertFailsWith<IllegalArgumentException> { json.les("""{"target":"POPP","method":"GET","path":"/behandling"}""") }
        assertFailsWith<IllegalArgumentException> { json.les("""{"target":"POPP","method":"PATCHX","path":"/behandling"}""") }
    }

    @Test
    fun `POPP-skrivekall er uendret etter skriving og lesing som JSON`() {
        val json = SkrivekallJson(objectMapper)
        val original = Skrivekall(
            mottaker = Mottaker.POPP,
            method = Skrivemetode.POST,
            path = RelativePath.fra("/behandling"),
            query = QueryString.fra("a=1"),
            contentType = MediaType.APPLICATION_JSON,
            body = RequestBody.Bytes("abc".toByteArray()),
        )

        val lagret = json.lagre(Bestillingsgrunnlag(Begrunnelse.fra("kontroll"), original))
        assertEquals(original, json.les(lagret.json).validert)
    }
}
