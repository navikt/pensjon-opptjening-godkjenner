package no.nav.pensjonopptjening.godkjenning.innsyn.application

import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.downstream.AfpKlient
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Målkatalog
import no.nav.pensjonopptjening.godkjenning.shared.downstream.NedstrømsfeilException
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
    val intensjonId: Long

    data class Hentet(override val intensjonId: Long, val popp: JsonNode, val afp: JsonNode) : PolInnsynUtfall
    data class FødselsnummerAvvikerFraForespørselen(override val intensjonId: Long) : PolInnsynUtfall
}

class PolInnsynUttrekk(
    private val intensjonsregister: RegistrertIntensjon.Register,
    private val målkatalog: Målkatalog,
    private val poppKlient: PoppKlient,
    private val afpKlient: AfpKlient,
) {
    private val log = AppLogger(PolInnsynUttrekk::class)

    fun hent(kaller: Kaller, forespørsel: PolInnsynForespørsel): PolInnsynUtfall {
        val registrert = intensjonsregister.registrer(
            kaller = kaller,
            intensjon = Tilgangsintensjon.PolInnsyn(forespørsel.personId, forespørsel.oppgittFnr, forespørsel.begrunnelse),
        )
        val mål = målkatalog.forMiljø(registrert.opphav.miljø)
        val intensjon = registrert.intensjon

        val popp = poppKlient.hentPolInnsyn(mål.popp, intensjon.personId)
        val poppFnr = popp.tekst("fnr")?.let(FnrValue::fraUtrimmetEllerNull)
            ?.takeIf { popp.tekst("personId") == intensjon.personId.value }
            ?: throw NedstrømsfeilException("POPP returnerte ugyldige personopplysninger for POL-innsyn")

        if (poppFnr != intensjon.fnr) {
            log.warn("POL-innsyn stoppet før AFP pga. identitetsmismatch, intensjonId=${registrert.id}, miljo=${registrert.opphav.miljø}")
            return PolInnsynUtfall.FødselsnummerAvvikerFraForespørselen(registrert.id)
        }

        val afp = afpKlient.hentPolInnsyn(mål.afp, poppFnr)
        if (afp.tekst("fnr") != poppFnr.value || afp.get("utleveringer")?.isArray != true) {
            throw NedstrømsfeilException("AFP returnerte ugyldige data for POL-innsyn")
        }

        return PolInnsynUtfall.Hentet(registrert.id, popp, afp)
    }

    private fun JsonNode.tekst(felt: String): String? = get(felt)?.takeIf { it.isString }?.asString()
}
