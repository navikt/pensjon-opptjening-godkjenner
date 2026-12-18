package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.http.QueryString
import no.nav.pensjonopptjening.godkjenning.shared.http.RelativePath
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import org.springframework.http.MediaType

enum class Mottaker { POPP, OMSORG_BESTEM, OMSORG_START_INNLESNING, OMSORG_HJELPESTONAD }

enum class Skrivemetode { POST, PUT, PATCH, DELETE }


data class Bestillingsgrunnlag(val begrunnelse: Begrunnelse, val handling: Bestillingshandling)

sealed interface Bestillingshandling

data class Skrivekall(
    val mottaker: Mottaker,
    val method: Skrivemetode,
    val path: RelativePath,
    val query: QueryString?,
    val contentType: MediaType?,
    val body: RequestBody,
) : Bestillingshandling {
    init {
        require(path.value != "/") { "Path må angi et endepunkt under mottakeren" }
    }

    companion object {
        internal fun fraRåfelter(
            mottaker: Mottaker,
            method: String,
            path: String,
            query: String?,
            contentType: String?,
            body: RequestBody,
        ): Skrivekall? = try {
            Skrivekall(
                mottaker, Skrivemetode.valueOf(method.trim().uppercase()), RelativePath.fra(path),
                QueryString.fraValgfri(query), contentType?.let { MediaType.parseMediaType(it.trim()) }, body,
            )
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

@JvmInline
value class Fødselsår(val verdi: Int)

sealed interface Fødselsårsendring : Bestillingshandling {
    val personId: PoppPersonIdValue
    val tidligereFødselsår: Fødselsår?

    data class Registrer(
        override val personId: PoppPersonIdValue,
        override val tidligereFødselsår: Fødselsår?,
        val nyttFødselsår: Fødselsår,
        val master: String,
        val opprettetRegistrert: String,
        val opprettetSystemKilde: String,
        val opprettetKilde: String,
    ) : Fødselsårsendring

    data class Ugyldiggjør(
        override val personId: PoppPersonIdValue,
        override val tidligereFødselsår: Fødselsår?,
        val endringId: Long,
    ) : Fødselsårsendring {
        init {
            require(endringId > 0) { "Ugyldig fødselsår-endrings-ID" }
        }
    }
}

class LagretSkrivekall internal constructor(
    val json: String,
    val validert: Skrivekall,
    val begrunnelse: Begrunnelse?,
    val handling: Bestillingshandling,
) {
    override fun equals(other: Any?): Boolean = other is LagretSkrivekall && json == other.json
    override fun hashCode(): Int = json.hashCode()
}
