package no.nav.pensjonopptjening.godkjenning.bestilling.web

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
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
        ResponseEntity.ok(Bestillingsliste(bestillingsoppslag.alle(opphav.miljø, side, storrelse).map { bestillingPresenter.tilVisning(it, bestiltAvInnloggetBruker = false) }))

    @GetMapping("/{id}", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(summary = "Hent bestilling")
    fun hentBestilling(opphav: Opphav, @PathVariable id: Long): ResponseEntity<out BestillingSvar> =
        bestillingsoppslag.en(opphav.miljø, id)
            ?.let { ResponseEntity.ok(Bestillingsdetalj(bestillingPresenter.tilVisning(it, bestiltAvInnloggetBruker = false))) }
            ?: ResponseEntity.status(HttpStatus.NOT_FOUND).body(Bestillingsfeil("Fant ikke bestilling"))

    @GetMapping("/pending", produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(operationId = "hentPendingBestillinger", summary = "Hent ventelisten for bestillinger")
    fun hentVenteliste(opphav: Opphav): ResponseEntity<Bestillingsliste> = ResponseEntity.ok(Bestillingsliste(bestillingsoppslag.venter(opphav.miljø).map { bestillingPresenter.tilVisning(it, bestiltAvInnloggetBruker = false) }))

    @GetMapping("/arbeidsliste")
    fun arbeidsliste(kaller: Kaller): ResponseEntity<Bestillingsliste> {
        val visninger = bestillingsoppslag.arbeidsliste(kaller).map { (sak, avvisningsgrunn) ->
            bestillingPresenter.tilVisning(sak, bestiltAvInnloggetBruker = sak.erBestiltAv(kaller.actor)).copy(
                avvisningsbegrunnelse = avvisningsgrunn,
            )
        }
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(Bestillingsliste(visninger))
    }

    @PatchMapping("/{id}/trekk")
    fun trekk(kaller: Kaller, @PathVariable id: Long) = svar(avvis.trekk(kaller, id)) { Bestillingsendring("AVVIST") }

    @PatchMapping("/{id}/bekreft-avvisning")
    fun bekreftAvvisning(kaller: Kaller, @PathVariable id: Long) = svar(avvis.bekreftAvvisning(kaller, id)) { Bestillingsendring("UTDATERT") }

    @PatchMapping("/{id}/godkjenn-og-utfor")
    fun godkjennOgUtfør(kaller: Kaller, @PathVariable id: Long): ResponseEntity<out BestillingSvar> =
        when (val resultat = godkjenn.utfør(kaller, id)) {
            is GodkjenningsResultat.Feil -> svar(resultat) { error("Uventet godkjenning") }
            is GodkjenningsResultat.Ok -> {
                val [sak, tidspunkt] = resultat.data
                if (sak.utførelse != Utførelse.IkkeStartet) ResponseEntity.ok(GodkjentSvar(id.toString(), tidspunkt, sak.status.name))
                else svar(utfør.etterGodkjenning(kaller, sak)) { utført ->
                    UtførtSvar(id.toString(), kaller.actor.value, utført.utførelse.status, (utført.utførelse as? Utførelse.Feilet)?.feil)
                }
            }
        }

    @PatchMapping("/{id}/utfor")
    @Operation(operationId = "utforBestilling", summary = "Utfør godkjent bestilling")
    fun utførBestilling(kaller: Kaller, @PathVariable id: Long): ResponseEntity<out BestillingSvar> =
        svar(utfør.utfør(kaller, id)) { bestilling ->
            val utførelse = bestilling.utførelse
            UtførtSvar(id.toString(), kaller.actor.value, utførelse.status, (utførelse as? Utførelse.Feilet)?.feil)
        }

    @PatchMapping("/{id}/avstem", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    @Operation(summary = "Avstem stoppet utførelse")
    fun avstemBestilling(kaller: Kaller, @PathVariable id: Long, @Valid @RequestBody request: AvstemForespørsel): ResponseEntity<out BestillingSvar> =
        svar(avstemming.avstem(kaller, id, request.utfall, request.begrunnelse)) { bestilling ->
            AvstemtSvar(id.toString(), request.utfall.name, bestilling.utførelse.status)
        }

    @PatchMapping("/{id}/overstyr")
    @Operation(summary = "Kjør bestilling umiddelbart (hasteoverstyring)")
    fun overstyrBestilling(kaller: Kaller, @PathVariable id: Long, @Valid @RequestBody request: OverstyrForespørsel): ResponseEntity<out BestillingSvar> =
        svar(overstyr.utfør(kaller, id, request.begrunnelse)) { bestilling ->
            val utførelse = bestilling.utførelse
            OverstyrtSvar(id.toString(), utførelse.status, (utførelse as? Utførelse.Feilet)?.feil)
        }

    @PatchMapping("/{id}/avvis")
    @Operation(summary = "Avvis bestilling")
    fun avvisBestilling(kaller: Kaller, @PathVariable id: Long, @Valid @RequestBody request: AvvisForespørsel): ResponseEntity<out BestillingSvar> =
        svar(avvis.utfør(kaller, id, request.begrunnelse)) { avvistAt ->
            AvvistSvar(id.toString(), kaller.actor.value, avvistAt, request.begrunnelse)
        }

    private fun <T, R : BestillingSvar> svar(resultat: GodkjenningsResultat<T>, okBody: (T) -> R): ResponseEntity<out BestillingSvar> = when (resultat) {
        is GodkjenningsResultat.Ok -> ResponseEntity.ok(okBody(resultat.data))
        is GodkjenningsResultat.IkkeFunnet -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(Bestillingsfeil(resultat.melding))
        is GodkjenningsResultat.UgyldigTilstand,
        is GodkjenningsResultat.MakerErChecker,
        is GodkjenningsResultat.Utløpt -> ResponseEntity.status(HttpStatus.CONFLICT).body(Bestillingsfeil(resultat.melding))
    }
}

@Schema(name = "OverstyrRequest")
data class OverstyrForespørsel(
    @field:NotBlank(message = "begrunnelse er påkrevd")
    @field:Size(max = Begrunnelse.MAKS_LENGDE, message = "begrunnelse er for lang")
    val begrunnelse: String,
)

@Schema(name = "AvvisRequest")
data class AvvisForespørsel(
    @field:NotBlank(message = "begrunnelse er påkrevd")
    @field:Size(max = Begrunnelse.MAKS_LENGDE, message = "begrunnelse er for lang")
    val begrunnelse: String,
)

@Schema(name = "AvstemRequest")
data class AvstemForespørsel(
    val utfall: Avstemmingsutfall,
    @field:NotBlank(message = "begrunnelse er påkrevd")
    @field:Size(max = Begrunnelse.MAKS_LENGDE, message = "begrunnelse er for lang")
    val begrunnelse: String,
)
