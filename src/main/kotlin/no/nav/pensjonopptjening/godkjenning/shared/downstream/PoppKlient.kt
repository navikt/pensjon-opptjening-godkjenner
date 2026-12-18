package no.nav.pensjonopptjening.godkjenning.shared.downstream

import no.nav.pensjonopptjening.godkjenning.shared.http.QueryString
import no.nav.pensjonopptjening.godkjenning.shared.http.RelativePath
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import tools.jackson.databind.node.ObjectNode
import no.nav.pensjonopptjening.godkjenning.shared.logging.AppLogger
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.client.HttpStatusCodeException
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.body
import org.springframework.web.client.toEntity
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

sealed interface PoppSvar {
    data class Ok(val json: JsonNode) : PoppSvar
    data class HttpFeil(val status: HttpStatusCode, val message: String?) : PoppSvar
    data object Utilgjengelig : PoppSvar
    data object UgyldigSvar : PoppSvar
}

class PoppKlient(
    private val tokenkilde: Tokenkilde,
    private val restClient: RestClient,
    private val objectMapper: ObjectMapper,
) {
    private val log = AppLogger(PoppKlient::class)

    fun hentPolInnsyn(mål: Mål, personId: PoppPersonIdValue): JsonKildesvar {
        val headers = HttpHeaders().apply {
            accept = listOf(MediaType.APPLICATION_JSON)
            setBearerAuth(tokenkilde.brukertoken(mål))
        }
        return hentJsonObjekt("POPP", mål.baseUrl, objectMapper, log) {
            restClient.get()
                .uri(url(mål, "/popp/person/${personId.value}/pol-innsyn"))
                .headers { it.addAll(headers) }
                .retrieve()
                .body<String>()
        }
    }

    fun utførSkrivekall(
        mål: Mål,
        method: HttpMethod,
        path: RelativePath,
        query: QueryString?,
        body: RequestBody,
        contentType: MediaType?,
        bestillingsreferanse: Bestillingsreferanse,
        bestiller: Navident,
    ): HttpStatusCode {
        val fødselsårskall = fødselsårskallType(method, path)
        return try {
            val svar = sendSkrivekall(
                mål, method, path, query, body, contentType, bestillingsreferanse, bestiller, fødselsårskall,
            )
            if (fødselsårskall == FødselsårsKall.OPPRETTER && svar.statusCode.is2xxSuccessful) {
                krevEndringsId(svar.body)
            }
            svar.statusCode
        } catch (e: HttpStatusCodeException) {
            e.statusCode
        }
    }

    private fun sendSkrivekall(
        mål: Mål,
        method: HttpMethod,
        path: RelativePath,
        query: QueryString?,
        body: RequestBody,
        contentType: MediaType?,
        bestillingsreferanse: Bestillingsreferanse,
        bestiller: Navident,
        fødselsårskall: FødselsårsKall?,
    ): ResponseEntity<ByteArray> = restClient.method(method)
        .uri(url(mål, path.value, query))
        .headers { it.addAll(skrivekallHeaders(mål, contentType, bestillingsreferanse, bestiller, fødselsårskall)) }
        .apply {
            val bytes = skrivekallBytes(body, bestillingsreferanse, fødselsårskall)
            if (bytes == null) contentLength(0) else body(bytes)
        }
        .retrieve()
        .toEntity<ByteArray>()

    private fun skrivekallHeaders(
        mål: Mål,
        contentType: MediaType?,
        bestillingsreferanse: Bestillingsreferanse,
        bestiller: Navident,
        fødselsårskall: FødselsårsKall?,
    ): HttpHeaders = HttpHeaders().apply {
        setBearerAuth(tokenkilde.brukertoken(mål))
        accept = listOf(MediaType.APPLICATION_JSON)
        if (contentType != null) this.contentType = contentType
        settBestillingsreferanse(bestillingsreferanse)
        if (fødselsårskall != null) set(Nedstrømsheader.DELEGERT_IDENT.feltnavn, bestiller.value)
    }

    private fun skrivekallBytes(
        body: RequestBody,
        bestillingsreferanse: Bestillingsreferanse,
        fødselsårskall: FødselsårsKall?,
    ): ByteArray? = when (fødselsårskall) {
        FødselsårsKall.OPPRETTER -> fødselsårsendringForPopp(body, bestillingsreferanse)
        else -> body.asByteArray()
    }

    private fun fødselsårsendringForPopp(body: RequestBody, bestillingsreferanse: Bestillingsreferanse): ByteArray {
        val endring = objectMapper.readValue(requireNotNull(body.asByteArray()), ObjectNode::class.java)
        endring.remove("begrunnelse")
        endring.put("referanse", "GODKJENNER-${bestillingsreferanse.bestillingId}")
        return objectMapper.writeValueAsBytes(endring)
    }

    private fun krevEndringsId(svarBody: ByteArray?) {
        check(objectMapper.readTree(requireNotNull(svarBody)).isIntegralNumber) { "POPP bekreftet ikke endrings-ID" }
    }

    private fun fødselsårskallType(method: HttpMethod, path: RelativePath): FødselsårsKall? = when {
        method == HttpMethod.POST && path.value.matches(OPPRETT_FØDSELSÅR) -> FødselsårsKall.OPPRETTER
        method == HttpMethod.DELETE && path.value.matches(UGYLDIGGJØR_FØDSELSÅR) -> FødselsårsKall.UGYLDIGGJØR
        else -> null
    }

    fun hentJson(mål: Mål, sti: String): PoppSvar {
        val headers = HttpHeaders().apply {
            accept = listOf(MediaType.APPLICATION_JSON)
            setBearerAuth(tokenkilde.brukertoken(mål))
        }
        return utførKall(mål.baseUrl) {
            val json = restClient.get()
                .uri(url(mål, sti))
                .headers { it.addAll(headers) }
                .retrieve()
                .body<String>()
            if (json.isNullOrBlank()) {
                log.warn("POPP returnerte tom respons (${mål.baseUrl})")
                PoppSvar.UgyldigSvar
            } else {
                PoppSvar.Ok(objectMapper.readTree(json))
            }
        }
    }

    fun postJson(mål: Mål, sti: String, body: Any): PoppSvar {
        val headers = HttpHeaders().apply {
            accept = listOf(MediaType.APPLICATION_JSON)
            contentType = MediaType.APPLICATION_JSON
            setBearerAuth(tokenkilde.brukertoken(mål))
        }
        val payload = objectMapper.writeValueAsString(body)
        return utførKall(mål.baseUrl) {
            val json = restClient.post()
                .uri(url(mål, sti))
                .headers { it.addAll(headers) }
                .body(payload)
                .retrieve()
                .body<String>()
            if (json.isNullOrBlank()) {
                log.warn("POPP returnerte tom respons (${mål.baseUrl})")
                PoppSvar.UgyldigSvar
            } else {
                PoppSvar.Ok(objectMapper.readTree(json))
            }
        }
    }

    private fun utførKall(baseUrl: String, kall: () -> PoppSvar): PoppSvar = try {
        kall()
    } catch (e: HttpStatusCodeException) {
        log.error("POPP svarte med HTTP ${e.statusCode.value()} ($baseUrl)", e)
        PoppSvar.HttpFeil(e.statusCode, lesFeilmelding(e.responseBodyAsString))
    } catch (e: RestClientException) {
        log.error("Kall mot POPP feilet ($baseUrl)", e)
        PoppSvar.Utilgjengelig
    } catch (e: JacksonException) {
        log.error("POPP returnerte ugyldig JSON ($baseUrl)", e)
        PoppSvar.UgyldigSvar
    }

    private fun lesFeilmelding(rawBody: String): String? {
        if (rawBody.isBlank()) return null
        val node = try {
            objectMapper.readTree(rawBody)
        } catch (_: JacksonException) {
            return null
        }
        val melding = node.get("message")?.takeIf { it.isString }?.asString()?.trim()
        return melding?.takeIf { it.isNotEmpty() }
    }

    private fun url(mål: Mål, sti: String, query: QueryString? = null): String = buildString {
        append(mål.baseUrl)
        append(sti)
        query?.let { append('?').append(it.value) }
    }

    private enum class FødselsårsKall { OPPRETTER, UGYLDIGGJØR }

    private companion object {
        val OPPRETT_FØDSELSÅR = Regex("/person/[1-9][0-9]*/foedselsaar")
        val UGYLDIGGJØR_FØDSELSÅR = Regex("/person/[1-9][0-9]*/foedselsaar/[1-9][0-9]*")
    }
}
