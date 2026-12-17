package no.nav.pensjonopptjening.godkjenning.innsyn.application

import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfeilårsak
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.persistence.InnsynsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Mål
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Målkatalog
import no.nav.pensjonopptjening.godkjenning.shared.downstream.PoppKlient
import no.nav.pensjonopptjening.godkjenning.shared.downstream.PoppSvar
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import org.springframework.http.HttpStatusCode
import tools.jackson.databind.JsonNode

sealed interface PoppInnsynUtfall {
    data class Ok(val json: JsonNode) : PoppInnsynUtfall
    data class HttpFeil(val status: HttpStatusCode, val message: String?) : PoppInnsynUtfall
    data object Utilgjengelig : PoppInnsynUtfall
    data object UgyldigSvar : PoppInnsynUtfall
}

class PoppInnsynUtfører(
    private val innsynsloggRepository: InnsynsloggRepository,
    private val målkatalog: Målkatalog,
    private val poppKlient: PoppKlient,
) {
    fun utfør(
        kaller: Kaller,
        funksjon: Innsynsfunksjon,
        subjekt: InnsynsSubjekt? = null,
        begrunnelse: Begrunnelse? = null,
        parametere: Map<String, String> = emptyMap(),
        kall: (PoppKlient, Mål) -> PoppSvar,
    ): PoppInnsynUtfall {
        val poppMål = målkatalog.forMiljø(kaller.opphav.miljø).popp
        val handlingId = kaller.handlingId ?: UUID.randomUUID().toString()
        val registrert = innsynsloggRepository.registrerKallIntensjon(
            handlingId = handlingId,
            kilde = kaller.opphav,
            actor = kaller.actor,
            funksjon = funksjon,
            subjekt = subjekt,
            begrunnelse = begrunnelse,
            parametere = parametere,
        )
        return when (val svar = kall(poppKlient, poppMål)) {
            is PoppSvar.Ok -> {
                checkNotNull(innsynsloggRepository.markerKallFullført(registrert.logg.id, registrert.kallId))
                PoppInnsynUtfall.Ok(svar.json)
            }

            else -> registrerFeil(registrert.logg.id, registrert.kallId, svar)
        }
    }

    private fun registrerFeil(loggId: Long, kallId: String, svar: PoppSvar): PoppInnsynUtfall = when (svar) {
        is PoppSvar.Ok -> error("Uventet OK-svar i registrerFeil")

        is PoppSvar.HttpFeil -> {
            checkNotNull(innsynsloggRepository.markerKallFeilet(loggId, kallId, Innsynsfeilårsak.NEDSTROMS_HTTP_FEIL))
            PoppInnsynUtfall.HttpFeil(svar.status, svar.message)
        }

        PoppSvar.Utilgjengelig -> {
            checkNotNull(innsynsloggRepository.markerKallFeilet(loggId, kallId, Innsynsfeilårsak.NEDSTROMS_UTILGJENGELIG))
            PoppInnsynUtfall.Utilgjengelig
        }

        PoppSvar.UgyldigSvar -> {
            checkNotNull(innsynsloggRepository.markerKallFeilet(loggId, kallId, Innsynsfeilårsak.UGYLDIG_SVAR))
            PoppInnsynUtfall.UgyldigSvar
        }
    }
}
