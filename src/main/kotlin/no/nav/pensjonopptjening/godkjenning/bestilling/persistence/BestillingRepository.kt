package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Avstemmingsutfall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling.Bestillingsstatus
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.NyBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Overstyring
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations

/** Holder alle oppslag og endringer av bestillinger strengt adskilt mellom miljøer via [avgrensTilMiljø]. */
class BestillingRepository(
    private val jdbc: NamedParameterJdbcOperations,
    private val skrivekallJson: SkrivekallJson,
) {
    private val radMapper = BestillingRadMapper(skrivekallJson)

    fun avgrensTilMiljø(miljø: Miljø): Miljøavgrenset = Miljøavgrenset(miljø)

    inner class Miljøavgrenset internal constructor(private val miljø: Miljø) {
        fun findById(id: Long): LagretBestilling? = hentBestillinger(
            "SELECT * FROM bestilling WHERE id = :id AND miljo = :miljo",
            "id" to id,
        ).firstOrNull()

        fun hentArbeidsliste(aktør: Navident): List<Arbeidslistepost> = jdbc.query(
            """
                SELECT b.*, (
                    SELECT detaljer FROM bestillingslogg
                    WHERE bestilling_id = b.id AND hendelse = 'AVVIST'
                    ORDER BY id DESC LIMIT 1
                ) AS avvisningsgrunn
                FROM bestilling b
                WHERE miljo = :miljo AND utdatert_at IS NULL
                  AND skrivekall_json ->> 'handling' IN (:handlinger)
                  AND (bestillingsstatus = 'NY'
                       OR (bestillingsstatus = 'GODKJENT' AND utforelsesstatus IN ('KJORER', 'IKKE_STARTET'))
                       OR (bestillingsstatus = 'AVIST' AND lower(opprettet_av) = lower(:aktor)))
                ORDER BY id DESC
            """.trimIndent(),
            miljøParams(
                "aktor" to aktør.value,
                "handlinger" to SkrivekallJson.arbeidslisteHandlinger,
            ),
        ) { rs, _ -> radMapper.mapArbeidslistepost(rs) }

        fun hentVenteliste(grense: Int): List<LagretBestilling> = hentBestillinger(
            """
                SELECT * FROM bestilling
                WHERE miljo = :miljo AND (
                    (bestillingsstatus = 'NY' AND (overstyrt_at IS NOT NULL OR utforelsesstatus = 'IKKE_STARTET'))
                    OR (bestillingsstatus = 'GODKJENT' AND utforelsesstatus IN ('IKKE_STARTET', 'KJORER'))
                )
                ORDER BY opprettet_at DESC, id LIMIT :grense
            """.trimIndent(),
            "grense" to grense,
        )

        fun hentAlleBestillinger(side: Int, storrelse: Int): List<LagretBestilling> = hentBestillinger(
            "SELECT * FROM bestilling WHERE miljo = :miljo AND utdatert_at IS NULL ORDER BY id LIMIT :storrelse OFFSET :offset",
            "storrelse" to storrelse,
            "offset" to side * storrelse,
        )

        fun opprett(ny: NyBestilling): LagretBestilling {
            require(ny.opphav.miljø == miljø) { "Bestillingen tilhører et annet miljø" }
            val kall = skrivekallJson.lagre(ny.grunnlag)
            val digest = BestillingDigest.beregn(miljø, kall)
            val opprettetAt = ny.opprettelse.tidspunkt.tilDatabaseTid()
            return requireNotNull(
                jdbc.queryForObject(
                    """
                        INSERT INTO bestilling (
                            miljo, avsender_klient_id, bestillingsstatus, skrivekall_json,
                            utforelsesstatus, bestillingsdigest,
                            opprettet_av, opprettet_at, endret_av, endret_at
                        ) VALUES (
                            :miljo, :avsenderKlientId, :bestillingsstatus, CAST(:skrivekallJson AS JSON),
                            :utforelsesstatus, :bestillingsdigest,
                            :opprettetAv, :opprettetAt, :opprettetAv, :opprettetAt
                        ) RETURNING *
                    """.trimIndent(),
                    miljøParams(
                        "avsenderKlientId" to ny.opphav.avsender.value,
                        "bestillingsstatus" to Bestillingsstatus.NY.name,
                        "skrivekallJson" to kall.json,
                        "utforelsesstatus" to Utførelse.IkkeStartet.status.name,
                        "bestillingsdigest" to digest.value,
                        "opprettetAv" to ny.opprettelse.bestiller.value,
                        "opprettetAt" to opprettetAt,
                    ),
                ) { rs, _ -> radMapper.map(rs) },
            )
        }

        fun endreStatusHvisUendret(
            bestilling: LagretBestilling,
            status: Bestillingsstatus,
            aktør: Navident,
            tidspunkt: Instant,
        ): Boolean = oppdaterÉnRad(
            """
                UPDATE bestilling
                SET bestillingsstatus = :status, endret_av = :aktor, endret_at = :tidspunkt
                WHERE id = :id AND miljo = :miljo
                  AND bestillingsstatus = :forrigeStatus
                  AND utforelsesstatus = :forrigeUtforelsesstatus
                  AND (overstyrt_at IS NOT NULL) = :haddeOverstyring
            """.trimIndent(),
            "id" to bestilling.id,
            "status" to status.name,
            "aktor" to aktør.value,
            "tidspunkt" to tidspunkt.tilDatabaseTid(),
            "forrigeStatus" to bestilling.status.name,
            "forrigeUtforelsesstatus" to bestilling.utførelse.status.name,
            "haddeOverstyring" to (bestilling.forløp is Bestillingsforløp.Hasteoverstyrt),
        )

        fun markerUtløpt(id: Long, aktør: Navident, tidspunkt: Instant): Boolean = oppdaterÉnRad(
            """
                UPDATE bestilling
                SET bestillingsstatus = 'UTLOPT', endret_av = :aktor, endret_at = :tidspunkt
                WHERE id = :id AND miljo = :miljo
                  AND bestillingsstatus = 'GODKJENT'
                  AND utforelsesstatus = 'IKKE_STARTET'
                  AND overstyrt_at IS NULL
            """.trimIndent(),
            "id" to id,
            "aktor" to aktør.value,
            "tidspunkt" to tidspunkt.tilDatabaseTid(),
        )

        fun bekreftAvvisning(id: Long, aktør: Navident, tidspunkt: Instant): Boolean = oppdaterÉnRad(
            """
                UPDATE bestilling
                SET utdatert_at = :tidspunkt, endret_av = :aktor, endret_at = :tidspunkt
                WHERE id = :id AND miljo = :miljo
                  AND lower(opprettet_av) = lower(:aktor)
                  AND bestillingsstatus = 'AVIST'
                  AND utdatert_at IS NULL
            """.trimIndent(),
            "id" to id,
            "aktor" to aktør.value,
            "tidspunkt" to tidspunkt.tilDatabaseTid(),
        )

        fun krevUtførelse(
            id: Long,
            aktør: Navident,
            tidspunkt: Instant,
            godkjenningsfrist: Instant,
        ): Boolean = oppdaterÉnRad(
            """
                UPDATE bestilling b
                SET utforelsesstatus = 'KJORER', utfort_av = :aktor,
                    utforelse_startet_at = :tidspunkt, endret_av = :aktor, endret_at = :tidspunkt
                WHERE b.id = :id AND b.miljo = :miljo
                  AND b.bestillingsstatus = 'GODKJENT'
                  AND b.utforelsesstatus = 'IKKE_STARTET'
                  AND b.overstyrt_at IS NULL
                  AND EXISTS (
                      SELECT 1
                      FROM bestillingslogg bl
                      WHERE bl.bestilling_id = b.id
                        AND bl.hendelse = 'GODKJENT'
                        AND bl.bestillingsdigest = b.bestillingsdigest
                        AND (b.utloper_at IS NULL OR bl.opprettet_at > :godkjenningsfrist)
                  )
            """.trimIndent(),
            "id" to id,
            "aktor" to aktør.value,
            "tidspunkt" to tidspunkt.tilDatabaseTid(),
            "godkjenningsfrist" to godkjenningsfrist.tilDatabaseTid(),
        )

        fun markerOverstyring(id: Long, overstyring: Overstyring): Boolean = oppdaterÉnRad(
            """
                UPDATE bestilling
                SET overstyrt_av = :aktor, overstyrt_at = :tidspunkt, overstyringsbegrunnelse = :begrunnelse,
                    utforelsesstatus = 'KJORER', utfort_av = :aktor, utforelse_startet_at = :tidspunkt,
                    endret_av = :aktor, endret_at = :tidspunkt
                WHERE id = :id AND miljo = :miljo
                  AND bestillingsstatus = 'NY'
                  AND utforelsesstatus = 'IKKE_STARTET'
                  AND overstyrt_at IS NULL
            """.trimIndent(),
            "id" to id,
            "aktor" to overstyring.overstyrtAv.value,
            "tidspunkt" to overstyring.tidspunkt.tilDatabaseTid(),
            "begrunnelse" to overstyring.begrunnelse.value,
        )

        fun krevOverstyringsutførelse(id: Long, aktør: Navident, tidspunkt: Instant): Boolean = oppdaterÉnRad(
            """
                UPDATE bestilling
                SET utforelsesstatus = 'KJORER', utfort_av = :aktor, utforelse_startet_at = :tidspunkt,
                    endret_av = :aktor, endret_at = :tidspunkt
                WHERE id = :id AND miljo = :miljo
                  AND bestillingsstatus = 'NY'
                  AND utforelsesstatus = 'IKKE_STARTET'
                  AND overstyrt_av IS NOT NULL
                  AND overstyrt_at IS NOT NULL
                  AND overstyringsbegrunnelse IS NOT NULL
            """.trimIndent(),
            "id" to id,
            "aktor" to aktør.value,
            "tidspunkt" to tidspunkt.tilDatabaseTid(),
        )

        fun registrerUtførelsesresultat(id: Long, utførelse: Utførelse.Avsluttet): Boolean = oppdaterÉnRad(
            """
                UPDATE bestilling
                SET utforelsesstatus = :status,
                    utforelse_avsluttet_at = :avsluttetAt,
                    utforelse_http_status = :httpStatus,
                    utforelse_feil = :feil,
                    endret_av = utfort_av,
                    endret_at = :avsluttetAt
                WHERE id = :id AND miljo = :miljo
                  AND utforelsesstatus = 'KJORER'
            """.trimIndent(),
            "id" to id,
            "status" to utførelse.status.name,
            "avsluttetAt" to utførelse.avsluttetAt.tilDatabaseTid(),
            "httpStatus" to utførelse.httpStatus,
            "feil" to (utførelse as? Utførelse.Feilet)?.feil,
        )

        fun avstem(
            id: Long,
            aktør: Navident,
            utfall: Avstemmingsutfall,
            tidspunkt: Instant,
            startetFørEllerVed: Instant,
        ): Boolean = when (utfall) {
            Avstemmingsutfall.BEKREFTET_UTFORT -> markerAvstemtFullført(id, aktør, tidspunkt, startetFørEllerVed)
            Avstemmingsutfall.BEKREFTET_IKKE_UTFORT -> tilbakestillEtterAvstemming(id, aktør, tidspunkt, startetFørEllerVed)
        }

        private fun markerAvstemtFullført(
            id: Long,
            aktør: Navident,
            tidspunkt: Instant,
            startetFørEllerVed: Instant,
        ): Boolean = oppdaterÉnRad(
            """
                UPDATE bestilling
                SET utforelsesstatus = 'FULLFORT',
                    utforelse_avsluttet_at = :tidspunkt,
                    utforelse_http_status = NULL,
                    utforelse_feil = NULL,
                    endret_av = :aktor,
                    endret_at = :tidspunkt
                WHERE id = :id AND miljo = :miljo
                  AND utforelsesstatus = 'KJORER'
                  AND utforelse_startet_at <= :startetForEllerVed
            """.trimIndent(),
            "id" to id,
            "aktor" to aktør.value,
            "tidspunkt" to tidspunkt.tilDatabaseTid(),
            "startetForEllerVed" to startetFørEllerVed.tilDatabaseTid(),
        )

        private fun tilbakestillEtterAvstemming(
            id: Long,
            aktør: Navident,
            tidspunkt: Instant,
            startetFørEllerVed: Instant,
        ): Boolean = oppdaterÉnRad(
            """
                UPDATE bestilling
                SET utforelsesstatus = 'IKKE_STARTET',
                    utfort_av = NULL,
                    utforelse_startet_at = NULL,
                    utforelse_avsluttet_at = NULL,
                    utforelse_http_status = NULL,
                    utforelse_feil = NULL,
                    endret_av = :aktor,
                    endret_at = :tidspunkt
                WHERE id = :id AND miljo = :miljo
                  AND utforelsesstatus = 'KJORER'
                  AND utforelse_startet_at <= :startetForEllerVed
            """.trimIndent(),
            "id" to id,
            "aktor" to aktør.value,
            "tidspunkt" to tidspunkt.tilDatabaseTid(),
            "startetForEllerVed" to startetFørEllerVed.tilDatabaseTid(),
        )

        private fun hentBestillinger(sql: String, vararg par: Pair<String, Any?>): List<LagretBestilling> =
            jdbc.query(sql, miljøParams(*par)) { rs, _ -> radMapper.map(rs) }

        private fun oppdaterÉnRad(sql: String, vararg par: Pair<String, Any?>): Boolean =
            when (val oppdaterteRader = jdbc.update(sql, miljøParams(*par))) {
                1 -> true
                0 -> false
                else -> error("Forventet maks én oppdatert rad, fikk $oppdaterteRader")
            }

        private fun miljøParams(vararg par: Pair<String, Any?>): MapSqlParameterSource =
            MapSqlParameterSource().apply {
                addValue("miljo", miljø.name)
                for ([navn, verdi] in par) {
                    addValue(navn, verdi)
                }
            }
    }
}

data class Arbeidslistepost(val bestilling: LagretBestilling, val avvisningsgrunn: String?)
