package no.nav.pensjonopptjening.godkjenning.innsyn

import java.time.Instant
import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import org.springframework.jdbc.core.queryForObject

internal fun NamedParameterJdbcOperations.lagreHistoriskInnsynUtenSubjektIQ2(startetAt: Instant) =
    update(
        """
        INSERT INTO innsynslogg(handling_id, miljo, avsender_klient_id, aktor, startet_at, oppdatert_at, kall)
        VALUES (
            :handlingId, 'Q2', :klientId, 'audit-user', :startetAt, :startetAt,
            jsonb_build_array(
                jsonb_build_object(
                    'kallId', :kallId,
                    'funksjon', 'hent liste',
                    'status', 'FULLFORT',
                    'feilarsak', NULL,
                    'parametere', '{}'::jsonb,
                    'startetAt', to_jsonb(:startetAt::timestamptz),
                    'avsluttetAt', to_jsonb(:startetAt::timestamptz)
                )
            )
        )
        """.trimIndent(),
        mapOf(
            "handlingId" to UUID.randomUUID().toString(),
            "kallId" to UUID.randomUUID().toString(),
            "startetAt" to startetAt.tilDatabaseTid(),
            "klientId" to UUID.randomUUID(),
        ),
    )

internal fun NamedParameterJdbcOperations.antallInnsynslogger(): Int =
    requireNotNull(jdbcOperations.queryForObject<Int>("SELECT count(*) FROM innsynslogg"))

internal fun NamedParameterJdbcOperations.tømInnsynslogg() =
    jdbcOperations.execute("TRUNCATE TABLE innsynslogg CASCADE")

internal fun NamedParameterJdbcOperations.enesteInnsynssubjekttype(): String? =
    jdbcOperations.queryForObject<String>("SELECT subjekt_type FROM innsynslogg")

internal fun NamedParameterJdbcOperations.enesteInnsynssubjekt(): String? =
    jdbcOperations.queryForObject<String>("SELECT subjekt FROM innsynslogg")

internal fun NamedParameterJdbcOperations.enesteInnsynsloggId(): Long =
    requireNotNull(jdbcOperations.queryForObject<Long>("SELECT id FROM innsynslogg"))

internal fun NamedParameterJdbcOperations.endreInnsynsaktor(id: Long, aktor: String) =
    update("UPDATE innsynslogg SET aktor = :aktor WHERE id = :id", mapOf("id" to id, "aktor" to aktor))

internal fun NamedParameterJdbcOperations.nullstillBestillingOgInnsyn() =
    jdbcOperations.execute("TRUNCATE TABLE innsynslogg, bestillingslogg, bestilling CASCADE")

internal fun org.springframework.jdbc.core.JdbcOperations.tømInnsynsloggUtenKaskade() =
    execute("TRUNCATE TABLE innsynslogg")

internal fun org.springframework.jdbc.core.JdbcOperations.hentEnesteInnsynsloggId() =
    queryForObject("SELECT id FROM innsynslogg", Long::class.java)

internal fun org.springframework.jdbc.core.JdbcOperations.hentEnesteInnsynskall(): Map<String, Any?> =
    queryForMap(
        """
        SELECT i.id, i.handling_id, i.aktor, i.miljo, i.avsender_klient_id,
               i.subjekt_type, i.subjekt, i.begrunnelse,
               i.startet_at, i.oppdatert_at,
               jsonb_array_length(i.kall) AS antall_kall,
               i.kall->0->>'funksjon' AS funksjon,
               i.kall->0->>'status' AS status,
               i.kall->0->>'feilarsak' AS feilarsak,
               i.kall->0->>'avsluttetAt' AS avsluttet_at
        FROM innsynslogg i
        """.trimIndent(),
    )

internal fun org.springframework.jdbc.core.JdbcOperations.hentEnestePolInnsyn() = hentEnesteInnsynskall()

internal fun org.springframework.jdbc.core.JdbcOperations.antallBestillinger() =
    queryForObject("SELECT count(*) FROM bestilling", Int::class.java)

internal fun org.springframework.jdbc.core.JdbcOperations.antallInnsynslogger() =
    queryForObject("SELECT count(*) FROM innsynslogg", Int::class.java)
