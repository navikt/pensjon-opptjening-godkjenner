package no.nav.pensjonopptjening.godkjenning.shared.downstream

import no.nav.pensjonopptjening.godkjenning.shared.http.QueryString
import no.nav.pensjonopptjening.godkjenning.shared.http.RelativePath
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.web.client.HttpStatusCodeException
import org.springframework.web.client.RestClient
import org.springframework.web.client.toEntity

class OmsorgKlient(
    private val tokenkilde: Tokenkilde,
    private val restClient: RestClient,
) {
    companion object {
        const val DELEGERT_IDENT_HEADER = "Nav-Delegert-Ident"
    }

    fun utførSkrivekall(
        mål: Mål,
        method: HttpMethod,
        path: RelativePath,
        query: QueryString?,
        body: RequestBody,
        contentType: MediaType?,
        delegertIdent: Navident,
        bestillingsreferanse: Bestillingsreferanse,
    ): HttpStatusCode {
        val url = buildString {
            append(mål.baseUrl)
            append(path.value)
            query?.let { append('?').append(it.value) }
        }
        val headers = HttpHeaders().apply {
            setBearerAuth(tokenkilde.maskintoken(mål))
            accept = listOf(MediaType.APPLICATION_JSON, MediaType.TEXT_PLAIN)
            if (contentType != null) this.contentType = contentType
            set(DELEGERT_IDENT_HEADER, delegertIdent.value)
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
}
