package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import java.util.Base64
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretSkrivekall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Mottaker
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Skrivekall
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import tools.jackson.databind.ObjectMapper

class SkrivekallJson(
    private val objectMapper: ObjectMapper,
) {
    private data class Parametere(
        val method: String,
        val path: String,
        val query: String? = null,
        val contentType: String? = null,
        val bodyBase64: String? = null,
        val target: Mottaker,
    ) {
        fun tilSkrivekall(): Skrivekall {
            val body = bodyBase64?.let { RequestBody.Bytes(Base64.getDecoder().decode(it)) } ?: RequestBody.Empty
            return requireNotNull(Skrivekall.fraRåfelter(target, method, path, query, contentType, body)) {
                "Lagret skrivekall har ugyldige felter"
            }
        }
    }

    fun les(json: String): LagretSkrivekall {
        require(json.isNotBlank()) { "Lagret skrivekall mangler JSON" }
        val parametere = objectMapper.readValue(json, Parametere::class.java)
        return LagretSkrivekall(json, parametere.tilSkrivekall())
    }

    fun lagre(kall: Skrivekall): LagretSkrivekall {
        val parametere = Parametere(
            method = kall.method.name(),
            path = kall.path.value,
            query = kall.query?.value,
            contentType = kall.contentType?.toString(),
            bodyBase64 = kall.body.asByteArray()?.let { Base64.getEncoder().encodeToString(it) },
            target = kall.mottaker,
        )
        return LagretSkrivekall(objectMapper.writeValueAsString(parametere), kall)
    }
}
