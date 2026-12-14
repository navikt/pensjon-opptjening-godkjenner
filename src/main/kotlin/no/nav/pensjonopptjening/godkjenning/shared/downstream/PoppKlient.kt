package no.nav.pensjonopptjening.godkjenning.shared.downstream

import no.nav.pensjonopptjening.godkjenning.shared.http.QueryString
import no.nav.pensjonopptjening.godkjenning.shared.http.RelativePath
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.web.client.HttpStatusCodeException
import org.springframework.web.client.RestClientException
import org.springframework.web.client.RestClient
import org.springframework.web.client.body
import org.springframework.web.client.toEntity
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

class PoppKlient(
    private val tokenkilde: Tokenkilde,
    private val restClient: RestClient,
    private val objectMapper: ObjectMapper,
) {
    fun hentPolInnsyn(mål: Mål, personId: PoppPersonIdValue): JsonNode {
        val headers = HttpHeaders().apply {
            accept = listOf(MediaType.APPLICATION_JSON)
            setBearerAuth(tokenkilde.maskintoken(mål))
        }
        val body = try {
            restClient.get()
                .uri(url(mål, "/popp/person/${personId.value}/pol-innsyn"))
                .headers { it.addAll(headers) }
                .retrieve()
                .body<String>()
        } catch (e: RestClientException) {
            throw NedstrømsfeilException("Kall mot POPP feilet (${mål.baseUrl})", e)
        }
        return objectMapper.lesJsonObjekt(body, "POPP")
    }

    fun utførSkrivekall(
        mål: Mål,
        method: HttpMethod,
        path: RelativePath,
        query: QueryString?,
        body: RequestBody,
        contentType: MediaType?,
        bestillingsreferanse: Bestillingsreferanse,
    ): HttpStatusCode {
        val url = url(mål, path.value, query)
        val headers = HttpHeaders().apply {
            setBearerAuth(tokenkilde.brukertoken(mål))
            accept = listOf(MediaType.APPLICATION_JSON)
            if (contentType != null) this.contentType = contentType
            settBestillingsreferanse(bestillingsreferanse)
        }
        return try {
            restClient.method(method)
                .uri(url)
                .headers { it.addAll(headers) }
                .apply {
                    val bytes = body.asByteArray()
                    if (bytes == null) contentLength(0) else body(bytes)
                }
                .retrieve()
                .toEntity<ByteArray>()
                .statusCode
        } catch (e: HttpStatusCodeException) {
            e.statusCode
        }
    }

    private fun url(mål: Mål, sti: String, query: QueryString? = null): String = buildString {
        append(mål.baseUrl)
        append(sti)
        query?.let { append('?').append(it.value) }
    }
}
