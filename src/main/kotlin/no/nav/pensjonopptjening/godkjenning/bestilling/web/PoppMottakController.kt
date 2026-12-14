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
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

private const val POPP_PREFIKS = "/popp"

@RestController
@Protected
@RequestMapping(POPP_PREFIKS)
class PoppMottakController(
    private val bestill: Bestill,
    private val skrivekallJson: SkrivekallJson,
) {
    @RequestMapping("/**")
    @Operation(summary = "Opprett en bestilling for et POPP-kall")
    fun motta(
        kaller: Kaller,
        request: HttpServletRequest,
        @RequestBody(required = false) body: ByteArray?,
    ): ResponseEntity<out BestillingsmottakSvar> {
        val skrivekall = when (val tolkning = TolkningAvSkrivekall.fraForespørsel(request, POPP_PREFIKS, Mottaker.POPP, body)) {
            is TolkningAvSkrivekall.Gyldig -> tolkning.kall
            TolkningAvSkrivekall.ManglerMottakersti -> return jsonSvar(HttpStatus.BAD_REQUEST, BestillingsmottakSvar.UgyldigForespørsel("Ugyldig POPP-path"))
            TolkningAvSkrivekall.UgyldigForespørsel -> return jsonSvar(HttpStatus.BAD_REQUEST, BestillingsmottakSvar.UgyldigForespørsel("Ugyldig POPP-kall"))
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

    private fun <T : BestillingsmottakSvar> jsonSvar(status: HttpStatus, svar: T): ResponseEntity<T> =
        ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(svar)
}
