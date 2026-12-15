package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import java.sql.ResultSet
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingslogg
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.time.optionalInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.requiredInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations

class BestillingsloggRepository(
    private val jdbc: NamedParameterJdbcOperations,
) {
    private fun ResultSet.requiredString(column: String): String =
        getString(column) ?: error("Kolonnen $column kan ikke være null i bestillingslogg")

    private fun mapRow(rs: ResultSet): Bestillingslogg {
        val id = rs.getLong("id")
        return Bestillingslogg(
            id = id,
            bestillingId = rs.getLong("bestilling_id"),
            aktør = Navident.fra(rs.requiredString("aktor")),
            hendelse = runCatching { Bestillingshendelse.valueOf(rs.requiredString("hendelse")) }
                .getOrElse { error("Ukjent bestillingshendelse for $id") },
            detaljer = rs.getString("detaljer"),
            bestillingsdigest = BestillingDigest.fraLagret(rs.requiredString("bestillingsdigest")),
            opprettetAt = rs.requiredInstant("opprettet_at"),
        )
    }

    fun findById(id: Long): Bestillingslogg? = jdbc.query(
        "SELECT * FROM bestillingslogg WHERE id = :id",
        MapSqlParameterSource(mapOf("id" to id)),
    ) { rs, _ -> mapRow(rs) }.firstOrNull()

    fun findByBestillingId(bestillingId: Long): List<Bestillingslogg> = jdbc.query(
        "SELECT * FROM bestillingslogg WHERE bestilling_id = :bestillingId ORDER BY id",
        MapSqlParameterSource(mapOf("bestillingId" to bestillingId)),
    ) { rs, _ -> mapRow(rs) }

    fun sisteGodkjentTidspunkt(bestillingId: Long, bestillingsdigest: BestillingDigest): Instant? = jdbc.query(
        """
            SELECT MAX(opprettet_at) AS siste_godkjent_at
            FROM bestillingslogg
            WHERE bestilling_id = :bestillingId
              AND hendelse = 'GODKJENT'
              AND bestillingsdigest = :bestillingsdigest
        """.trimIndent(),
        MapSqlParameterSource(
            mapOf(
                "bestillingId" to bestillingId,
                "bestillingsdigest" to bestillingsdigest.value,
            ),
        ),
    ) { rs, _ -> rs.optionalInstant("siste_godkjent_at") }.firstOrNull()

    fun opprettLogg(
        bestillingId: Long,
        aktør: Navident,
        hendelse: Bestillingshendelse,
        bestillingsdigest: BestillingDigest,
        opprettetAt: Instant,
        detaljer: String? = null,
    ): Bestillingslogg {
        hendelse.krevDetaljerHvisPåkrevd(detaljer)
        return requireNotNull(
            jdbc.queryForObject(
                """
                    INSERT INTO bestillingslogg (bestilling_id, aktor, hendelse, detaljer, bestillingsdigest, opprettet_at)
                    VALUES (:bestillingId, :aktor, :hendelse, :detaljer, :bestillingsdigest, :opprettetAt)
                    RETURNING *
                """.trimIndent(),
                MapSqlParameterSource().apply {
                    addValue("bestillingId", bestillingId)
                    addValue("aktor", aktør.value)
                    addValue("hendelse", hendelse.name)
                    addValue("detaljer", detaljer)
                    addValue("bestillingsdigest", bestillingsdigest.value)
                    addValue("opprettetAt", opprettetAt.tilDatabaseTid())
                },
            ) { rs, _ -> mapRow(rs) },
        )
    }
}
