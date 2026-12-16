package no.nav.pensjonopptjening.godkjenning.innsyn.web

import com.fasterxml.jackson.annotation.JsonProperty
import jakarta.validation.Valid
import no.nav.pensjonopptjening.godkjenning.innsyn.application.PoppInnsynUtfører
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.År
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.shared.downstream.PoppSvar
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@Protected
@RequestMapping("/api/inntekt")
class InntektController(
    private val utfører: PoppInnsynUtfører,
) {
    @PostMapping("/hent", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun hentInntektsgrunnlag(
        kaller: Kaller,
        @Valid @RequestBody request: InntektHentRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val fnr = request.fnr
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.INNTEKT_HENT,
            subjekt = InnsynsSubjekt.Fnr(fnr),
        ) { popp, mål ->
            val svar = popp.postJson(mål, "/inntekt/hentgrunnlag", mapOf("fnr" to fnr.value, "fomAr" to request.år.value, "tomAr" to request.år.value))
            if (svar is PoppSvar.Ok && svar.json.get("inntekter")?.isArray != true) PoppSvar.UgyldigSvar else svar
        }.tilResponseEntity()
    }
}

data class InntektHentRequest(
    val fnr: FnrValue,
    @field:JsonProperty("ar") @param:JsonProperty("ar") val år: År,
)
