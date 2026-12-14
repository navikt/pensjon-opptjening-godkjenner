package no.nav.pensjonopptjening.godkjenning.bestilling.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Avstemming
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Avvis
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Bestillingsoppslag
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Godkjenn
import no.nav.pensjonopptjening.godkjenning.bestilling.application.GodkjenningsResultat
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Overstyr
import no.nav.pensjonopptjening.godkjenning.bestilling.application.Utfør
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Avstemmingsutfall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import no.nav.pensjonopptjening.godkjenning.shared.web.Feilsvar
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/godkjenning")
@Protected
@Validated
class BestillingController(
    private val godkjenn: Godkjenn,
    private val utfør: Utfør,
    private val overstyr: Overstyr,
    private val avvis: Avvis,
    private val avstemming: Avstemming,
    private val bestillingsoppslag: Bestillingsoppslag,
    private val bestillingPresenter: BestillingPresenter,
) {

    @GetMapping(produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(operationId = "hentAlleBestillinger", summary = "Hent godkjenningsbestillinger")
    fun listBestillinger(
        opphav: Opphav,
        @RequestParam(defaultValue = "0") @Min(0) side: Int,
        @RequestParam(defaultValue = "20") @Min(1) @Max(100) storrelse: Int,
    ): ResponseEntity<Bestillingsliste> =
        ResponseEntity.ok(Bestillingsliste(bestillingsoppslag.alle(opphav.miljø, side, storrelse).map(bestillingPresenter::tilVisning)))

    @GetMapping("/{id}", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(summary = "Hent bestilling")
    fun hentBestilling(
        opphav: Opphav,
        @PathVariable id: Long,
    ): ResponseEntity<Any> =
        bestillingsoppslag.en(opphav.miljø, id)
            ?.let { ResponseEntity.ok<Any>(Bestillingsdetalj(bestillingPresenter.tilVisning(it))) }
            ?: ResponseEntity.status(HttpStatus.NOT_FOUND).body(Feilsvar("Fant ikke bestilling"))

    @GetMapping("/pending", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(operationId = "hentPendingBestillinger", summary = "Hent ventelisten for bestillinger")
    fun hentVenteliste(opphav: Opphav): ResponseEntity<Bestillingsliste> =
        ResponseEntity.ok(Bestillingsliste(bestillingsoppslag.venter(opphav.miljø).map(bestillingPresenter::tilVisning)))

    @PatchMapping("/{id}/godkjenn")
    @Operation(summary = "Godkjenn bestilling")
    fun godkjennBestilling(kaller: Kaller, @PathVariable id: Long): ResponseEntity<Any> =
        svar(godkjenn.utfør(kaller, id)) { (bestilling, godkjentAt) ->
            GodkjentSvar(id.toString(), godkjentAt, bestilling.status.name)
        }

    @PatchMapping("/{id}/utfor")
    @Operation(operationId = "utforBestilling", summary = "Utfør godkjent bestilling")
    fun utførBestilling(kaller: Kaller, @PathVariable id: Long): ResponseEntity<Any> =
        svar(utfør.utfør(kaller, id)) { bestilling ->
            val utførelse = bestilling.utførelse
            UtførtSvar(id.toString(), kaller.actor.value, utførelse.status.name, (utførelse as? Utførelse.Feilet)?.feil)
        }

    @PatchMapping("/{id}/avstem", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(summary = "Avstem stoppet utførelse")
    fun avstemBestilling(
        kaller: Kaller,
        @PathVariable id: Long,
        @Valid @RequestBody request: AvstemForespørsel,
    ): ResponseEntity<Any> =
        svar(avstemming.avstem(kaller, id, request.utfall, request.begrunnelse)) { bestilling ->
            AvstemtSvar(id.toString(), request.utfall.name, bestilling.utførelse.status.name)
        }

    @PatchMapping("/{id}/overstyr")
    @Operation(summary = "Kjør bestilling umiddelbart (hasteoverstyring)")
    fun overstyrBestilling(
        kaller: Kaller,
        @PathVariable id: Long,
        @Valid @RequestBody request: OverstyrForespørsel,
    ): ResponseEntity<Any> =
        svar(overstyr.utfør(kaller, id, request.begrunnelse)) { bestilling ->
            val utførelse = bestilling.utførelse
            OverstyrtSvar(id.toString(), utførelse.status.name, (utførelse as? Utførelse.Feilet)?.feil)
        }

    @PatchMapping("/{id}/avvis")
    @Operation(summary = "Avvis bestilling")
    fun avvisBestilling(
        kaller: Kaller,
        @PathVariable id: Long,
        @Valid @RequestBody request: AvvisForespørsel,
    ): ResponseEntity<Any> =
        svar(avvis.utfør(kaller, id, request.begrunnelse)) { avvistAt ->
            AvvistSvar(id.toString(), kaller.actor.value, avvistAt, request.begrunnelse)
        }

    private fun <T> svar(resultat: GodkjenningsResultat<T>, okBody: (T) -> Any): ResponseEntity<Any> = when (resultat) {
        is GodkjenningsResultat.Ok -> ResponseEntity.ok(okBody(resultat.data))
        is GodkjenningsResultat.IkkeFunnet -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(Feilsvar(resultat.melding))
        is GodkjenningsResultat.UgyldigTilstand,
        is GodkjenningsResultat.MakerErChecker,
        is GodkjenningsResultat.Utløpt -> ResponseEntity.status(HttpStatus.CONFLICT).body(Feilsvar(resultat.melding))
    }
}

@Schema(name = "OverstyrRequest")
data class OverstyrForespørsel(
    @field:NotBlank(message = "begrunnelse er påkrevd")
    @field:Size(max = 1000, message = "begrunnelse er for lang")
    val begrunnelse: String,
)

@Schema(name = "AvvisRequest")
data class AvvisForespørsel(
    @field:NotBlank(message = "begrunnelse er påkrevd")
    @field:Size(max = 1000, message = "begrunnelse er for lang")
    val begrunnelse: String,
)

@Schema(name = "AvstemRequest")
data class AvstemForespørsel(
    val utfall: Avstemmingsutfall,
    @field:NotBlank(message = "begrunnelse er påkrevd")
    @field:Size(max = 1000, message = "begrunnelse er for lang")
    val begrunnelse: String,
)
