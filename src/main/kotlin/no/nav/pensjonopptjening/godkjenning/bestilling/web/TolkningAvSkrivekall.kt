package no.nav.pensjonopptjening.godkjenning.bestilling.web

import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import jakarta.servlet.http.HttpServletRequest
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Bestill
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Mottaker
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Skrivekall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsgrunnlag
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity

internal fun mottaBestilling(
    bestill: Bestill,
    kaller: Kaller,
    request: HttpServletRequest,
    ruteprefiks: String,
    mottaker: Mottaker,
    body: ByteArray?,
    feilmelding: String,
): ResponseEntity<out BestillingsmottakSvar> {
    val skrivekall = tolkSkrivekall(request, ruteprefiks, mottaker, body)
        ?: return jsonSvar(HttpStatus.BAD_REQUEST, BestillingsmottakSvar.UgyldigForespørsel(feilmelding))

    val begrunnelse = Begrunnelse.fraEllerNull(request.getHeader("Nav-Begrunnelse"))
        ?: return jsonSvar(
            HttpStatus.BAD_REQUEST,
            BestillingsmottakSvar.UgyldigForespørsel("Begrunnelse er påkrevd (1–${Begrunnelse.MAKS_LENGDE} tegn)"),
        )
    val opprettet = bestill.opprett(kaller, Bestillingsgrunnlag(begrunnelse, skrivekall))
    return jsonSvar(
        HttpStatus.ACCEPTED,
        BestillingsmottakSvar.BestillingOpprettet(
            bestillingId = opprettet.id,
            status = opprettet.status.name,
            message = "Kallet venter på godkjenning",
        ),
    )
}

internal fun <T : BestillingsmottakSvar> jsonSvar(status: HttpStatus, svar: T): ResponseEntity<T> =
    ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(svar)

private fun tolkSkrivekall(
    request: HttpServletRequest,
    ruteprefiks: String,
    mottaker: Mottaker,
    body: ByteArray?,
): Skrivekall? {
    val fulltRuteprefiks = request.contextPath + ruteprefiks
    val forespørselssti = request.requestURI
    if (!forespørselssti.startsWith("$fulltRuteprefiks/") || forespørselssti == "$fulltRuteprefiks/") return null

    return Skrivekall.fraRåfelter(
        mottaker = mottaker,
        method = request.method,
        path = forespørselssti.removePrefix(fulltRuteprefiks),
        query = request.queryString,
        contentType = request.getHeader(HttpHeaders.CONTENT_TYPE),
        body = if (body == null) RequestBody.Empty else RequestBody.Bytes(body),
    )
}
