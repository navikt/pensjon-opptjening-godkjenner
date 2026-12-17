package no.nav.pensjonopptjening.godkjenning.innsyn.web

import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Duration
import java.time.Instant
import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjektType
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfeilårsak
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynskall
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynslogg
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsstatus
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsutfall
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.RessursId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Ressurstype
import no.nav.pensjonopptjening.godkjenning.innsyn.persistence.InnsynsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/godkjenning/innsyn")
@Protected
class InnsynsloggController(
    private val repository: InnsynsloggRepository,
) {
    @PostMapping
    fun registrer(
        kaller: Kaller,
        @Valid @RequestBody request: RegistrerInnsynRequest,
        @RequestHeader(name = "Nav-Call-Id", required = false) råNavCallId: String?,
    ): ResponseEntity<InnsynSvar.Registrert> {
        val handlingId = kaller.handlingId
            ?: NavCallId.fraHeader(råNavCallId)?.tilKorrelasjonsId()?.value
            ?: UUID.randomUUID().toString()
        val registrert = repository.registrerKallIntensjon(
            handlingId = handlingId,
            kilde = kaller.opphav,
            actor = kaller.actor,
            funksjon = Innsynsfunksjon.fra(request.funksjon),
            subjekt = request.subjekt?.tilDomene(),
            begrunnelse = request.begrunnelse?.trim()?.takeIf(String::isNotEmpty)?.let(Begrunnelse::fra),
        )
        return ResponseEntity.status(HttpStatus.CREATED).body(InnsynSvar.Registrert(registrert.logg.toDto()))
    }

    @PatchMapping("/{id}")
    fun avslutt(
        kaller: Kaller,
        @PathVariable id: Long,
        @Valid @RequestBody request: AvsluttInnsynRequest,
    ): ResponseEntity<out InnsynSvar> {
        val årsak = when (request.status) {
            AvsluttetInnsynsstatus.FULLFORT -> {
                require(request.feilarsak == null) { "FULLFORT kan ikke ha feilarsak" }
                null
            }

            AvsluttetInnsynsstatus.FEILET -> requireNotNull(request.feilarsak) { "FEILET krever feilarsak" }
        }

        val eksisterende = repository.finnVedId(kaller.opphav.miljø, id)
            ?: return ResponseEntity.status(HttpStatus.NOT_FOUND).body(InnsynSvar.Feil("Innsynslogg ikke funnet"))
        if (!eksisterende.actor.value.equals(kaller.actor.value, ignoreCase = true) || eksisterende.opphav != kaller.opphav) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(InnsynSvar.Feil("Bare aktøren som opprettet innsynet kan avslutte det"))
        }
        val åpentKall = eksisterende.kall.lastOrNull {
            it.utfall == Innsynsutfall.Intensjon && (request.kallId == null || it.kallId == request.kallId)
        } ?: return ResponseEntity.status(HttpStatus.CONFLICT).body(InnsynSvar.Feil("Innsynsloggen er allerede avsluttet"))

        val oppdatert = if (årsak == null) {
            repository.markerKallFullført(id, åpentKall.kallId)
        } else {
            repository.markerKallFeilet(id, åpentKall.kallId, årsak)
        } ?: return ResponseEntity.status(HttpStatus.CONFLICT).body(InnsynSvar.Feil("Innsynsloggen er allerede avsluttet"))

        return ResponseEntity.ok(InnsynSvar.Detalj(oppdatert.toDto()))
    }

    @GetMapping("/{id}")
    fun hent(kaller: Kaller, @PathVariable id: Long): ResponseEntity<out InnsynSvar> {
        val logg = repository.finnVedId(kaller.opphav.miljø, id)
            ?: return ResponseEntity.status(HttpStatus.NOT_FOUND).body(InnsynSvar.Feil("Innsynslogg ikke funnet"))
        return ResponseEntity.ok(InnsynSvar.Detalj(logg.toDto()))
    }

    @GetMapping
    fun finn(
        kaller: Kaller,
        @RequestParam fra: Instant,
        @RequestParam til: Instant,
        @RequestParam(required = false) actor: String?,
        @RequestParam(required = false) subjekt: String?,
        @RequestParam(required = false) subjektType: String?,
        @RequestParam(required = false) status: String?,
        @RequestParam(defaultValue = "100") limit: Int,
    ): ResponseEntity<InnsynsloggListe> {
        require(til.isAfter(fra) && Duration.between(fra, til) <= Duration.ofDays(366) && limit in 1..1000) { "Ugyldig rapportintervall eller grense" }
        val valgtSubjektType = subjektType?.let { navn ->
            requireNotNull(InnsynsSubjektType.fraNavnEllerNull(navn)) { "Ugyldig subjekt-type" }
        }
        val valgtStatus = status?.let { navn ->
            requireNotNull(Innsynsstatus.fraNavnEllerNull(navn)) { "Ugyldig innsynsstatus" }
        }

        val logger = repository.finn(
            kaller.opphav.miljø,
            fra,
            til,
            actor?.trim(),
            subjekt?.trim(),
            valgtSubjektType,
            valgtStatus,
            limit,
        )
        return ResponseEntity.ok(InnsynsloggListe(logger.map { it.toDto() }))
    }

    private fun Innsynslogg.toDto(): InnsynsloggDto = InnsynsloggDto(
        id = id.toString(),
        handlingId = handlingId,
        actor = actor.value,
        subjekt = subjekt?.toDto(),
        begrunnelse = begrunnelse?.value,
        startetAt = startetAt,
        oppdatertAt = oppdatertAt,
        kall = kall.map { it.toDto() },
    )

    private fun Innsynskall.toDto(): InnsynskallDto {
        val [avsluttetAt, feilårsak] = when (val u = utfall) {
            Innsynsutfall.Intensjon -> null to null
            is Innsynsutfall.Fullført -> u.avsluttetAt to null
            is Innsynsutfall.Feilet -> u.avsluttetAt to u.årsak.name
        }
        return InnsynskallDto(
            kallId = kallId,
            funksjon = funksjon.value,
            status = utfall.status.name,
            feilarsak = feilårsak,
            parametere = parametere,
            startetAt = startetAt,
            avsluttetAt = avsluttetAt,
        )
    }

    private fun InnsynsSubjekt.toDto() = when (this) {
        is InnsynsSubjekt.Fnr -> InnsynsSubjektDto(InnsynsSubjektType.FNR.name, ident.value)
        is InnsynsSubjekt.PoppPersonId -> InnsynsSubjektDto(InnsynsSubjektType.PERSON_ID.name, id.value)
        is InnsynsSubjekt.Behandling -> InnsynsSubjektDto(InnsynsSubjektType.BEHANDLING.name, id.value)
        is InnsynsSubjekt.Ressurs -> InnsynsSubjektDto(InnsynsSubjektType.RESSURS.name, id.value, type.value)
    }
}

