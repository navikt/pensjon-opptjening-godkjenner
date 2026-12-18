package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import java.sql.ResultSet
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingshendelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.NyBestillingslogg
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.time.optionalInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.requiredInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations

class BestillingsloggRepository(
    private val jdbc: NamedParameterJdbcOperations,
) {
    fun finnForBestilling(bestillingId: Long): List<Bestillingslogg> = jdbc.query(
        "SELECT * FROM bestillingslogg WHERE bestilling_id = :bestillingId ORDER BY id",
        params("bestillingId" to bestillingId),
    ) { rs, _ -> mapRow(rs) }

    fun sisteGodkjentTidspunkt(bestillingId: Long, bestillingsdigest: BestillingDigest): Instant? = jdbc.query(
        """
            SELECT MAX(opprettet_at) AS siste_godkjent_at
            FROM bestillingslogg
            WHERE bestilling_id = :bestillingId
              AND hendelse = 'GODKJENT'
              AND bestillingsdigest = :bestillingsdigest
        """.trimIndent(),
        params(
            "bestillingId" to bestillingId,
            "bestillingsdigest" to bestillingsdigest.value,
        ),
    ) { rs, _ -> rs.optionalInstant("siste_godkjent_at") }.firstOrNull()

    fun opprett(ny: NyBestillingslogg): Bestillingslogg = requireNotNull(
        jdbc.queryForObject(
            """
                INSERT INTO bestillingslogg (bestilling_id, aktor, hendelse, detaljer, bestillingsdigest, opprettet_at)
                VALUES (:bestillingId, :aktor, :hendelse, :detaljer, :bestillingsdigest, :opprettetAt)
                RETURNING *
            """.trimIndent(),
            params(
                "bestillingId" to ny.bestillingId,
                "aktor" to ny.aktør.value,
                "hendelse" to ny.hendelse.name,
                "detaljer" to ny.detaljer,
                "bestillingsdigest" to ny.bestillingsdigest.value,
                "opprettetAt" to ny.opprettetAt.tilDatabaseTid(),
            ),
        ) { rs, _ -> mapRow(rs) },
    )

    private fun mapRow(rs: ResultSet): Bestillingslogg {
        val id = rs.getLong("id")
        return Bestillingslogg(
            id = id,
            bestillingId = rs.getLong("bestilling_id"),
            aktør = Navident.fra(rs.krevStreng("aktor")),
            hendelse = rs.lesHendelse(id),
            detaljer = rs.getString("detaljer"),
            bestillingsdigest = BestillingDigest.fraLagret(rs.krevStreng("bestillingsdigest")),
            opprettetAt = rs.requiredInstant("opprettet_at"),
        )
    }

    private fun ResultSet.lesHendelse(id: Long): Bestillingshendelse {
        val verdi = krevStreng("hendelse")
        return try {
            Bestillingshendelse.valueOf(verdi)
        } catch (_: IllegalArgumentException) {
            error("Ukjent bestillingshendelse '$verdi' for $id")
        }
    }

    private fun ResultSet.krevStreng(kolonne: String): String =
        getString(kolonne) ?: error("Kolonnen $kolonne kan ikke være null i bestillingslogg")

    private fun params(vararg par: Pair<String, Any?>): MapSqlParameterSource =
        MapSqlParameterSource().apply {
            for ([navn, verdi] in par) {
                addValue(navn, verdi)
            }
        }
}
