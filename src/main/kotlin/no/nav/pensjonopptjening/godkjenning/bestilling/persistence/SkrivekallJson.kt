package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import java.util.Base64
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshandling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsgrunnlag
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Fødselsår
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Fødselsårsendring
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretSkrivekall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Mottaker
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Skrivekall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Skrivemetode
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.http.RelativePath
import no.nav.pensjonopptjening.godkjenning.shared.http.RequestBody
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import org.springframework.http.MediaType
import tools.jackson.databind.ObjectMapper

class SkrivekallJson(private val objectMapper: ObjectMapper) {
    private enum class Handling { SKRIVEKALL, REGISTRER_FOEDSELSAAR, UGYLDIGGJOR_FOEDSELSAAR }

    companion object {
        internal val arbeidslisteHandlinger: List<String> = listOf(
            Handling.REGISTRER_FOEDSELSAAR.name,
            Handling.UGYLDIGGJOR_FOEDSELSAAR.name,
        )

        private val registreringssti = Regex("/person/([1-9][0-9]*)/foedselsaar")
        private val ugyldiggjøringssti = Regex("/person/([1-9][0-9]*)/foedselsaar/([1-9][0-9]*)")
    }

    private data class Parametere(
        val method: String,
        val path: String,
        val query: String? = null,
        val contentType: String? = null,
        val bodyBase64: String? = null,
        val target: Mottaker,
        val begrunnelse: String? = null,
        val handling: Handling? = null,
        val tidligereFoedselsaar: Int? = null,
    ) {
        fun tilSkrivekall(): Skrivekall {
            val body = bodyBase64?.let { RequestBody.Bytes(Base64.getDecoder().decode(it)) } ?: RequestBody.Empty
            return requireNotNull(Skrivekall.fraRåfelter(target, method, path, query, contentType, body)) {
                "Lagret skrivekall har ugyldige felter"
            }
        }
    }

    private data class Registrering(
        val foedselsaar: Int,
        val master: String,
        val opprettetRegistrert: String,
        val opprettetSystemKilde: String,
        val opprettetKilde: String,
    )

    fun les(json: String): LagretSkrivekall {
        val parametere = objectMapper.readValue(json, Parametere::class.java)
        val kall = parametere.tilSkrivekall()
        val handling = tilHandling(parametere, kall)
        return LagretSkrivekall(json, kall, parametere.begrunnelse?.let(Begrunnelse::fra), handling)
    }

    private fun tilHandling(parametere: Parametere, kall: Skrivekall): Bestillingshandling {
        val tidligere = parametere.tidligereFoedselsaar?.let(::Fødselsår)
        return when (parametere.handling) {
            null, Handling.SKRIVEKALL -> kall
            Handling.REGISTRER_FOEDSELSAAR -> tilRegistrering(kall, tidligere)
            Handling.UGYLDIGGJOR_FOEDSELSAAR -> tilUgyldiggjøring(kall, tidligere)
        }
    }

    private fun tilRegistrering(kall: Skrivekall, tidligere: Fødselsår?): Fødselsårsendring.Registrer {
        val sti = krevFødselsårsti(kall, Skrivemetode.POST, registreringssti)
        val data = objectMapper.readValue(requireNotNull(kall.body.asByteArray()), Registrering::class.java)
        return Fødselsårsendring.Registrer(
            PoppPersonIdValue.fra(sti[1]), tidligere, Fødselsår(data.foedselsaar), data.master,
            data.opprettetRegistrert, data.opprettetSystemKilde, data.opprettetKilde,
        )
    }

    private fun tilUgyldiggjøring(kall: Skrivekall, tidligere: Fødselsår?): Fødselsårsendring.Ugyldiggjør {
        val sti = krevFødselsårsti(kall, Skrivemetode.DELETE, ugyldiggjøringssti)
        return Fødselsårsendring.Ugyldiggjør(PoppPersonIdValue.fra(sti[1]), tidligere, sti[2].toLong())
    }

    private fun krevFødselsårsti(kall: Skrivekall, metode: Skrivemetode, sti: Regex): List<String> {
        require(kall.mottaker == Mottaker.POPP && kall.method == metode)
        return requireNotNull(sti.matchEntire(kall.path.value)).groupValues
    }

    fun lagre(grunnlag: Bestillingsgrunnlag): LagretSkrivekall {
        val handling = grunnlag.handling
        val kall = handling.tilPoppKall()
        val json = objectMapper.writeValueAsString(lagredeParametere(grunnlag, kall))
        return LagretSkrivekall(json, kall, grunnlag.begrunnelse, handling)
    }

    private fun lagredeParametere(grunnlag: Bestillingsgrunnlag, kall: Skrivekall) = Parametere(
        method = kall.method.name,
        path = kall.path.value,
        query = kall.query?.value,
        contentType = kall.contentType?.toString(),
        bodyBase64 = kall.body.asByteArray()?.let { Base64.getEncoder().encodeToString(it) },
        target = kall.mottaker,
        begrunnelse = grunnlag.begrunnelse.value,
        tidligereFoedselsaar = (grunnlag.handling as? Fødselsårsendring)?.tidligereFødselsår?.verdi,
        handling = grunnlag.handling.lagretHandling(),
    )

    private fun Bestillingshandling.lagretHandling(): Handling = when (this) {
        is Skrivekall -> Handling.SKRIVEKALL
        is Fødselsårsendring.Registrer -> Handling.REGISTRER_FOEDSELSAAR
        is Fødselsårsendring.Ugyldiggjør -> Handling.UGYLDIGGJOR_FOEDSELSAAR
    }

    private fun Bestillingshandling.tilPoppKall(): Skrivekall = when (this) {
        is Skrivekall -> this
        is Fødselsårsendring.Registrer -> tilPoppRegistrering(this)
        is Fødselsårsendring.Ugyldiggjør -> tilPoppUgyldiggjøring(this)
    }

    private fun tilPoppRegistrering(endring: Fødselsårsendring.Registrer): Skrivekall {
        val data = Registrering(
            endring.nyttFødselsår.verdi, endring.master, endring.opprettetRegistrert,
            endring.opprettetSystemKilde, endring.opprettetKilde,
        )
        return Skrivekall(
            Mottaker.POPP, Skrivemetode.POST, RelativePath.fra(foedselsaarSti(endring)), null,
            MediaType.APPLICATION_JSON, RequestBody.Bytes(objectMapper.writeValueAsBytes(data)),
        )
    }

    private fun tilPoppUgyldiggjøring(endring: Fødselsårsendring.Ugyldiggjør): Skrivekall = Skrivekall(
        Mottaker.POPP, Skrivemetode.DELETE, RelativePath.fra("${foedselsaarSti(endring)}/${endring.endringId}"),
        null, null, RequestBody.Empty,
    )

    private fun foedselsaarSti(endring: Fødselsårsendring): String =
        "/person/${endring.personId.value.toLong()}/foedselsaar"
}
