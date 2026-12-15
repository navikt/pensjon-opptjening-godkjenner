package no.nav.pensjonopptjening.godkjenning.innsyn.web

import com.fasterxml.jackson.annotation.JsonValue
import jakarta.validation.Valid
import jakarta.validation.constraints.Pattern
import no.nav.pensjonopptjening.godkjenning.innsyn.application.PoppInnsynUtfall
import no.nav.pensjonopptjening.godkjenning.innsyn.application.PoppInnsynUtfører
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import no.nav.security.token.support.core.api.Protected
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode

@RestController
@Protected
@RequestMapping("/api/person")
class PersonController(
    private val utfører: PoppInnsynUtfører,
) {
    @PostMapping("/sok", consumes = [MediaType.APPLICATION_JSON_VALUE], produces = [MediaType.APPLICATION_JSON_VALUE])
    fun sok(
        kaller: Kaller,
        @Valid @RequestBody request: PersonSokRequest,
    ): ResponseEntity<out PoppInnsynSvar> {
        val fnr = FnrValue.fra(request.fnr)
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PERSON_SOK,
            subjekt = InnsynsSubjekt.Fnr(fnr),
        ) { popp, mål ->
            popp.postJson(mål, "/person/sok", mapOf("fnr" to fnr.value))
        }.tilResponseEntity()
    }

    @GetMapping("/{personId}", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun hent(
        kaller: Kaller,
        @PathVariable personId: String,
    ): ResponseEntity<out PoppInnsynSvar> {
        val gyldigPersonId = PoppPersonIdValue.fra(personId)
        return utfører.utfør(
            kaller = kaller,
            funksjon = Innsynsfunksjon.PERSON_HENT,
            subjekt = InnsynsSubjekt.PoppPersonId(gyldigPersonId),
        ) { popp, mål ->
            popp.hentJson(mål, "/person/${gyldigPersonId.value}")
        }.tilResponseEntity()
    }
}

data class PersonSokRequest(
    @field:Pattern(regexp = "[0-9]{11}") val fnr: String,
)

sealed interface PoppInnsynSvar {
    data class Data(@get:JsonValue val json: JsonNode) : PoppInnsynSvar
    data class Feil(val message: String) : PoppInnsynSvar
}

internal fun PoppInnsynUtfall.tilResponseEntity(): ResponseEntity<out PoppInnsynSvar> = when (this) {
    is PoppInnsynUtfall.Ok -> ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .contentType(MediaType.APPLICATION_JSON)
        .body(PoppInnsynSvar.Data(json))

    is PoppInnsynUtfall.HttpFeil -> ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_JSON)
        .body(PoppInnsynSvar.Feil(message ?: "POPP svarte med ${status.value()}"))

    PoppInnsynUtfall.Utilgjengelig -> ResponseEntity.status(HttpStatus.BAD_GATEWAY)
        .contentType(MediaType.APPLICATION_JSON)
        .body(PoppInnsynSvar.Feil("POPP er ikke tilgjengelig"))

    PoppInnsynUtfall.UgyldigSvar -> ResponseEntity.status(HttpStatus.BAD_GATEWAY)
        .contentType(MediaType.APPLICATION_JSON)
        .body(PoppInnsynSvar.Feil("POPP returnerte ugyldig svar"))
}
