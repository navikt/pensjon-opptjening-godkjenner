package no.nav.pensjonopptjening.godkjenning.innsyn

import java.time.Instant
import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import org.springframework.jdbc.core.queryForObject

internal fun NamedParameterJdbcOperations.lagreHistoriskInnsynUtenSubjektIQ2(registrertAt: Instant) =
    update(
        """
        INSERT INTO innsynslogg(aktor, funksjon, korrelasjons_id, status, registrert_at, avsluttet_at, miljo, avsender_klient_id)
        VALUES ('audit-user', 'hent liste', :korrelasjonsId, 'FULLFORT', :registrertAt, :registrertAt, 'Q2', :klientId)
        """.trimIndent(),
        mapOf(
            "korrelasjonsId" to UUID.randomUUID().toString(),
            "registrertAt" to registrertAt.tilDatabaseTid(),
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

internal fun NamedParameterJdbcOperations.enesteInnsynsressurstype(): String? =
    jdbcOperations.queryForObject<String>("SELECT subjekt_ressurstype FROM innsynslogg")

internal fun NamedParameterJdbcOperations.enesteInnsynsloggId(): Long =
    requireNotNull(jdbcOperations.queryForObject<Long>("SELECT id FROM innsynslogg"))

internal fun NamedParameterJdbcOperations.endreInnsynsfunksjon(id: Long, funksjon: String) =
    update("UPDATE innsynslogg SET funksjon = :funksjon WHERE id = :id", mapOf("id" to id, "funksjon" to funksjon))

internal fun NamedParameterJdbcOperations.nullstillBestillingOgInnsyn() =
    jdbcOperations.execute("TRUNCATE TABLE innsynslogg, bestillingslogg, bestilling CASCADE")

internal fun org.springframework.jdbc.core.JdbcOperations.tømInnsynsloggUtenKaskade() =
    execute("TRUNCATE TABLE innsynslogg")

internal fun org.springframework.jdbc.core.JdbcOperations.hentEnesteInnsynsloggId() =
    queryForObject("SELECT id FROM innsynslogg", Long::class.java)

internal fun org.springframework.jdbc.core.JdbcOperations.hentEnestePolInnsyn() =
    queryForMap(
        """
        SELECT aktor, miljo, avsender_klient_id, funksjon, subjekt_type, subjekt,
               begrunnelse, korrelasjons_id, status, feilarsak, registrert_at, avsluttet_at
        FROM innsynslogg
        """.trimIndent(),
    )

internal fun org.springframework.jdbc.core.JdbcOperations.antallBestillinger() =
    queryForObject("SELECT count(*) FROM bestilling", Int::class.java)

internal fun org.springframework.jdbc.core.JdbcOperations.antallInnsynslogger() =
    queryForObject("SELECT count(*) FROM innsynslogg", Int::class.java)
