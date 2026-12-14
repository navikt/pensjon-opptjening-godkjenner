package no.nav.pensjonopptjening.godkjenning.bestilling.web

import io.swagger.v3.oas.annotations.Operation
import jakarta.servlet.http.HttpServletRequest
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Bestill
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Mottaker
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.SkrivekallJson
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

private const val OMSORG_PREFIKS = "/omsorg"

@RestController
@Protected
@RequestMapping("$OMSORG_PREFIKS/{target}")
class OmsorgMottakController(
    private val bestill: Bestill,
    private val skrivekallJson: SkrivekallJson,
) {
    @RequestMapping("/**")
    @Operation(summary = "Opprett en bestilling for et Omsorg-kall")
    fun motta(
        kaller: Kaller,
        @PathVariable target: String,
        request: HttpServletRequest,
        @RequestBody(required = false) body: ByteArray?,
    ): ResponseEntity<out BestillingsmottakSvar> {
        val mottaker = finnMottaker(target)
            ?: return jsonSvar(HttpStatus.BAD_REQUEST, BestillingsmottakSvar.UgyldigForespørsel("Ukjent omsorgstjeneste"))

        val skrivekall = when (val tolkning = TolkningAvSkrivekall.fraForespørsel(request, "$OMSORG_PREFIKS/$target", mottaker, body)) {
            is TolkningAvSkrivekall.Gyldig -> tolkning.kall
            TolkningAvSkrivekall.ManglerMottakersti, TolkningAvSkrivekall.UgyldigForespørsel ->
                return jsonSvar(HttpStatus.BAD_REQUEST, BestillingsmottakSvar.UgyldigForespørsel("Ugyldig forespørsel"))
        }

        val opprettet = bestill.opprett(kaller, skrivekallJson.lagre(skrivekall))
        return jsonSvar(
            HttpStatus.ACCEPTED,
            BestillingsmottakSvar.BestillingOpprettet(
                bestillingId = opprettet.id,
                status = opprettet.status.name,
                message = "Kallet venter på godkjenning",
            ),
        )
    }

    private fun finnMottaker(mottakersegment: String): Mottaker? = when (mottakersegment.lowercase()) {
        "bestem" -> Mottaker.OMSORG_BESTEM
        "start-innlesning" -> Mottaker.OMSORG_START_INNLESNING
        "hjelpestonad" -> Mottaker.OMSORG_HJELPESTONAD
        else -> null
    }

    private fun <T : BestillingsmottakSvar> jsonSvar(status: HttpStatus, svar: T): ResponseEntity<T> =
        ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(svar)
}
