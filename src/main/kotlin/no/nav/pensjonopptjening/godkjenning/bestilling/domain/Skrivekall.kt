package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import java.util.Locale
import no.nav.pensjonopptjening.godkjenning.shared.http.QueryString
import no.nav.pensjonopptjening.godkjenning.shared.http.RelativePath
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType

enum class Mottaker { POPP, OMSORG_BESTEM, OMSORG_START_INNLESNING, OMSORG_HJELPESTONAD }

data class Skrivekall(
    val mottaker: Mottaker,
    val method: HttpMethod,
    val path: RelativePath,
    val query: QueryString?,
    val contentType: MediaType?,
    val body: RequestBody,
) {
    init {
        require(method in SKRIVEMETODER) { "Bare skrivekall støttes, fikk $method" }
        require(path.value != "/") { "Path må angi et endepunkt under mottakeren" }
    }

    companion object {
        private val SKRIVEMETODER = setOf(
            HttpMethod.POST,
            HttpMethod.PUT,
            HttpMethod.PATCH,
            HttpMethod.DELETE,
        )

        internal fun fraRåfelter(
            mottaker: Mottaker,
            method: String,
            path: String,
            query: String?,
            contentType: String?,
            body: RequestBody,
        ): Skrivekall? = try {
            val parsedMethod = HttpMethod.valueOf(method.trim().uppercase(Locale.ROOT))
            val parsedPath = RelativePath.fra(path)
            val parsedQuery = QueryString.fraValgfri(query)
            val parsedContentType = contentType?.let { MediaType.parseMediaType(it.trim()) }
            Skrivekall(mottaker, parsedMethod, parsedPath, parsedQuery, parsedContentType, body)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

class LagretSkrivekall internal constructor(
    val json: String,
    val validert: Skrivekall,
) {
    override fun equals(other: Any?): Boolean = other is LagretSkrivekall && json == other.json
    override fun hashCode(): Int = json.hashCode()
}
