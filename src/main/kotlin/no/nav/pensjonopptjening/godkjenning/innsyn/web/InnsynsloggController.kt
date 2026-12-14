package no.nav.pensjonopptjening.godkjenning.innsyn.web

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Duration
import java.time.Instant
import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjektType
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynshendelse
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynslogg
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsressurs
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.KorrelasjonsId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Personreferanse
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.RessursId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Ressurstype
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Uttrekksomfang
import no.nav.pensjonopptjening.godkjenning.innsyn.persistence.InnsynsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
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
    ): ResponseEntity<InnsynsloggRegistrert> {
        val korrelasjonsId = NavCallId.fraHeader(råNavCallId)?.tilKorrelasjonsId()
            ?: KorrelasjonsId.fra(UUID.randomUUID().toString())
        val logg = repository.lagre(
            Innsynslogg.Ny(
                actor = kaller.actor,
                hendelse = request.tilHendelse(),
                korrelasjonsId = korrelasjonsId,
            ),
            kaller.opphav,
        )
        return ResponseEntity.status(HttpStatus.CREATED).body(InnsynsloggRegistrert(logg.toDto()))
    }

    @GetMapping
    fun finn(
        kaller: Kaller,
        @RequestParam fra: Instant,
        @RequestParam til: Instant,
        @RequestParam(required = false) actor: String?,
        @RequestParam(required = false) subjekt: String?,
        @RequestParam(required = false) subjektType: String?,
        @RequestParam(defaultValue = "100") limit: Int,
    ): ResponseEntity<InnsynsloggListe> {
        require(til.isAfter(fra) && Duration.between(fra, til) <= Duration.ofDays(366) && limit in 1..1000) {
            "Ugyldig rapportintervall eller grense"
        }
        val valgtSubjektType = subjektType?.let { navn ->
            requireNotNull(InnsynsSubjektType.fraNavnEllerNull(navn)) { "Ugyldig subjekt-type" }
        }
        val logger = repository.finn(kaller.opphav.miljø, fra, til, actor?.trim(), subjekt?.trim(), valgtSubjektType, limit)
        return ResponseEntity.ok(InnsynsloggListe(logger.map { it.toDto() }))
    }

    private fun Innsynslogg.toDto() = InnsynsloggDto(
        id = id.toString(),
        actor = actor.value,
        operasjon = hendelse.operasjon.name,
        funksjon = hendelse.funksjon.value,
        subjekt = hendelse.subjekt?.toDto(),
        begrunnelse = hendelse.begrunnelse?.value,
        korrelasjonsId = korrelasjonsId.value,
        registrertAt = registrertAt,
    )

    private fun InnsynsSubjekt.toDto() = when (this) {
        is InnsynsSubjekt.Person -> InnsynsSubjektDto(InnsynsSubjektType.PERSON.name, ident.value)
        is InnsynsSubjekt.Ressurs -> ressurs.toDto()
        InnsynsSubjekt.IkkePersonbundet -> InnsynsSubjektDto(InnsynsSubjektType.IKKE_PERSONBUNDET.name, null)
    }

    private fun Innsynsressurs.toDto() = when (this) {
        is Innsynsressurs.Person -> InnsynsSubjektDto(InnsynsSubjektType.PERSON.name, ident.value)
        is Innsynsressurs.Behandling -> InnsynsSubjektDto(InnsynsSubjektType.BEHANDLING.name, id.value)
        is Innsynsressurs.Teknisk -> InnsynsSubjektDto(InnsynsSubjektType.TEKNISK.name, id.value, type.value)
    }
}

data class InnsynsloggRegistrert(val innsynslogg: InnsynsloggDto) {
    val type = "INNSYNSLOGG_REGISTRERT"
}

data class InnsynsloggListe(val innsynslogger: List<InnsynsloggDto>) {
    val type = "INNSYNSLOGG_LISTE"
}

data class InnsynsloggDto(
    val id: String,
    val actor: String,
    val operasjon: String,
    val funksjon: String,
    val subjekt: InnsynsSubjektDto?,
    val begrunnelse: String?,
    val korrelasjonsId: String,
    val registrertAt: Instant,
)

data class InnsynsSubjektDto(
    val type: String,
    val verdi: String?,
    val ressurstype: String? = null,
)

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "operasjon")
@JsonSubTypes(
    JsonSubTypes.Type(RegistrerInnsynRequest.Personinnsyn::class, name = "PERSONINNSYN"),
    JsonSubTypes.Type(RegistrerInnsynRequest.Datauttrekk::class, name = "DATAUTTREKK"),
    JsonSubTypes.Type(RegistrerInnsynRequest.AdministrativLesing::class, name = "ADMINISTRATIV_LESING"),
)
sealed interface RegistrerInnsynRequest {
    @get:NotBlank
    @get:Size(max = 100)
    val funksjon: String

