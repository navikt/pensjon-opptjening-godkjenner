package no.nav.pensjonopptjening.godkjenning.shared.downstream

import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.logging.AppLogger
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import tools.jackson.databind.ObjectMapper

class AfpKlient(
    private val tokenkilde: Tokenkilde,
    private val restClient: RestClient,
    private val objectMapper: ObjectMapper,
) {
    private val log = AppLogger(AfpKlient::class)

    fun hentPolInnsyn(mål: Mål, fnr: FnrValue): JsonKildesvar {
        val headers = HttpHeaders().apply {
            contentType = MediaType.APPLICATION_JSON
            accept = listOf(MediaType.APPLICATION_JSON)
            setBearerAuth(tokenkilde.brukertoken(mål))
        }
        return hentJsonObjekt("AFP", mål.baseUrl, objectMapper, log) {
            restClient.post()
                .uri("${mål.baseUrl}/api/pol-innsyn")
                .headers { it.addAll(headers) }
                .body("""{"fnr":"${fnr.value}"}""")
                .retrieve()
                .body<String>()
        }
    }
}
