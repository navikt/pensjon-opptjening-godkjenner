package no.nav.pensjonopptjening.godkjenning.bestilling.web

import io.swagger.v3.oas.annotations.Operation
import jakarta.servlet.http.HttpServletRequest
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Bestill
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Mottaker
import no.nav.pensjonopptjening.godkjenning.bestilling.persistence.SkrivekallJson
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import no.nav.security.token.support.core.api.Protected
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
    ): ResponseEntity<out BestillingsmottakSvar> =
        mottaBestilling(bestill, skrivekallJson, kaller, request, POPP_PREFIKS, Mottaker.POPP, body, "Ugyldig POPP-kall")
}
