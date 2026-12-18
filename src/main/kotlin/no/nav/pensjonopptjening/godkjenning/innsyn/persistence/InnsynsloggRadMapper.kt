package no.nav.pensjonopptjening.godkjenning.innsyn.persistence

import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjektType
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfeilårsak
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynskall
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynslogg
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsstatus
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsutfall
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.RessursId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Ressurstype
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.time.requiredInstant
import tools.jackson.databind.ObjectMapper

internal class InnsynsloggRadMapper(
    private val objectMapper: ObjectMapper,
) {
    fun map(rs: ResultSet): Innsynslogg {
        val id = rs.getLong("id")
        return Innsynslogg(
            id = id,
            handlingId = rs.krevStreng("handling_id", id),
            opphav = rs.lesOpphav(id),
            actor = Navident.fra(rs.krevStreng("aktor", id)),
            subjekt = rs.lesSubjekt(id),
            begrunnelse = rs.getString("begrunnelse")?.let(Begrunnelse::fra),
            startetAt = rs.requiredInstant("startet_at"),
            oppdatertAt = rs.requiredInstant("oppdatert_at"),
            kall = rs.lesKall(id),
        )
    }

    fun subjektKolonner(subjekt: InnsynsSubjekt?): Pair<String?, String?> = when (subjekt) {
        null -> null to null
        is InnsynsSubjekt.Fnr -> InnsynsSubjektType.FNR.name to subjekt.ident.value
        is InnsynsSubjekt.PoppPersonId -> InnsynsSubjektType.PERSON_ID.name to subjekt.id.value
        is InnsynsSubjekt.Behandling -> InnsynsSubjektType.BEHANDLING.name to subjekt.id.value
        is InnsynsSubjekt.Ressurs -> subjekt.type.value to subjekt.id.value
    }

    private fun ResultSet.lesOpphav(id: Long): Opphav = Opphav(
        miljø = Miljø.valueOf(krevStreng("miljo", id)),
        avsender = KlientId(
            requireNotNull(getObject("avsender_klient_id", UUID::class.java)) {
                "Innsynslogg $id mangler avsender_klient_id"
            },
        ),
    )

    private fun ResultSet.lesSubjekt(id: Long): InnsynsSubjekt? {
        val type = getString("subjekt_type") ?: return null
        val verdi = krevStreng("subjekt", id)
        return when (type) {
            InnsynsSubjektType.FNR.name -> InnsynsSubjekt.Fnr(FnrValue.fra(verdi))
            InnsynsSubjektType.PERSON_ID.name -> InnsynsSubjekt.PoppPersonId(PoppPersonIdValue.fra(verdi))
            InnsynsSubjektType.BEHANDLING.name -> InnsynsSubjekt.Behandling(RessursId.fra(verdi))
            else -> InnsynsSubjekt.Ressurs(Ressurstype.fra(type), RessursId.fra(verdi))
        }
    }

    private fun ResultSet.lesKall(id: Long): List<Innsynskall> =
        objectMapper.readValue(krevStreng("kall", id), Array<KallRad>::class.java).map(KallRad::tilDomene)

    private fun ResultSet.krevStreng(kolonne: String, id: Long): String =
        requireNotNull(getString(kolonne)) { "Innsynslogg $id mangler $kolonne" }

    private data class KallRad(
        val kallId: String,
        val funksjon: String,
        val status: Innsynsstatus,
        val feilarsak: Innsynsfeilårsak? = null,
        val parametere: Map<String, String> = emptyMap(),
        val startetAt: OffsetDateTime,
        val avsluttetAt: OffsetDateTime? = null,
    ) {
        fun tilDomene(): Innsynskall = Innsynskall(
            kallId = kallId,
            funksjon = Innsynsfunksjon.fra(funksjon),
            utfall = when (status) {
                Innsynsstatus.INTENSJON -> Innsynsutfall.Intensjon
                Innsynsstatus.FULLFORT -> Innsynsutfall.Fullført(
                    requireNotNull(avsluttetAt) { "FULLFORT kall $kallId mangler avsluttetAt" }.toInstant(),
                )
                Innsynsstatus.FEILET -> Innsynsutfall.Feilet(
                    requireNotNull(avsluttetAt) { "FEILET kall $kallId mangler avsluttetAt" }.toInstant(),
                    requireNotNull(feilarsak) { "FEILET kall $kallId mangler feilarsak" },
                )
            },
            parametere = parametere,
            startetAt = startetAt.toInstant(),
        )
    }
}
