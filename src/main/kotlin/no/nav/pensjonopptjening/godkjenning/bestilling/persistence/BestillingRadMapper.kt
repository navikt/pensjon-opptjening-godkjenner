package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import java.sql.ResultSet
import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling.Bestillingsstatus
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling.Utførelsesstatus
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Overstyring
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.time.optionalInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.requiredInstant

internal class BestillingRadMapper(
    private val skrivekallJson: SkrivekallJson,
) {
    fun map(rs: ResultSet): LagretBestilling {
        val id = rs.getLong("id")
        return LagretBestilling.fraLagret(
            id = id,
            opphav = rs.lesOpphav(id),
            forløp = rs.lesForløp(id),
            opprettelse = rs.lesOpprettelse(id),
            utløperAt = rs.optionalInstant("utloper_at"),
            kall = skrivekallJson.les(rs.krevStreng("skrivekall_json", id)),
            bestillingsdigest = BestillingDigest.fraLagret(rs.krevStreng("bestillingsdigest", id)),
            utførelse = rs.lesUtførelse(id),
        )
    }

    fun mapArbeidslistepost(rs: ResultSet): Arbeidslistepost =
        Arbeidslistepost(map(rs), rs.getString("avvisningsgrunn"))

    private fun ResultSet.lesOpphav(id: Long): Opphav = Opphav(
        miljø = Miljø.valueOf(krevStreng("miljo", id)),
        avsender = KlientId(
            requireNotNull(getObject("avsender_klient_id", UUID::class.java)) {
                "Bestilling $id mangler avsender_klient_id"
            },
        ),
    )

    private fun ResultSet.lesForløp(id: Long): Bestillingsforløp =
        Bestillingsforløp.fraLagret(
            status = Bestillingsstatus.valueOf(krevStreng("bestillingsstatus", id)),
            overstyring = lesOverstyring(id),
        )

    private fun ResultSet.lesOverstyring(id: Long): Overstyring? {
        val overstyrtAv = getString("overstyrt_av")
        val overstyrtAt = optionalInstant("overstyrt_at")
        val begrunnelse = getString("overstyringsbegrunnelse")
        return when {
            overstyrtAv == null && overstyrtAt == null && begrunnelse == null -> null
            overstyrtAv != null && overstyrtAt != null && begrunnelse != null ->
                Overstyring(overstyrtAv, overstyrtAt, begrunnelse)
            else -> error("Bestilling $id har ufullstendige overstyringsdata")
        }
    }

    private fun ResultSet.lesOpprettelse(id: Long): Opprettelse = Opprettelse(
        av = krevStreng("opprettet_av", id),
        tidspunkt = requiredInstant("opprettet_at"),
    )

    private fun ResultSet.lesUtførelse(id: Long): Utførelse = Utførelse.from(
        status = Utførelsesstatus.valueOf(krevStreng("utforelsesstatus", id)),
        startetAt = optionalInstant("utforelse_startet_at"),
        avsluttetAt = optionalInstant("utforelse_avsluttet_at"),
        utførtAv = getString("utfort_av"),
        httpStatus = getObject("utforelse_http_status")?.let { (it as Number).toInt() },
        feil = getString("utforelse_feil"),
    )

    private fun ResultSet.krevStreng(kolonne: String, id: Long): String =
        requireNotNull(getString(kolonne)) { "Bestilling $id mangler $kolonne" }
}
