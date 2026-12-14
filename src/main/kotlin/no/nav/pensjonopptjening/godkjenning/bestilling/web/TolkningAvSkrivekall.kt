package no.nav.pensjonopptjening.godkjenning.bestilling.web

import jakarta.servlet.http.HttpServletRequest
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Mottaker
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Skrivekall
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import org.springframework.http.HttpHeaders

internal sealed interface TolkningAvSkrivekall {
    data class Gyldig(val kall: Skrivekall) : TolkningAvSkrivekall
    data object ManglerMottakersti : TolkningAvSkrivekall
    data object UgyldigForespørsel : TolkningAvSkrivekall

    companion object {
        fun fraForespørsel(
            request: HttpServletRequest,
            ruteprefiks: String,
            mottaker: Mottaker,
            body: ByteArray?,
        ): TolkningAvSkrivekall {
            val fulltRuteprefiks = request.contextPath + ruteprefiks
            val forespørselssti = request.requestURI
            if (forespørselssti == fulltRuteprefiks || forespørselssti == "$fulltRuteprefiks/") return ManglerMottakersti
            if (!forespørselssti.startsWith("$fulltRuteprefiks/")) return UgyldigForespørsel

            val kall = Skrivekall.fraRåfelter(
                mottaker = mottaker,
                method = request.method,
                path = forespørselssti.removePrefix(fulltRuteprefiks),
                query = request.queryString,
                contentType = request.getHeader(HttpHeaders.CONTENT_TYPE),
                body = if (body == null) RequestBody.Empty else RequestBody.Bytes(body),
            ) ?: return UgyldigForespørsel
            return Gyldig(kall)
        }
    }
}
