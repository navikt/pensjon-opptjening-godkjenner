package no.nav.pensjonopptjening.godkjenning.shared.downstream

import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper

class NedstrømsfeilException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

internal fun ObjectMapper.lesJsonObjekt(body: String?, kilde: String): JsonNode {
    if (body.isNullOrBlank()) throw NedstrømsfeilException("$kilde returnerte tom respons")
    val node = try {
        readTree(body)
    } catch (e: JacksonException) {
        throw NedstrømsfeilException("$kilde returnerte ugyldig JSON", e)
    }
    if (!node.isObject) throw NedstrømsfeilException("$kilde returnerte ikke et JSON-objekt")
    return node
}
