package no.nav.pensjonopptjening.godkjenning.shared.web

import no.nav.pensjonopptjening.godkjenning.shared.downstream.NedstrømsfeilException
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.context.request.ServletWebRequest
import org.springframework.web.server.ResponseStatusException
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ExceptionHandlerTest {
    private val request = ServletWebRequest(MockHttpServletRequest())

    @Test
    fun `ResponseStatusException beholder HTTP-status uten å returnere den interne feilmeldingen`() {
        val response = ExceptionHandler().handleResponseStatus(
            ResponseStatusException(HttpStatus.FORBIDDEN, "unsafe internal reason"),
            request,
        )

        assertEquals(HttpStatus.FORBIDDEN, response?.statusCode)
        val body = assertIs<Feilsvar>(response?.body)
        assertEquals("Forespørselen ble avvist", body.message)
    }

    @Test
    fun `IllegalArgumentException gir 400 med feilmelding`() {
        val response = ExceptionHandler().handleIllegalArgument(
            IllegalArgumentException("Ugyldig FNR"),
            request,
        )

        assertEquals(HttpStatus.BAD_REQUEST, response?.statusCode)
        val body = assertIs<Feilsvar>(response?.body)
        assertEquals("Ugyldig FNR", body.message)
    }

    @Test
    fun `NedstrømsfeilException gir 502 uten interne detaljer`() {
        val response = ExceptionHandler().handleNedstrømsfeil(
            NedstrømsfeilException("POPP svarte 500 med sensitiv detalj"),
            request,
        )

        assertEquals(HttpStatus.BAD_GATEWAY, response?.statusCode)
        val body = assertIs<Feilsvar>(response?.body)
        assertEquals("Nedstrømskall feilet", body.message)
    }
}
