package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonslogg
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Revisjonshendelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.time.requiredInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import java.sql.ResultSet

class RevisjonsloggRepository(
    private val jdbc: NamedParameterJdbcOperations,
) {
    private fun ResultSet.requiredString(column: String): String =
        getString(column) ?: error("Kolonnen $column kan ikke være null i revisjonslogg")

    private fun mapRow(rs: ResultSet): Revisjonslogg.Lagret {
        val id = rs.getLong("id")
        return Revisjonslogg.Lagret(
            id = id,
            bestillingId = rs.getLong("bestilling_id"),
            aktør = Navident.fra(rs.requiredString("aktor")),
            action = runCatching { Revisjonshendelse.valueOf(rs.requiredString("revisjonshendelse")) }
                .getOrElse { error("Ukjent revisjonshendelse for $id") },
            detaljer = rs.getString("detaljer"),
            bestillingsdigest = BestillingDigest.fraLagret(rs.requiredString("bestillingsdigest")),
            opprettetAt = rs.requiredInstant("opprettet_at"),
        )
    }

    fun findById(id: Long): Revisjonslogg.Lagret? {
        return jdbc.query(
            "SELECT * FROM revisjonslogg WHERE id = :id",
            MapSqlParameterSource(mapOf("id" to id)),
        ) { rs, _ -> mapRow(rs) }.firstOrNull()
    }

    fun findByBestillingId(bestillingId: Long): List<Revisjonslogg.Lagret> {
        return jdbc.query(
            "SELECT * FROM revisjonslogg WHERE bestilling_id = :bestillingId",
            MapSqlParameterSource(mapOf("bestillingId" to bestillingId)),
        ) { rs, _ -> mapRow(rs) }
    }

    fun opprettLogg(revisjonslogg: Revisjonslogg.Ny): Long = requireNotNull(
        jdbc.queryForObject(
            """
                INSERT INTO revisjonslogg (bestilling_id, aktor, revisjonshendelse, detaljer, bestillingsdigest, opprettet_at)
                VALUES (:bestillingId, :aktor, :revisjonshendelse, :detaljer, :bestillingsdigest, :opprettetAt)
                RETURNING id
            """.trimIndent(),
            MapSqlParameterSource().apply {
                addValue("bestillingId", revisjonslogg.bestillingId)
                addValue("aktor", revisjonslogg.aktør.value)
                addValue("revisjonshendelse", revisjonslogg.action.name)
                addValue("detaljer", revisjonslogg.detaljer)
                addValue("bestillingsdigest", revisjonslogg.bestillingsdigest.value)
                addValue("opprettetAt", revisjonslogg.opprettetAt.tilDatabaseTid())
            },
            Long::class.java,
        ),
    )

}
