package no.nav.pensjonopptjening.godkjenning.bestilling.web

import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Bestill
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsgrunnlag
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Fødselsår
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Fødselsårsendring
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@Protected
@RequestMapping("/api/person/{personId}/foedselsaar")
class FoedselsaarController(private val bestill: Bestill) {
    @PostMapping
    fun opprett(
        kaller: Kaller,
        @PathVariable personId: String,
        @Valid @RequestBody request: FoedselsaarEndringRequest,
    ): ResponseEntity<BestillingsmottakSvar.BestillingOpprettet> {
        val endring = Fødselsårsendring.Registrer(
            personId = PoppPersonIdValue.fra(personId),
            tidligereFødselsår = request.tidligereFoedselsaar?.let(::Fødselsår),
            nyttFødselsår = Fødselsår(request.foedselsaar),
            master = request.master,
            opprettetRegistrert = request.opprettetRegistrert,
            opprettetSystemKilde = request.opprettetSystemKilde,
            opprettetKilde = request.opprettetKilde,
        )
        return send(kaller, request.begrunnelse, endring)
    }

    @DeleteMapping("/{id}")
    fun ugyldiggjør(
        kaller: Kaller,
        @PathVariable personId: String,
        @PathVariable id: Long,
        @Valid @RequestBody request: UgyldiggjørFødselsår,
    ): ResponseEntity<BestillingsmottakSvar.BestillingOpprettet> {
        val endring = Fødselsårsendring.Ugyldiggjør(
            PoppPersonIdValue.fra(personId), request.tidligereFoedselsaar?.let(::Fødselsår), id,
        )
        return send(kaller, request.begrunnelse, endring)
    }

    private fun send(kaller: Kaller, begrunnelse: String, endring: Fødselsårsendring): ResponseEntity<BestillingsmottakSvar.BestillingOpprettet> {
        val ny = bestill.opprett(kaller, Bestillingsgrunnlag(Begrunnelse.fra(begrunnelse), endring))
        return jsonSvar(HttpStatus.ACCEPTED, BestillingsmottakSvar.BestillingOpprettet(ny.id, ny.status.name, "Sendt til godkjenning"))
    }
}

data class UgyldiggjørFødselsår(
    @field:NotBlank @field:Size(max = Begrunnelse.MAKS_LENGDE) val begrunnelse: String,
    val tidligereFoedselsaar: Int? = null,
)

data class FoedselsaarEndringRequest(
    val foedselsaar: Int,
    val tidligereFoedselsaar: Int? = null,
    @field:NotBlank val master: String,
    @field:NotBlank val opprettetRegistrert: String,
    @field:NotBlank val opprettetSystemKilde: String,
    val opprettetKilde: String,
    @field:NotBlank @field:Size(max = Begrunnelse.MAKS_LENGDE) val begrunnelse: String,
)
