package no.nav.pensjonopptjening.godkjenning.innsyn.web

import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Positive
import jakarta.validation.constraints.Size
import no.nav.pensjonopptjening.godkjenning.innsyn.application.PolInnsynForespørsel
import no.nav.pensjonopptjening.godkjenning.innsyn.application.PolInnsynUtfall
import no.nav.pensjonopptjening.godkjenning.innsyn.application.PolInnsynUttrekk
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode

@RestController
@Protected
class PolInnsynController(
    private val uttrekk: PolInnsynUttrekk,
) {
    @PostMapping("/api/godkjenning/innsyn/pol-innsyn", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun hent(
        kaller: Kaller,
        @Valid @RequestBody request: PolInnsynRequest,
    ): ResponseEntity<PolInnsynSvar> {
        val forespørsel = PolInnsynForespørsel(
            personId = PoppPersonIdValue.fra(request.personId.toString()),
            begrunnelse = Begrunnelse.fra(request.begrunnelse),
            oppgittFnr = FnrValue.fra(request.fnr),
        )

        return when (val utfall = uttrekk.hent(kaller, forespørsel)) {
            is PolInnsynUtfall.Hentet -> ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(PolInnsynSvar.Hentet(utfall.innsynsloggId, utfall.popp, utfall.afp))

            PolInnsynUtfall.FødselsnummerAvvikerFraForespørselen -> ResponseEntity.badRequest()
                .body(PolInnsynSvar.Identitetsmismatch)

            PolInnsynUtfall.Nedstrømsfeil -> ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(PolInnsynSvar.Feil("Nedstrømskall feilet"))
        }
    }
}

/** [fnr] er fødselsnummeret fra personsøket. Det brukes til å kontrollere at POPP og Administrasjon viser til samme person før AFP API kalles. */
data class PolInnsynRequest(
    @field:Positive val personId: Long,
    @field:NotBlank @field:Size(max = 1000) val begrunnelse: String,
    @field:Pattern(regexp = "[0-9]{11}") val fnr: String,
)

sealed interface PolInnsynSvar {
    data class Hentet(val innsynsloggId: Long, val popp: JsonNode, val afp: JsonNode) : PolInnsynSvar

    data object Identitetsmismatch : PolInnsynSvar {
        val kode = "IDENTITETSMISMATCH"
    }

    data class Feil(val message: String) : PolInnsynSvar
}
