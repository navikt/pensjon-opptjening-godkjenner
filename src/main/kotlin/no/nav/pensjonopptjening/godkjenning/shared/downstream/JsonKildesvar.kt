package no.nav.pensjonopptjening.godkjenning.shared.downstream

import no.nav.pensjonopptjening.godkjenning.shared.logging.AppLogger
import org.springframework.web.client.HttpStatusCodeException
import org.springframework.web.client.RestClientException
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

sealed interface JsonKildesvar {
    data class Ok(val json: JsonNode) : JsonKildesvar
    data object HttpFeil : JsonKildesvar
    data object Utilgjengelig : JsonKildesvar
    data object UgyldigSvar : JsonKildesvar
}

internal fun hentJsonObjekt(
    kilde: String,
    baseUrl: String,
    objectMapper: ObjectMapper,
    log: AppLogger,
    kall: () -> String?,
): JsonKildesvar {
    val body = try {
        kall()
    } catch (e: HttpStatusCodeException) {
        log.error("$kilde svarte med HTTP ${e.statusCode.value()} ($baseUrl)", e)
        return JsonKildesvar.HttpFeil
    } catch (e: RestClientException) {
        log.error("Kall mot $kilde feilet ($baseUrl)", e)
        return JsonKildesvar.Utilgjengelig
    }

    if (body.isNullOrBlank()) {
        log.warn("$kilde returnerte tom respons ($baseUrl)")
        return JsonKildesvar.UgyldigSvar
    }
    val node = try {
        objectMapper.readTree(body)
    } catch (e: JacksonException) {
        log.error("$kilde returnerte ugyldig JSON ($baseUrl)", e)
        return JsonKildesvar.UgyldigSvar
    }
    if (!node.isObject) {
        log.warn("$kilde returnerte ikke et JSON-objekt ($baseUrl)")
        return JsonKildesvar.UgyldigSvar
    }
    return JsonKildesvar.Ok(node)
}
