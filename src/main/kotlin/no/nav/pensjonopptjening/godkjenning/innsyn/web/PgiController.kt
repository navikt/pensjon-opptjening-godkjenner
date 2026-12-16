package no.nav.pensjonopptjening.godkjenning.innsyn.web

import com.fasterxml.jackson.annotation.JsonProperty
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import no.nav.pensjonopptjening.godkjenning.innsyn.application.PoppInnsynUtfører
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.År
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.RessursId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Ressurstype
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode

@RestController
@Protected
@RequestMapping("/api/pgi")
class PgiController(
    private val utfører: PoppInnsynUtfører,
) {
    @PostMapping("/hent", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun hentÅr(
        kaller: Kaller,
        @Valid @RequestBody request: PgiHentRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val fnr = request.fnr
        val begrunnelse = Begrunnelse.fra(request.begrunnelse)
        val funksjon = if (request.lagre) Innsynsfunksjon.PGI_HENT_LAGRE else Innsynsfunksjon.PGI_HENT_KUN_LES
        return utfører.utfør(
            kaller = kaller,
            funksjon = funksjon,
            subjekt = InnsynsSubjekt.Fnr(fnr),
            begrunnelse = begrunnelse,
            erVellykket = { json -> request.lagre || json.erIkkeFalse("success") },
        ) { popp, mål ->
            popp.postJson(mål, "/pgi/hent/inntektsar", mapOf("fnr" to fnr.value, "ar" to request.år.value, "lagre" to request.lagre))
        }.tilResponseEntity()
    }

    @PostMapping("/synkronisering/sjekk", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun synkroniseringSjekk(
        kaller: Kaller,
        @Valid @RequestBody request: PgiPersonÅrRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val fnr = request.fnr
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PGI_SYNKRONISERING_SJEKK,
            subjekt = InnsynsSubjekt.Fnr(fnr),
        ) { popp, mål ->
            popp.postJson(mål, "/pgi-synkronisering/person/sjekk", mapOf("fnr" to fnr.value, "ar" to request.år.value))
        }.tilResponseEntity()
    }

    @PostMapping("/synkronisering/hentlogg", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun synkroniseringHentLogg(
        kaller: Kaller,
        @Valid @RequestBody request: PgiPersonÅrRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val fnr = request.fnr
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PGI_SYNKRONISERING_HENTLOGG_PERSON,
            subjekt = InnsynsSubjekt.Fnr(fnr),
        ) { popp, mål ->
            popp.postJson(mål, "/pgi-synkronisering/person/synkroniseringslogg", mapOf("fnr" to fnr.value, "ar" to request.år.value))
        }.tilResponseEntity()
    }

    @PostMapping("/synkronisering/oppfolging/leggtil", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun oppfolgingLeggTil(
        kaller: Kaller,
        @Valid @RequestBody request: PgiOppfolgingLeggTilRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val fnr = request.fnr
        val begrunnelse = Begrunnelse.fra(request.begrunnelse)
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PGI_OPPFOLGING_LEGGTIL,
            subjekt = InnsynsSubjekt.Fnr(fnr),
            begrunnelse = begrunnelse,
            erVellykket = { json -> json.erIkkeFalse("suksess") },
        ) { popp, mål ->
            popp.postJson(mål, "/pgi-synkronisering/oppfolging/leggtil", mapOf("fnr" to fnr.value, "ar" to request.år.value))
        }.tilResponseEntity()
    }

    @PostMapping("/feilet/sett-status", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun feiletSettStatus(
        kaller: Kaller,
        @Valid @RequestBody request: PgiFeilinfoSettStatusRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val fnr = request.fnr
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
                mapOf("fnr" to fnr.value, "ar" to request.år.value, "status" to request.status.name, "begrunnelse" to begrunnelse.value),
            )
        }.tilResponseEntity()
    }

    @GetMapping("/hendelse", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun hentHendelse(
        kaller: Kaller,
        @RequestParam sekvensnummer: Long,
    ): ResponseEntity<out PoppInnsynSvar> {
        require(sekvensnummer >= 0) { "Ugyldig sekvensnummer" }
        return hent(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PGI_HENDELSE_HENT,
            poppSti = "/pgi/sekvensnummer/hent-hendelse?sekvensnummer=$sekvensnummer",
            subjekt = ressurs("PGI_HENDELSE", sekvensnummer),
        )
    }

    @GetMapping("/feilet", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun listFeilede(kaller: Kaller): ResponseEntity<out PoppInnsynSvar> =
        hent(kaller, Innsynsfunksjon.PGI_FEILET_LIST, "/pgi/feilet/list")

    @GetMapping("/feilet/handling", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun listFeiletHandlinger(kaller: Kaller): ResponseEntity<out PoppInnsynSvar> =
        hent(kaller, Innsynsfunksjon.PGI_FEILET_HANDLING_LIST, "/pgi/feilet/handling")

    @GetMapping("/status", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun hentStatus(kaller: Kaller): ResponseEntity<out PoppInnsynSvar> =
        hent(kaller, Innsynsfunksjon.PGI_STATUS, "/pgi/status")

    @GetMapping("/synkronisering/status", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun hentSynkroniseringStatus(kaller: Kaller): ResponseEntity<out PoppInnsynSvar> =
        hent(kaller, Innsynsfunksjon.PGI_SYNKRONISERING_STATUS, "/pgi-synkronisering/status")

    @GetMapping("/synkronisering/oppfolging", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun listOppfolging(kaller: Kaller): ResponseEntity<out PoppInnsynSvar> =
        hent(kaller, Innsynsfunksjon.PGI_OPPFOLGING_LIST, "/pgi-synkronisering/oppfolging")

    @GetMapping("/synkronisering/oppfolging/handling", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun listOppfolgingHandlinger(kaller: Kaller): ResponseEntity<out PoppInnsynSvar> =
        hent(kaller, Innsynsfunksjon.PGI_OPPFOLGING_HANDLING_LIST, "/pgi-synkronisering/oppfolging/handling")

    @GetMapping("/endringslogg/feilinfo", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun hentEndringsloggFeilinfo(
        kaller: Kaller,
        @RequestParam feilinfoId: Long,
    ): ResponseEntity<out PoppInnsynSvar> = hent(
        kaller = kaller,
        funksjon = Innsynsfunksjon.PGI_ENDRINGSLOGG_HENT,
        poppSti = "/endringslogg/pgi-feilinfo?feilinfoId=$feilinfoId",
        subjekt = ressurs("PGI_FEILINFO", feilinfoId),
    )

    @GetMapping("/endringslogg/oppfolging", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun hentEndringsloggOppfolging(
        kaller: Kaller,
        @RequestParam oppfolgingId: Long,
    ): ResponseEntity<out PoppInnsynSvar> = hent(
        kaller = kaller,
        funksjon = Innsynsfunksjon.PGI_ENDRINGSLOGG_HENT,
        poppSti = "/endringslogg/pgi-oppfolging?oppfolgingId=$oppfolgingId",
        subjekt = ressurs("PGI_OPPFOLGING", oppfolgingId),
    )

    @PostMapping("/feilet/handling/utfor", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun feiletUtforHandling(
        kaller: Kaller,
        @Valid @RequestBody request: PgiFeiletUtforHandlingRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val begrunnelse = Begrunnelse.fra(request.begrunnelse)
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PGI_FEILET_UTFOR_HANDLING,
            subjekt = ressurs("PGI_FEILINFO", request.id),
            begrunnelse = begrunnelse,
            erVellykket = { json -> json.erIkkeFalse("success") },
        ) { popp, mål ->
            popp.postJson(
                mål,
                "/pgi/feilet/handling/utfor",
                mapOf("id" to request.id, "handling" to request.handling, "informasjon" to begrunnelse.value),
            )
        }.tilResponseEntity()
    }

    @PostMapping("/synkronisering/oppfolging/handling/utfor", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun oppfolgingUtforHandling(
        kaller: Kaller,
        @Valid @RequestBody request: PgiOppfolgingUtforHandlingRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val begrunnelse = Begrunnelse.fra(request.begrunnelse)
        val payload = buildMap<String, Any> {
            put("oppfolgingId", request.oppfolgingId)
            put("handling", request.handling)
            if (request.informasjon != null) put("informasjon", request.informasjon)
        }
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PGI_OPPFOLGING_UTFOR_HANDLING,
            subjekt = ressurs("PGI_OPPFOLGING", request.oppfolgingId),
            begrunnelse = begrunnelse,
            erVellykket = { json -> json.erIkkeFalse("suksess") },
        ) { popp, mål ->
            popp.postJson(mål, "/pgi-synkronisering/oppfolging/handling/utfor", payload)
        }.tilResponseEntity()
    }

    @PostMapping("/sekvensnummer/sett", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun settSekvensnummer(
        kaller: Kaller,
        @Valid @RequestBody request: PgiSekvensnummerSettRequest,
    ): ResponseEntity<out PoppInnsynSvar> = postDriftsendring(
        kaller = kaller,
        funksjon = Innsynsfunksjon.PGI_SEKVENSNUMMER_SETT,
        begrunnelse = request.begrunnelse,
        poppSti = "/pgi/sekvensnummer/sett",
        payload = mapOf("dato" to request.dato),
    )

    @PostMapping("/sekvensnummer/sett-forste", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun settForsteSekvensnummer(
        kaller: Kaller,
        @Valid @RequestBody request: PgiSekvensnummerSettForsteRequest,
    ): ResponseEntity<out PoppInnsynSvar> = postDriftsendring(
        kaller = kaller,
        funksjon = Innsynsfunksjon.PGI_SEKVENSNUMMER_SETT_FORSTE,
        begrunnelse = request.begrunnelse,
        poppSti = "/pgi/sekvensnummer/sett-forste",
        payload = mapOf("resetSekvensnummer" to request.resetSekvensnummer),
    )

    @PostMapping("/sekvensnummer/slett", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun slettSekvensnummer(
        kaller: Kaller,
        @Valid @RequestBody request: PgiBegrunnelseRequest,
    ): ResponseEntity<out PoppInnsynSvar> = postDriftsendring(
        kaller = kaller,
        funksjon = Innsynsfunksjon.PGI_SEKVENSNUMMER_SLETT,
        begrunnelse = request.begrunnelse,
        poppSti = "/pgi/sekvensnummer/slett",
        payload = mapOf("slettSekvensnummer" to true),
    )

    @PostMapping("/sekvensnummer/oppdater-status", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun oppdaterSekvensnummerStatus(
        kaller: Kaller,
        @Valid @RequestBody request: PgiStatusEndringRequest,
    ): ResponseEntity<out PoppInnsynSvar> = postDriftsendring(
        kaller = kaller,
        funksjon = Innsynsfunksjon.PGI_SEKVENSNUMMER_OPPDATER_STATUS,
        begrunnelse = request.begrunnelse,
        poppSti = "/pgi/sekvensnummer/oppdater-status",
        payload = mapOf("status" to request.status),
    )

    @PostMapping("/synkronisering/id/sett", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun settSynkroniserFraId(
        kaller: Kaller,
        @Valid @RequestBody request: PgiSynkroniseringSettIdRequest,
    ): ResponseEntity<out PoppInnsynSvar> = postDriftsendring(
        kaller = kaller,
        funksjon = Innsynsfunksjon.PGI_SYNKRONISERING_SETT_ID,
        begrunnelse = request.begrunnelse,
        poppSti = "/pgi-synkronisering/id/sett-id",
        payload = mapOf("synkroniserFraId" to request.synkroniserFraId),
    )

    @PostMapping("/synkronisering/id/oppdater-status", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun oppdaterSynkroniseringStatus(
        kaller: Kaller,
        @Valid @RequestBody request: PgiStatusEndringRequest,
    ): ResponseEntity<out PoppInnsynSvar> = postDriftsendring(
        kaller = kaller,
        funksjon = Innsynsfunksjon.PGI_SYNKRONISERING_OPPDATER_STATUS,
        begrunnelse = request.begrunnelse,
        poppSti = "/pgi-synkronisering/id/sett-tilstand",
        payload = mapOf("status" to request.status),
    )

    private fun hent(
        kaller: Kaller,
        funksjon: Innsynsfunksjon,
        poppSti: String,
        subjekt: InnsynsSubjekt? = null,
    ): ResponseEntity<out PoppInnsynSvar> = utfører.utfør(
        kaller = kaller,
        funksjon = funksjon,
        subjekt = subjekt,
    ) { popp, mål ->
        popp.hentJson(mål, poppSti)
    }.tilResponseEntity()

    private fun postDriftsendring(
        kaller: Kaller,
        funksjon: Innsynsfunksjon,
        begrunnelse: String,
        poppSti: String,
        payload: Map<String, Any>,
    ): ResponseEntity<out PoppInnsynSvar> = utfører.utfør(
        kaller = kaller,
        funksjon = funksjon,
        begrunnelse = Begrunnelse.fra(begrunnelse),
    ) { popp, mål ->
        popp.postJson(mål, poppSti, payload)
    }.tilResponseEntity()

    private fun ressurs(type: String, id: Long): InnsynsSubjekt.Ressurs =
        InnsynsSubjekt.Ressurs(Ressurstype.fra(type), RessursId.fra(id.toString()))

    private fun JsonNode.erIkkeFalse(felt: String): Boolean =
        get(felt)?.takeIf { it.isBoolean }?.booleanValue() != false
}

enum class PgiFeilinfoStatus {
    FEILET,
    FALSK_ID,
}

data class PgiHentRequest(
    val fnr: FnrValue,
    @field:JsonProperty("ar") @param:JsonProperty("ar") val år: År,
    val lagre: Boolean,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
)

data class PgiPersonÅrRequest(
    val fnr: FnrValue,
    @field:JsonProperty("ar") @param:JsonProperty("ar") val år: År,
)

data class PgiOppfolgingLeggTilRequest(
    val fnr: FnrValue,
    @field:JsonProperty("ar") @param:JsonProperty("ar") val år: År,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
)

data class PgiFeilinfoSettStatusRequest(
    val fnr: FnrValue,
    @field:JsonProperty("ar") @param:JsonProperty("ar") val år: År,
    val status: PgiFeilinfoStatus,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
)

data class PgiFeiletUtforHandlingRequest(
    val id: Long,
    @field:NotBlank val handling: String,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
)

data class PgiOppfolgingUtforHandlingRequest(
    val oppfolgingId: Long,
    @field:NotBlank val handling: String,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
    val informasjon: String? = null,
)

data class PgiSekvensnummerSettRequest(
    @field:NotBlank val dato: String,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
)

data class PgiSekvensnummerSettForsteRequest(
    val resetSekvensnummer: Boolean = false,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
)

data class PgiBegrunnelseRequest(
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
)

data class PgiStatusEndringRequest(
    @field:NotBlank val status: String,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
)

data class PgiSynkroniseringSettIdRequest(
    val synkroniserFraId: Long,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
)
