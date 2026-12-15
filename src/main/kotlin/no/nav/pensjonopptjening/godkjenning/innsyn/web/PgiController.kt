package no.nav.pensjonopptjening.godkjenning.innsyn.web

import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import no.nav.pensjonopptjening.godkjenning.innsyn.application.PoppInnsynUtfører
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode

@RestController
@Protected
@RequestMapping("/api/pgi")
class PgiController(
    private val utfører: PoppInnsynUtfører,
) {
    @PostMapping("/hent", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun hentInntektsår(
        kaller: Kaller,
        @Valid @RequestBody request: PgiHentRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val fnr = FnrValue.fra(request.fnr)
        val begrunnelse = Begrunnelse.fra(request.begrunnelse)
        val funksjon = if (request.lagre) Innsynsfunksjon.PGI_HENT_LAGRE else Innsynsfunksjon.PGI_HENT_KUN_LES
        return utfører.utfør(
            kaller = kaller,
            funksjon = funksjon,
            subjekt = InnsynsSubjekt.Fnr(fnr),
            begrunnelse = begrunnelse,
            erVellykket = { json -> request.lagre || json.erIkkeFalse("success") },
        ) { popp, mål ->
            popp.postJson(mål, "/pgi/hent/inntektsar", mapOf("fnr" to fnr.value, "ar" to request.ar, "lagre" to request.lagre))
        }.tilResponseEntity()
    }

    @PostMapping("/synkronisering/sjekk", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun synkroniseringSjekk(
        kaller: Kaller,
        @Valid @RequestBody request: PgiPersonÅrRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val fnr = FnrValue.fra(request.fnr)
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PGI_SYNKRONISERING_SJEKK,
            subjekt = InnsynsSubjekt.Fnr(fnr),
        ) { popp, mål ->
            popp.postJson(mål, "/pgi-synkronisering/person/sjekk", mapOf("fnr" to fnr.value, "ar" to request.ar))
        }.tilResponseEntity()
    }

    @PostMapping("/synkronisering/hentlogg", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun synkroniseringHentLogg(
        kaller: Kaller,
        @Valid @RequestBody request: PgiPersonÅrRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val fnr = FnrValue.fra(request.fnr)
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PGI_SYNKRONISERING_HENTLOGG_PERSON,
            subjekt = InnsynsSubjekt.Fnr(fnr),
        ) { popp, mål ->
            popp.postJson(mål, "/pgi-synkronisering/person/synkroniseringslogg", mapOf("fnr" to fnr.value, "ar" to request.ar))
        }.tilResponseEntity()
    }

    @PostMapping("/synkronisering/oppfolging/leggtil", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun oppfolgingLeggTil(
        kaller: Kaller,
        @Valid @RequestBody request: PgiOppfolgingLeggTilRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val fnr = FnrValue.fra(request.fnr)
        val begrunnelse = Begrunnelse.fra(request.begrunnelse)
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PGI_OPPFOLGING_LEGGTIL,
            subjekt = InnsynsSubjekt.Fnr(fnr),
            begrunnelse = begrunnelse,
            erVellykket = { json -> json.erIkkeFalse("suksess") },
        ) { popp, mål ->
            popp.postJson(mål, "/pgi-synkronisering/oppfolging/leggtil", mapOf("fnr" to fnr.value, "ar" to request.ar))
        }.tilResponseEntity()
    }

    @PostMapping("/feilet/sett-status", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun feiletSettStatus(
        kaller: Kaller,
        @Valid @RequestBody request: PgiFeilinfoSettStatusRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val fnr = FnrValue.fra(request.fnr)
        val begrunnelse = Begrunnelse.fra(request.begrunnelse)
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PGI_FEILINFO_SETT_STATUS,
            subjekt = InnsynsSubjekt.Fnr(fnr),
            begrunnelse = begrunnelse,
            erVellykket = { json -> json.erIkkeFalse("success") },
        ) { popp, mål ->
            popp.postJson(
                mål,
                "/pgi/feilet/status",
                mapOf("fnr" to fnr.value, "ar" to request.ar, "status" to request.status.name, "begrunnelse" to begrunnelse.value),
            )
        }.tilResponseEntity()
    }

    private fun JsonNode.erIkkeFalse(felt: String): Boolean =
        get(felt)?.takeIf { it.isBoolean }?.booleanValue() != false
}

enum class PgiFeilinfoStatus {
    FEILET,
    FALSK_ID,
}

data class PgiHentRequest(
    @field:Pattern(regexp = "[0-9]{11}") val fnr: String,
    @field:Min(1901) @field:Max(2099) val ar: Int,
    val lagre: Boolean,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
)

data class PgiPersonÅrRequest(
    @field:Pattern(regexp = "[0-9]{11}") val fnr: String,
    @field:Min(1901) @field:Max(2099) val ar: Int,
)

data class PgiOppfolgingLeggTilRequest(
    @field:Pattern(regexp = "[0-9]{11}") val fnr: String,
    @field:Min(1901) @field:Max(2099) val ar: Int,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
)

data class PgiFeilinfoSettStatusRequest(
    @field:Pattern(regexp = "[0-9]{11}") val fnr: String,
    @field:Min(1901) @field:Max(2099) val ar: Int,
    val status: PgiFeilinfoStatus,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
)
