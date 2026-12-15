package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Avstemmingsutfall
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling.Bestillingsstatus
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.BestillingDigest
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.NyBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Opprettelse
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Overstyring
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import java.sql.ResultSet
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import no.nav.pensjonopptjening.godkjenning.shared.time.optionalInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.requiredInstant
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import java.util.UUID

/** Holder alle oppslag og endringer av bestillinger strengt adskilt mellom miljøer via [avgrensTilMiljø]. */
class BestillingRepository(
    private val jdbc: NamedParameterJdbcOperations,
    private val skrivekallJson: SkrivekallJson,
) {
    private fun mapRow(rs: ResultSet): LagretBestilling {
        val id = rs.getLong("id")
        val overstyrtAv = rs.getString("overstyrt_av")
        val overstyrtAt = rs.optionalInstant("overstyrt_at")
        val overstyringsbegrunnelse = rs.getString("overstyringsbegrunnelse")
        val overstyring = if (overstyrtAv == null && overstyrtAt == null && overstyringsbegrunnelse == null) {
            null
        } else if (overstyrtAv != null && overstyrtAt != null && overstyringsbegrunnelse != null) {
            Overstyring(overstyrtAv, overstyrtAt, overstyringsbegrunnelse)
        } else {
            error("Bestilling $id har ufullstendige overstyringsdata")
        }
        val kall = skrivekallJson.les(requireNotNull(rs.getString("skrivekall_json")) { "Bestilling $id mangler skrivekall" })
        val bestillingsdigest = requireNotNull(rs.getString("bestillingsdigest")) { "Bestilling $id mangler bestillingsdigest" }
        return LagretBestilling.fraLagret(
            id = id,
            opphav = Opphav(
                miljø = Miljø.valueOf(requireNotNull(rs.getString("miljo")) { "Bestilling $id mangler miljø" }),
                avsender = KlientId(requireNotNull(rs.getObject("avsender_klient_id", UUID::class.java)) {
                    "Bestilling $id mangler avsenderklient"
                }),
            ),
            forløp = Bestillingsforløp.fraLagret(Bestillingsstatus.valueOf(rs.getString("bestillingsstatus")), overstyring),
            opprettelse = Opprettelse(
                av = requireNotNull(rs.getString("opprettet_av")) { "Bestilling $id mangler opprettet_av" },
                tidspunkt = rs.requiredInstant("opprettet_at"),
            ),
            utløperAt = rs.requiredInstant("utloper_at"),
            kall = kall,
            bestillingsdigest = BestillingDigest.fraLagret(bestillingsdigest),
            utførelse = Utførelse.from(
                status = LagretBestilling.Utførelsesstatus.valueOf(rs.getString("utforelsesstatus")),
                startetAt = rs.optionalInstant("utforelse_startet_at"),
                avsluttetAt = rs.optionalInstant("utforelse_avsluttet_at"),
                utførtAv = rs.getString("utfort_av"),
                httpStatus = rs.getObject("utforelse_http_status")?.let { (it as Number).toInt() },
                feil = rs.getString("utforelse_feil"),
            ),
        )
    }

    fun avgrensTilMiljø(miljø: Miljø): Miljøavgrenset = Miljøavgrenset(miljø)

    inner class Miljøavgrenset internal constructor(private val miljø: Miljø) {
        fun findById(id: Long): LagretBestilling? {
            return jdbc.query(
                "SELECT * FROM bestilling WHERE id = :id AND miljo = :miljo",
                MapSqlParameterSource(mapOf("id" to id, "miljo" to miljø.name)),
            ) { rs, _ -> mapRow(rs) }.firstOrNull()
        }

        fun hentVenteliste(grense: Int): List<LagretBestilling> = jdbc.query(
            """
                SELECT * FROM bestilling
                WHERE miljo = :miljo AND (
                    (bestillingsstatus = 'NY' AND (overstyrt_at IS NOT NULL OR utforelsesstatus = 'IKKE_STARTET'))
                    OR (bestillingsstatus = 'GODKJENT' AND utforelsesstatus IN ('IKKE_STARTET', 'KJORER'))
                )
                ORDER BY opprettet_at DESC, id LIMIT :grense
            """.trimIndent(),
            MapSqlParameterSource(mapOf("miljo" to miljø.name, "grense" to grense)),
        ) { rs, _ -> mapRow(rs) }

        fun hentAlleBestillinger(side: Int, storrelse: Int): List<LagretBestilling> {
            return jdbc.query(
                "SELECT * FROM bestilling WHERE miljo = :miljo ORDER BY id LIMIT :storrelse OFFSET :offset",
                MapSqlParameterSource().apply {
                    addValue("miljo", miljø.name)
                    addValue("storrelse", storrelse)
                    addValue("offset", side * storrelse)
                },
            ) { rs, _ -> mapRow(rs) }
        }

        fun opprett(ny: NyBestilling): LagretBestilling {
            require(ny.opphav.miljø == miljø) { "Bestillingen tilhører et annet miljø" }
            val digest = BestillingDigest.beregn(miljø, ny.kall)
            val opprettetAt = ny.opprettelse.tidspunkt.tilDatabaseTid()
            val lagret = jdbc.queryForObject(
                """
                    INSERT INTO bestilling (
                        miljo, avsender_klient_id, bestillingsstatus, utloper_at, skrivekall_json,
                        utforelsesstatus, bestillingsdigest,
                        opprettet_av, opprettet_at, endret_av, endret_at
                    ) VALUES (
                        :miljo, :avsenderKlientId, :bestillingsstatus, :utloperAt, CAST(:skrivekallJson AS JSON),
                        :utforelsesstatus, :bestillingsdigest,
                        :opprettetAv, :opprettetAt, :opprettetAv, :opprettetAt
                    ) RETURNING *
                """.trimIndent(),
                MapSqlParameterSource().apply {
                    addValue("miljo", miljø.name)
                    addValue("avsenderKlientId", ny.opphav.avsender.value)
                    addValue("bestillingsstatus", Bestillingsstatus.NY.name)
                    addValue("utloperAt", ny.utløperAt.tilDatabaseTid())
                    addValue("skrivekallJson", ny.kall.json)
                    addValue("utforelsesstatus", Utførelse.IkkeStartet.status.name)
                    addValue("bestillingsdigest", digest.value)
                    addValue("opprettetAv", ny.opprettelse.bestiller.value)
                    addValue("opprettetAt", opprettetAt)
                },
            ) { rs, _ -> mapRow(rs) }
            return requireNotNull(lagret)
        }

        fun markerOverride(id: Long, actor: String, reason: String, tidspunkt: Instant): Boolean = énRadEndret(
            jdbc.update(
                """UPDATE bestilling SET overstyrt_av=:actor, overstyrt_at=:at, overstyringsbegrunnelse=:reason,
                   utforelsesstatus='KJORER', utfort_av=:actor, utforelse_startet_at=:at,
                   endret_av=:actor, endret_at=:at
                   WHERE id=:id AND miljo = :miljo AND bestillingsstatus='NY' AND utforelsesstatus='IKKE_STARTET'
                     AND overstyrt_at IS NULL""",
                MapSqlParameterSource(mapOf("miljo" to miljø.name, "id" to id, "actor" to actor, "at" to tidspunkt.tilDatabaseTid(), "reason" to reason.take(1000))),
            ),
        )

        fun claimOverrideExecution(id: Long, actor: String, tidspunkt: Instant): Boolean = énRadEndret(
            jdbc.update(
                """UPDATE bestilling SET utforelsesstatus='KJORER', utfort_av=:actor, utforelse_startet_at=:at,
                   endret_av=:actor, endret_at=:at
                   WHERE id=:id AND miljo = :miljo AND bestillingsstatus='NY' AND utforelsesstatus='IKKE_STARTET'
                     AND overstyrt_av IS NOT NULL AND overstyrt_at IS NOT NULL AND overstyringsbegrunnelse IS NOT NULL""",
                MapSqlParameterSource(mapOf("miljo" to miljø.name, "id" to id, "actor" to actor, "at" to tidspunkt.tilDatabaseTid())),
            ),
        )

        fun endreStatusHvisUendret(bestilling: LagretBestilling, status: Bestillingsstatus, actor: String, tidspunkt: Instant): Boolean = énRadEndret(
            jdbc.update(
                """
                    UPDATE bestilling SET bestillingsstatus = :status, endret_av = :actor, endret_at = :tidspunkt
                    WHERE id = :id AND miljo = :miljo
                      AND bestillingsstatus = :forrigeStatus
                      AND utforelsesstatus = :forrigeUtførelsesstatus
                      AND (overstyrt_at IS NOT NULL) = :haddeOverstyring
                """.trimIndent(),
                MapSqlParameterSource().apply {
                    addValue("status", status.name)
                    addValue("actor", actor)
                    addValue("tidspunkt", tidspunkt.tilDatabaseTid())
                    addValue("miljo", miljø.name)
                    addValue("id", bestilling.id)
                    addValue("forrigeStatus", bestilling.status.name)
                    addValue("forrigeUtførelsesstatus", bestilling.utførelse.status.name)
                    addValue("haddeOverstyring", bestilling.forløp is Bestillingsforløp.Hasteoverstyrt)
                },
            ),
        )

        fun markerUtløpt(id: Long, actor: String, tidspunkt: Instant): Boolean = énRadEndret(
            jdbc.update(
                """
                    UPDATE bestilling
                    SET bestillingsstatus = 'UTLOPT', endret_av = :actor, endret_at = :tidspunkt
                    WHERE id = :id AND miljo = :miljo
                      AND bestillingsstatus = 'GODKJENT'
                      AND utforelsesstatus = 'IKKE_STARTET'
                      AND overstyrt_at IS NULL
                """.trimIndent(),
                MapSqlParameterSource(mapOf(
                    "miljo" to miljø.name, "id" to id, "actor" to actor, "tidspunkt" to tidspunkt.tilDatabaseTid(),
                )),
            ),
        )

        fun claimUtførelse(
            id: Long,
            actor: String,
            tidspunkt: Instant,
            godkjenningsfrist: Instant,
        ): Boolean = énRadEndret(
            jdbc.update(
                """
                    UPDATE bestilling b
                    SET utforelsesstatus = 'KJORER', utfort_av = :actor,
                        utforelse_startet_at = :tidspunkt, endret_av = :actor, endret_at = :tidspunkt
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
                            AND bl.opprettet_at > :godkjenningsfrist
                      )
                """.trimIndent(),
                MapSqlParameterSource(mapOf(
                    "miljo" to miljø.name, "id" to id,
                    "actor" to actor,
                    "tidspunkt" to tidspunkt.tilDatabaseTid(),
                    "godkjenningsfrist" to godkjenningsfrist.tilDatabaseTid(),
                )),
            ),
        )

        fun avstem(
            id: Long,
            actor: String,
            utfall: Avstemmingsutfall,
            tidspunkt: Instant,
            startetFørEllerVed: Instant,
        ): Boolean {
            val (status, avsluttetAt, startedAtCleared) = when (utfall) {
                Avstemmingsutfall.BEKREFTET_UTFORT ->
                    Triple(LagretBestilling.Utførelsesstatus.FULLFORT, tidspunkt, false)
                Avstemmingsutfall.BEKREFTET_IKKE_UTFORT ->
                    Triple(LagretBestilling.Utførelsesstatus.IKKE_STARTET, null, true)
            }
            return énRadEndret(
                jdbc.update(
                    """
                        UPDATE bestilling
                        SET utforelsesstatus = :status,
                            utfort_av = CASE WHEN :startedAtCleared THEN NULL ELSE utfort_av END,
                            utforelse_avsluttet_at = :avsluttetAt,
                            utforelse_http_status = NULL,
                            utforelse_feil = NULL,
                            utforelse_startet_at = CASE WHEN :startedAtCleared THEN NULL ELSE utforelse_startet_at END,
                            endret_av = :actor, endret_at = :tidspunkt
                        WHERE id = :id
                          AND miljo = :miljo
                          AND utforelsesstatus = 'KJORER'
                          AND utforelse_startet_at <= :startetForEllerVed
                    """.trimIndent(),
                    MapSqlParameterSource(mapOf(
                        "miljo" to miljø.name, "id" to id,
                        "actor" to actor,
                        "status" to status.name,
                        "avsluttetAt" to avsluttetAt?.tilDatabaseTid(),
                        "startedAtCleared" to startedAtCleared,
                        "tidspunkt" to tidspunkt.tilDatabaseTid(),
                        "startetForEllerVed" to startetFørEllerVed.tilDatabaseTid(),
                    )),
                ),
            )
        }

        fun endreUtførelsesstatus(
            id: Long,
            status: LagretBestilling.Utførelsesstatus,
            tidspunkt: Instant,
            httpStatus: Int? = null,
            feil: String? = null,
            expectedStatus: LagretBestilling.Utførelsesstatus = LagretBestilling.Utførelsesstatus.KJORER,
        ): Boolean {
            require(status == LagretBestilling.Utførelsesstatus.FULLFORT || status == LagretBestilling.Utførelsesstatus.FEILET) {
                "Kun terminal utførelsesstatus kan lagres her"
            }
            return énRadEndret(
                jdbc.update(
                    """
                        UPDATE bestilling
                        SET utforelsesstatus = :status,
                            utforelse_avsluttet_at = :tidspunkt,
                            utforelse_http_status = :httpStatus,
                            utforelse_feil = :feil,
                            endret_av = utfort_av,
                            endret_at = :tidspunkt
                        WHERE id = :id AND miljo = :miljo
                          AND utforelsesstatus = :expectedStatus
                    """.trimIndent(),
                    MapSqlParameterSource().apply {
                        addValue("status", status.name)
                        addValue("expectedStatus", expectedStatus.name)
                        addValue("tidspunkt", tidspunkt.tilDatabaseTid())
                        addValue("httpStatus", httpStatus)
                        addValue("feil", feil?.take(500))
                        addValue("miljo", miljø.name)
                        addValue("id", id)
                    },
                ),
            )
        }

        private fun énRadEndret(oppdaterteRader: Int): Boolean = when (oppdaterteRader) {
            1 -> true
            0 -> false
            else -> error("Forventet maks én oppdatert rad, fikk $oppdaterteRader")
        }

    }

}