sealed interface InnsynSvar {
    data class Registrert(val innsynslogg: InnsynsloggDto) : InnsynSvar {
        val type = "INNSYNSLOGG_REGISTRERT"
    }

    data class Detalj(val innsynslogg: InnsynsloggDto) : InnsynSvar {
        val type = "INNSYNSLOGG"
    }

    data class Feil(val message: String) : InnsynSvar
}

data class InnsynsloggListe(val innsynslogger: List<InnsynsloggDto>) {
    val type = "INNSYNSLOGG_LISTE"
}

data class InnsynsloggDto(
    val id: String,
    val handlingId: String,
    val actor: String,
    val subjekt: InnsynsSubjektDto?,
    val begrunnelse: String?,
    val startetAt: Instant,
    val oppdatertAt: Instant,
    val kall: List<InnsynskallDto>,
)

data class InnsynskallDto(
    val kallId: String,
    val funksjon: String,
    val status: String,
    val feilarsak: String?,
    val parametere: Map<String, String>,
    val startetAt: Instant,
    val avsluttetAt: Instant?,
)

data class InnsynsSubjektDto(
    val type: String,
    val verdi: String,
    val ressurstype: String? = null,
)

data class RegistrerInnsynRequest(
    @field:NotBlank @field:Size(max = 100) val funksjon: String,
    @field:Valid val subjekt: InnsynsSubjektRequest? = null,
    @field:Size(max = 1000) val begrunnelse: String? = null,
)

enum class AvsluttetInnsynsstatus {
    FULLFORT,
    FEILET,
}

data class AvsluttInnsynRequest(
    val status: AvsluttetInnsynsstatus,
    val feilarsak: Innsynsfeilårsak? = null,
    val kallId: String? = null,
)

data class InnsynsSubjektRequest(
    val type: InnsynsSubjektType,
    @field:Size(max = 100) val verdi: String? = null,
    @field:Size(max = 100) val ressurstype: String? = null,
) {
    fun tilDomene(): InnsynsSubjekt {
        val trimmetVerdi = requireNotNull(verdi?.trim()?.takeIf(String::isNotEmpty)) { "Subjekt krever verdi" }
        return when (type) {
            InnsynsSubjektType.FNR -> {
                require(ressurstype == null) { "FNR kan ikke ha ressurstype" }
                InnsynsSubjekt.Fnr(FnrValue.fra(trimmetVerdi))
            }

            InnsynsSubjektType.PERSON_ID -> {
                require(ressurstype == null) { "PERSON_ID kan ikke ha ressurstype" }
                InnsynsSubjekt.PoppPersonId(PoppPersonIdValue.fra(trimmetVerdi))
            }

            InnsynsSubjektType.BEHANDLING -> {
                require(ressurstype == null) { "BEHANDLING kan ikke ha ressurstype" }
                InnsynsSubjekt.Behandling(RessursId.fra(trimmetVerdi))
            }

            InnsynsSubjektType.RESSURS -> {
                val trimmetType = requireNotNull(ressurstype?.trim()?.takeIf(String::isNotEmpty)) { "RESSURS krever ressurstype" }
                InnsynsSubjekt.Ressurs(Ressurstype.fra(trimmetType), RessursId.fra(trimmetVerdi))
            }
        }
    }
}
