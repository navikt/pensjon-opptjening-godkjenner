package no.nav.pensjonopptjening.godkjenning.shared.downstream

import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

class AfpKlient(
    private val tokenkilde: Tokenkilde,
    private val restClient: RestClient,
    private val objectMapper: ObjectMapper,
) {
    fun hentPolInnsyn(mål: Mål, fnr: FnrValue): JsonNode {
        val headers = HttpHeaders().apply {
            contentType = MediaType.APPLICATION_JSON
            accept = listOf(MediaType.APPLICATION_JSON)
            setBearerAuth(tokenkilde.maskintoken(mål))
        }
        val body = try {
            restClient.post()
                .uri("${mål.baseUrl}/api/pol-innsyn")
                .headers { it.addAll(headers) }
                .body("""{"fnr":"${fnr.value}"}""")
                .retrieve()
                .body<String>()
        } catch (e: RestClientException) {
            throw NedstrømsfeilException("Kall mot AFP feilet (${mål.baseUrl})", e)
        }
        return objectMapper.lesJsonObjekt(body, "AFP")
    }
}
