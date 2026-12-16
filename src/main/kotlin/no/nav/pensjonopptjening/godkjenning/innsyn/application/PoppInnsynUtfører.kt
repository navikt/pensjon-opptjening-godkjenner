package no.nav.pensjonopptjening.godkjenning.innsyn.application

import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfeilårsak
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.KorrelasjonsId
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
        erVellykket: (JsonNode) -> Boolean = { true },
        kall: (PoppKlient, Mål) -> PoppSvar,
    ): PoppInnsynUtfall {
        val poppMål = målkatalog.forMiljø(kaller.opphav.miljø).popp

        val intensjon = innsynsloggRepository.lagreIntensjon(
            actor = kaller.actor,
            funksjon = funksjon,
            subjekt = subjekt,
            begrunnelse = begrunnelse,
            korrelasjonsId = KorrelasjonsId.fra(UUID.randomUUID().toString()),
            kilde = kaller.opphav,
        )

        return when (val svar = kall(poppKlient, poppMål)) {
            is PoppSvar.Ok -> {
                if (erVellykket(svar.json)) {
                    checkNotNull(innsynsloggRepository.markerFullført(kaller.opphav, kaller.actor, intensjon.id))
                } else {
                    checkNotNull(innsynsloggRepository.markerFeilet(kaller.opphav, kaller.actor, intensjon.id, Innsynsfeilårsak.UKJENT_FEIL))
                }
                PoppInnsynUtfall.Ok(svar.json)
            }

            is PoppSvar.HttpFeil -> {
                checkNotNull(innsynsloggRepository.markerFeilet(kaller.opphav, kaller.actor, intensjon.id, Innsynsfeilårsak.NEDSTROMS_HTTP_FEIL))
                PoppInnsynUtfall.HttpFeil(svar.status, svar.message)
            }

            PoppSvar.Utilgjengelig -> {
                checkNotNull(innsynsloggRepository.markerFeilet(kaller.opphav, kaller.actor, intensjon.id, Innsynsfeilårsak.NEDSTROMS_UTILGJENGELIG))
                PoppInnsynUtfall.Utilgjengelig
            }

            PoppSvar.UgyldigSvar -> {
                checkNotNull(innsynsloggRepository.markerFeilet(kaller.opphav, kaller.actor, intensjon.id, Innsynsfeilårsak.UGYLDIG_SVAR))
                PoppInnsynUtfall.UgyldigSvar
            }
        }
    }
}
