package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Beslutning
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Beslutning.Beslutningstype
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import java.sql.ResultSet
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.shared.time.optionalInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.requiredInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid

class BeslutningRepository(
    private val jdbc: NamedParameterJdbcOperations,
) {
    private fun mapRow(rs: ResultSet): Beslutning.Lagret {
        return Beslutning.Lagret(
            id = rs.getLong("id"),
            bestillingId = rs.getLong("bestilling_id"),
            besluttetAv = Navident.fra(rs.getString("besluttet_av")),
            besluttetAt = rs.requiredInstant("besluttet_at"),
            beslutning = Beslutningstype.valueOf(rs.getString("beslutning")),
            bestillingsdigest = BestillingDigest.fraLagret(rs.getString("bestillingsdigest")),
            begrunnelse = rs.getString("begrunnelse")?.let(Begrunnelse::fra),
        )
    }

    fun findByBestillingId(bestillingId: Long): List<Beslutning.Lagret> {
        return jdbc.query(
            "SELECT * FROM beslutning WHERE bestilling_id = :bestillingId",
            MapSqlParameterSource(mapOf("bestillingId" to bestillingId)),
        ) { rs, _ -> mapRow(rs) }
    }

    fun sisteGodkjentTidspunkt(bestillingId: Long, bestillingsdigest: BestillingDigest): Instant? {
        return jdbc.query(
            """
                SELECT MAX(besluttet_at) AS siste_godkjent_at
                FROM beslutning
                WHERE bestilling_id = :bestillingId
                  AND beslutning = 'GODKJENT'
                  AND bestillingsdigest = :bestillingsdigest
            """.trimIndent(),
            MapSqlParameterSource(mapOf(
                "bestillingId" to bestillingId,
                "bestillingsdigest" to bestillingsdigest.value,
            )),
        ) { rs, _ -> rs.optionalInstant("siste_godkjent_at") }
            .firstOrNull()
    }

    fun opprettBeslutning(beslutning: Beslutning.Ny) {
        jdbc.update(
            """
                INSERT INTO beslutning (bestilling_id, besluttet_av, besluttet_at, beslutning, bestillingsdigest, begrunnelse)
                VALUES (:bestillingId, :besluttetAv, :besluttetAt, :beslutning, :bestillingsdigest, :begrunnelse)
            """.trimIndent(),
            MapSqlParameterSource().apply {
                addValue("bestillingId", beslutning.bestillingId)
                addValue("besluttetAv", beslutning.besluttetAv.value)
                addValue("besluttetAt", beslutning.besluttetAt.tilDatabaseTid())
                addValue("beslutning", beslutning.beslutning.name)
                addValue("bestillingsdigest", beslutning.bestillingsdigest.value)
                addValue("begrunnelse", beslutning.begrunnelse?.value)
            },
        )
    }

}