    @get:Size(max = 1000)
    val begrunnelse: String?

    data class Personinnsyn(
        override val funksjon: String,
        val subjekt: InnsynsSubjektRequest? = null,
        override val begrunnelse: String? = null,
    ) : RegistrerInnsynRequest

    data class Datauttrekk(
        override val funksjon: String,
        val subjekt: InnsynsSubjektRequest? = null,
        override val begrunnelse: String? = null,
    ) : RegistrerInnsynRequest

    data class AdministrativLesing(
        override val funksjon: String,
        val subjekt: InnsynsSubjektRequest? = null,
        override val begrunnelse: String? = null,
    ) : RegistrerInnsynRequest

    fun tilHendelse(): Innsynshendelse {
        val typedFunksjon = Innsynsfunksjon.fra(funksjon)
        val typedBegrunnelse = begrunnelse?.trim()?.takeIf(String::isNotEmpty)?.let(Begrunnelse::fra)
        return when (this) {
            is Personinnsyn -> {
                val person = requireNotNull(subjekt) { "PERSONINNSYN krever person-subjekt" }.tilPersonreferanse()
                Innsynshendelse.Personinnsyn(typedFunksjon, person, typedBegrunnelse)
            }

            is Datauttrekk -> Innsynshendelse.Datauttrekk(
                typedFunksjon,
                subjekt?.tilUttrekksomfang() ?: Uttrekksomfang.IkkePersonbundet,
                typedBegrunnelse,
            )

            is AdministrativLesing -> Innsynshendelse.AdministrativLesing(
                typedFunksjon,
                subjekt?.tilRessurs(),
                typedBegrunnelse,
            )
        }
    }

    private fun InnsynsSubjektRequest.tilUttrekksomfang(): Uttrekksomfang = when (type) {
        InnsynsSubjektType.PERSON -> Uttrekksomfang.Person(FnrValue.fra(krevVerdi()))
        InnsynsSubjektType.BEHANDLING, InnsynsSubjektType.TEKNISK -> Uttrekksomfang.Ressurs(tilRessurs())
        InnsynsSubjektType.IKKE_PERSONBUNDET -> {
            require(verdi == null) { "IKKE_PERSONBUNDET kan ikke ha verdi" }
            Uttrekksomfang.IkkePersonbundet
        }
    }

    private fun InnsynsSubjektRequest.tilRessurs(): Innsynsressurs = when (type) {
        InnsynsSubjektType.PERSON -> Innsynsressurs.Person(FnrValue.fra(krevVerdi()))
        InnsynsSubjektType.BEHANDLING -> Innsynsressurs.Behandling(RessursId.fra(krevVerdi()))
        InnsynsSubjektType.TEKNISK -> Innsynsressurs.Teknisk(
            Ressurstype.fra(requireNotNull(ressurstype) { "TEKNISK krever ressurstype" }),
            RessursId.fra(krevVerdi()),
        )
        InnsynsSubjektType.IKKE_PERSONBUNDET -> throw IllegalArgumentException("IKKE_PERSONBUNDET er ikke en ressurs")
    }

    private fun InnsynsSubjektRequest.tilPersonreferanse(): Personreferanse = when (type) {
        InnsynsSubjektType.PERSON -> Personreferanse.Fnr(FnrValue.fra(krevVerdi()))
        InnsynsSubjektType.TEKNISK -> {
            require(ressurstype?.trim() == Ressurstype.PERSON_ID.value) { "PERSONINNSYN støtter bare TEKNISK/PERSON_ID" }
            Personreferanse.PoppPersonId(PoppPersonIdValue.fra(krevVerdi()))
        }
        InnsynsSubjektType.BEHANDLING, InnsynsSubjektType.IKKE_PERSONBUNDET ->
            throw IllegalArgumentException("PERSONINNSYN krever PERSON eller TEKNISK/PERSON_ID")
    }

    private fun InnsynsSubjektRequest.krevVerdi(): String =
        requireNotNull(verdi?.trim()?.takeIf(String::isNotEmpty)) { "Subjekt krever verdi" }
}

data class InnsynsSubjektRequest(
    val type: InnsynsSubjektType,
    @field:Size(max = 100) val verdi: String? = null,
    @field:Size(max = 100) val ressurstype: String? = null,
)
