package no.nav.pensjonopptjening.godkjenning.shared.security

import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.security.token.support.spring.SpringTokenValidationContextHolder

/** Holder brukeridentiteten sammen med opphavet, slik at brukstilfellet ikke må sette sammen disse fra separate kilder. */
data class Kaller(
    val actor: Navident,
    val opphav: Opphav,
    val handlingId: String? = null,
)

sealed interface Kallerutfall<out T> {
    data class Funnet<T>(val verdi: T) : Kallerutfall<T>

    /** Tokenet mangler eller har ikke brukeridentitet. Mappes til 401. */
    data object ManglerIdentitet : Kallerutfall<Nothing>

    /** Tokenet mangler gyldig miljøscope eller klient-ID for et tillatt miljø. Mappes til 403. */
    data object IkkeAutorisert : Kallerutfall<Nothing>
}

/** Leser `scp`, `azp` og NAVident fra validert token på ett sted, slik at controllere mottar ferdig [Kaller] eller [Opphav]. */
class Kallerkontekst(private val kallerkatalog: Kallerkatalog) {
    private val tokenContext = SpringTokenValidationContextHolder()

    fun opphav(): Kallerutfall<Opphav> {
        val claims = tokenContext.validerteKallerclaims() ?: return Kallerutfall.ManglerIdentitet
        val opphav = kallerkatalog.opphav(claims.scope, claims.klientId) ?: return Kallerutfall.IkkeAutorisert
        return Kallerutfall.Funnet(opphav)
    }

    fun kaller(): Kallerutfall<Kaller> {
        val actor = actor() ?: return Kallerutfall.ManglerIdentitet
        return when (val opphav = opphav()) {
            is Kallerutfall.Funnet -> Kallerutfall.Funnet(Kaller(actor, opphav.verdi))
            Kallerutfall.ManglerIdentitet -> Kallerutfall.ManglerIdentitet
            Kallerutfall.IkkeAutorisert -> Kallerutfall.IkkeAutorisert
        }
    }

    /** Avvisning kastes som [Kalleravvisning], som `ExceptionHandler` mapper til 401 eller 403. */
    fun krevOpphav(): Opphav = opphav().krev()

    fun krevKaller(): Kaller = kaller().krev()

    private fun <T> Kallerutfall<T>.krev(): T = when (this) {
        is Kallerutfall.Funnet -> verdi
        Kallerutfall.ManglerIdentitet -> throw Kalleravvisning.ManglerIdentitet()
        Kallerutfall.IkkeAutorisert -> throw Kalleravvisning.IkkeAutorisert()
    }

    private fun actor(): Navident? {
        val claims = tokenContext.validerteKallerclaims() ?: return null
        return sequenceOf(claims.navident, claims.alternativNavident).firstNotNullOfOrNull { it?.trim()?.let(Navident::fraEllerNull) }
    }
}
