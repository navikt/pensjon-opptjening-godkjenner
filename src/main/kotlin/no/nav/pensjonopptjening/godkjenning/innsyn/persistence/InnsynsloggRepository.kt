package no.nav.pensjonopptjening.godkjenning.innsyn.persistence

import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjektType
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfeilårsak
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynslogg
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsstatus
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.RegistrertKall
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import tools.jackson.databind.ObjectMapper

class InnsynsloggRepository(
    private val jdbc: NamedParameterJdbcOperations,
    private val objectMapper: ObjectMapper,
) {
    private val radMapper = InnsynsloggRadMapper(objectMapper)

    fun registrerKallIntensjon(
        handlingId: String,
        kilde: Opphav,
        actor: Navident,
        funksjon: Innsynsfunksjon,
        subjekt: InnsynsSubjekt?,
        begrunnelse: Begrunnelse?,
        parametere: Map<String, String> = emptyMap(),
    ): RegistrertKall {
        val [subjektType, subjektVerdi] = radMapper.subjektKolonner(subjekt)
        return requireNotNull(
            jdbc.queryForObject(
                """
                WITH nytt_kall AS MATERIALIZED (
                    SELECT gen_random_uuid()::text AS kall_id
                )
                INSERT INTO innsynslogg(
                    handling_id, miljo, avsender_klient_id, aktor,
                    subjekt_type, subjekt, begrunnelse,
                    startet_at, oppdatert_at, kall
                )
                SELECT
                    :handlingId, :miljo, :klientId, :aktor,
                    :subjektType, :subjekt, :begrunnelse,
                    statement_timestamp(), statement_timestamp(),
                    jsonb_build_array(
                        jsonb_build_object(
                            'kallId', nytt_kall.kall_id,
                            'funksjon', :funksjon,
                            'status', 'INTENSJON',
                            'feilarsak', NULL,
                            'parametere', CAST(:parametere AS JSONB),
                            'startetAt', to_jsonb(statement_timestamp()),
                            'avsluttetAt', NULL
                        )
                    )
                FROM nytt_kall
                ON CONFLICT ON CONSTRAINT uq_innsynslogg_handling DO UPDATE
                SET kall = innsynslogg.kall || EXCLUDED.kall,
                    begrunnelse = COALESCE(innsynslogg.begrunnelse, EXCLUDED.begrunnelse),
                    oppdatert_at = GREATEST(innsynslogg.oppdatert_at, statement_timestamp())
                RETURNING innsynslogg.*, (SELECT kall_id FROM nytt_kall) AS ny_kall_id
                """.trimIndent(),
                params(
                    "handlingId" to handlingId,
                    "miljo" to kilde.miljø.name,
                    "klientId" to kilde.avsender.value,
                    "aktor" to actor.value,
                    "subjektType" to subjektType,
                    "subjekt" to subjektVerdi,
                    "begrunnelse" to begrunnelse?.value,
                    "funksjon" to funksjon.value,
                    "parametere" to objectMapper.writeValueAsString(parametere),
                ),
            ) { rs, _ ->
                RegistrertKall(
                    logg = radMapper.map(rs),
                    kallId = requireNotNull(rs.getString("ny_kall_id")) { "Mangler generert kallId" },
                )
            },
        )
    }

    fun markerKallFullført(id: Long, kallId: String): Innsynslogg? =
        avsluttKall(id, kallId, Innsynsstatus.FULLFORT, null)

    fun markerKallFeilet(id: Long, kallId: String, årsak: Innsynsfeilårsak): Innsynslogg? =
        avsluttKall(id, kallId, Innsynsstatus.FEILET, årsak)

    fun finnVedId(miljø: Miljø, id: Long): Innsynslogg? = jdbc.query(
        "SELECT * FROM innsynslogg WHERE miljo = :miljo AND id = :id",
        params("miljo" to miljø.name, "id" to id),
    ) { rs, _ -> radMapper.map(rs) }.firstOrNull()

    fun finn(
        miljø: Miljø,
        fra: Instant,
        til: Instant,
        actor: String?,
        subjekt: String?,
        subjektType: InnsynsSubjektType?,
        status: Innsynsstatus?,
        limit: Int,
    ): List<Innsynslogg> = jdbc.query(
        """
        SELECT * FROM innsynslogg
        WHERE miljo = :miljo
          AND startet_at >= :fra
          AND startet_at <= :til
          AND (CAST(:actor AS VARCHAR) IS NULL OR LOWER(aktor) = LOWER(:actor))
          AND (CAST(:subjekt AS VARCHAR) IS NULL OR subjekt = :subjekt)
          AND (
              CAST(:subjektType AS VARCHAR) IS NULL
              OR (:subjektType = 'RESSURS' AND subjekt_type IS NOT NULL AND subjekt_type NOT IN (:kjenteSubjektTyper))
              OR subjekt_type = :subjektType
          )
          AND (
              CAST(:status AS VARCHAR) IS NULL
              OR EXISTS (SELECT 1 FROM jsonb_array_elements(kall) AS elem WHERE elem->>'status' = :status)
          )
        ORDER BY startet_at DESC
        LIMIT :limit
        """.trimIndent(),
        params(
            "miljo" to miljø.name,
            "fra" to fra.tilDatabaseTid(),
            "til" to til.tilDatabaseTid(),
            "actor" to actor.normalisert(),
            "subjekt" to subjekt.normalisert(),
            "subjektType" to subjektType?.name,
            "kjenteSubjektTyper" to kjenteSubjektTyper,
            "status" to status?.name,
            "limit" to limit,
        ),
    ) { rs, _ -> radMapper.map(rs) }

    private fun avsluttKall(id: Long, kallId: String, status: Innsynsstatus, årsak: Innsynsfeilårsak?): Innsynslogg? =
        jdbc.query(
            """
            UPDATE innsynslogg
            SET kall = (
                    SELECT jsonb_agg(
                        CASE
                            WHEN elem->>'kallId' = :kallId AND elem->>'status' = 'INTENSJON' THEN
                                elem || jsonb_build_object(
                                    'status', :status,
                                    'feilarsak', CAST(:feilarsak AS TEXT),
                                    'avsluttetAt', to_jsonb(statement_timestamp())
                                )
                            ELSE elem
                        END
                        ORDER BY idx
                    )
                    FROM jsonb_array_elements(kall) WITH ORDINALITY AS t(elem, idx)
                ),
                oppdatert_at = GREATEST(innsynslogg.oppdatert_at, statement_timestamp())
            WHERE id = :id
              AND EXISTS (
                  SELECT 1
                  FROM jsonb_array_elements(kall) AS elem
                  WHERE elem->>'kallId' = :kallId AND elem->>'status' = 'INTENSJON'
              )
            RETURNING *
            """.trimIndent(),
            params(
                "id" to id,
                "kallId" to kallId,
                "status" to status.name,
                "feilarsak" to årsak?.name,
            ),
        ) { rs, _ -> radMapper.map(rs) }.firstOrNull()

    private fun String?.normalisert(): String? = this?.trim()?.takeIf(String::isNotEmpty)

    private fun params(vararg par: Pair<String, Any?>): MapSqlParameterSource =
        MapSqlParameterSource().apply {
            for ([navn, verdi] in par) {
                addValue(navn, verdi)
            }
        }

    private companion object {
        val kjenteSubjektTyper: List<String> = listOf(
            InnsynsSubjektType.FNR.name,
            InnsynsSubjektType.PERSON_ID.name,
            InnsynsSubjektType.BEHANDLING.name,
        )
    }
}
