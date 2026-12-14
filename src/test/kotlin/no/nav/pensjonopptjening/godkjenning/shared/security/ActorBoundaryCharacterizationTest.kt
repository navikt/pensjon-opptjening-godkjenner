@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.shared.security

import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.test.Integrasjonstest
import no.nav.security.mock.oauth2.MockOAuth2Server
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.dao.DataAccessException
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.URI
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@Integrasjonstest
class ActorBoundaryCharacterizationTest {
    @LocalServerPort
    private var port: Int = 0

    @Autowired
    private lateinit var jdbc: NamedParameterJdbcOperations

    @Autowired
    private lateinit var oauth: MockOAuth2Server

    @AfterEach
    fun cleanUp() {
        jdbc.jdbcOperations.execute("TRUNCATE TABLE innsynslogg, revisjonslogg, bestilling CASCADE")
    }

    @Test
    fun `20 tegn betrodd aktør aksepteres`() {
        assertEquals(201, post("a1234567890123456789").statusCode())
        assertEquals(1, countInnsyn())
    }

    @Test
    fun `brukeridentitet med kolon avvises i domene og HTTP`() {
        assertFailsWith<IllegalArgumentException> { Navident.fra("system:avstemming") }
        assertEquals(401, post("system:avstemming").statusCode())
        assertEquals(0, countInnsyn())
    }

    private fun post(actor: String): HttpResponse<String> = HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI("http://localhost:$port/api/godkjenning/innsyn"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${oauth.testtoken(actor)}")
            .POST(HttpRequest.BodyPublishers.ofString(
                "{\"operasjon\":\"PERSONINNSYN\",\"funksjon\":\"test\",\"subjekt\":{\"type\":\"PERSON\",\"verdi\":\"$FNR\"}}",
            ))
            .build(),
        HttpResponse.BodyHandlers.ofString(),
    )

    private fun countInnsyn(): Int = jdbc.jdbcOperations.queryForObject("SELECT count(*) FROM innsynslogg", Int::class.java) ?: 0

    companion object {
        private const val FNR = "12345678901"
    }
}
