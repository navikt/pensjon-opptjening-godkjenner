package no.nav.pensjonopptjening.godkjenning.innsyn.web

import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import no.nav.pensjonopptjening.godkjenning.innsyn.application.PoppInnsynUtfører
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.downstream.PoppSvar
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.MediaType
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
class FoedselsaarController(
    private val utfører: PoppInnsynUtfører,
) {
    @PostMapping(consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun opprett(
        kaller: Kaller,
        @PathVariable personId: String,
        @Valid @RequestBody request: FoedselsaarEndringRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val gyldigPersonId = PoppPersonIdValue.fra(personId)
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PERSON_FODSELSAAR_OPPRETT,
            subjekt = InnsynsSubjekt.PoppPersonId(gyldigPersonId),
            begrunnelse = Begrunnelse.fra(request.referanse),
        ) { popp, mål ->
            val svar = popp.postJson(mål, "/person/${gyldigPersonId.value}/foedselsaar", request)
            if (svar is PoppSvar.Ok && !svar.json.isIntegralNumber) PoppSvar.UgyldigSvar else svar
        }.tilResponseEntity()
    }

    @DeleteMapping("/{id}", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun ugyldiggjør(
        kaller: Kaller,
        @PathVariable personId: String,
        @PathVariable id: Long,
    ): ResponseEntity<out PoppInnsynSvar> {
        val gyldigPersonId = PoppPersonIdValue.fra(personId)
        require(id > 0) { "Ugyldig fødselsår-endrings-ID" }
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PERSON_FODSELSAAR_UGYLDIGGJOR,
            subjekt = InnsynsSubjekt.PoppPersonId(gyldigPersonId),
        ) { popp, mål ->
            popp.slett(mål, "/person/${gyldigPersonId.value}/foedselsaar/$id")
        }.tilResponseEntity()
    }
}

data class FoedselsaarEndringRequest(
    val foedselsaar: Int,
    @field:NotBlank val master: String,
    @field:NotBlank val opprettetRegistrert: String,
    @field:NotBlank val opprettetSystemKilde: String,
    val opprettetKilde: String,
    @field:NotBlank @field:Size(max = 1000) val referanse: String,
)
