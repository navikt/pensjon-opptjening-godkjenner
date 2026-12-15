package no.nav.pensjonopptjening.godkjenning.innsyn.application

import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfeilårsak
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.KorrelasjonsId
import no.nav.pensjonopptjening.godkjenning.innsyn.persistence.InnsynsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.downstream.AfpKlient
import no.nav.pensjonopptjening.godkjenning.shared.downstream.JsonKildesvar
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Målkatalog
import no.nav.pensjonopptjening.godkjenning.shared.downstream.PoppKlient
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.logging.AppLogger
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller
import tools.jackson.databind.JsonNode

data class PolInnsynForespørsel(
    val personId: PoppPersonIdValue,
    val begrunnelse: Begrunnelse,
    val oppgittFnr: FnrValue,
)

sealed interface PolInnsynUtfall {
    data class Hentet(val innsynsloggId: Long, val popp: JsonNode, val afp: JsonNode) : PolInnsynUtfall
    data object FødselsnummerAvvikerFraForespørselen : PolInnsynUtfall
    data object Nedstrømsfeil : PolInnsynUtfall
}

class PolInnsynUttrekk(
    private val innsynsloggRepository: InnsynsloggRepository,
    private val målkatalog: Målkatalog,
    private val poppKlient: PoppKlient,
    private val afpKlient: AfpKlient,
) {
    private val log = AppLogger(PolInnsynUttrekk::class)

    fun hent(kaller: Kaller, forespørsel: PolInnsynForespørsel): PolInnsynUtfall {
        val miljø = kaller.opphav.miljø
        val mål = målkatalog.forMiljø(miljø)

        val intensjon = innsynsloggRepository.lagreIntensjon(
            actor = kaller.actor,
            funksjon = Innsynsfunksjon.POL_INNSYN,
            subjekt = InnsynsSubjekt.PoppPersonId(forespørsel.personId),
            begrunnelse = forespørsel.begrunnelse,
            korrelasjonsId = KorrelasjonsId.fra(UUID.randomUUID().toString()),
            kilde = kaller.opphav,
        )

        val popp = when (val svar = poppKlient.hentPolInnsyn(mål.popp, forespørsel.personId)) {
            is JsonKildesvar.Ok -> svar.json
            JsonKildesvar.HttpFeil -> return feilet(kaller, intensjon.id, Innsynsfeilårsak.NEDSTROMS_HTTP_FEIL)
            JsonKildesvar.Utilgjengelig -> return feilet(kaller, intensjon.id, Innsynsfeilårsak.NEDSTROMS_UTILGJENGELIG)
            JsonKildesvar.UgyldigSvar -> return feilet(kaller, intensjon.id, Innsynsfeilårsak.UGYLDIG_SVAR)
        }

        val poppFnr = popp.tekst("fnr")?.let(FnrValue::fraUtrimmetEllerNull)
            ?.takeIf { popp.tekst("personId") == forespørsel.personId.value }
            ?: run {
                log.warn("POPP returnerte ugyldige personopplysninger for POL-innsyn, miljo=$miljø")
                return feilet(kaller, intensjon.id, Innsynsfeilårsak.UGYLDIG_SVAR)
            }

        if (poppFnr != forespørsel.oppgittFnr) {
            checkNotNull(innsynsloggRepository.markerFeilet(kaller.opphav, kaller.actor, intensjon.id, Innsynsfeilårsak.IDENTITETSAVVIK))
            log.warn("POL-innsyn stoppet før AFP pga. identitetsmismatch, miljo=$miljø")
            return PolInnsynUtfall.FødselsnummerAvvikerFraForespørselen
        }

        val afp = when (val svar = afpKlient.hentPolInnsyn(mål.afp, poppFnr)) {
            is JsonKildesvar.Ok -> svar.json
            JsonKildesvar.HttpFeil -> return feilet(kaller, intensjon.id, Innsynsfeilårsak.NEDSTROMS_HTTP_FEIL)
            JsonKildesvar.Utilgjengelig -> return feilet(kaller, intensjon.id, Innsynsfeilårsak.NEDSTROMS_UTILGJENGELIG)
            JsonKildesvar.UgyldigSvar -> return feilet(kaller, intensjon.id, Innsynsfeilårsak.UGYLDIG_SVAR)
        }

        if (afp.tekst("fnr") != poppFnr.value || afp.get("utleveringer")?.isArray != true) {
            log.warn("AFP returnerte ugyldige data for POL-innsyn, miljo=$miljø")
            return feilet(kaller, intensjon.id, Innsynsfeilårsak.UGYLDIG_SVAR)
        }

        val fullført = checkNotNull(innsynsloggRepository.markerFullført(kaller.opphav, kaller.actor, intensjon.id))
        return PolInnsynUtfall.Hentet(fullført.id, popp, afp)
    }

    private fun feilet(kaller: Kaller, id: Long, årsak: Innsynsfeilårsak): PolInnsynUtfall.Nedstrømsfeil {
        checkNotNull(innsynsloggRepository.markerFeilet(kaller.opphav, kaller.actor, id, årsak))
        return PolInnsynUtfall.Nedstrømsfeil
    }

    private fun JsonNode.tekst(felt: String): String? = get(felt)?.takeIf { it.isString }?.asString()
}
