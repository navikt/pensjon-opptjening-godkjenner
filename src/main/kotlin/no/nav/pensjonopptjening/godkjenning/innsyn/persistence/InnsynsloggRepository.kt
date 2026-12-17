package no.nav.pensjonopptjening.godkjenning.innsyn.persistence

import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjektType
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfeilårsak
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynskall
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynslogg
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsstatus
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsutfall
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.RegistrertKall
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.RessursId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Ressurstype
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.time.requiredInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import tools.jackson.databind.ObjectMapper

class InnsynsloggRepository(
    private val jdbc: NamedParameterJdbcOperations,
    private val objectMapper: ObjectMapper,
) {
    fun registrerKallIntensjon(
        handlingId: String,
        kilde: Opphav,
        actor: Navident,
        funksjon: Innsynsfunksjon,
        subjekt: InnsynsSubjekt?,
        begrunnelse: Begrunnelse?,
        parametere: Map<String, String> = emptyMap(),
    ): RegistrertKall {
        val kallId = UUID.randomUUID().toString()
        val [subjektType, subjektVerdi] = subjekt.tilKolonner()
        val logg = requireNotNull(
            jdbc.queryForObject(
                """
                INSERT INTO innsynslogg(
                    handling_id, miljo, avsender_klient_id, aktor,
                    subjekt_type, subjekt, begrunnelse,
                    startet_at, oppdatert_at, kall
                )
                VALUES (
                    :handlingId, :miljo, :klientId, :aktor,
                    :subjektType, :subjekt, :begrunnelse,
                    statement_timestamp(), statement_timestamp(),
                    jsonb_build_array(
                        jsonb_build_object(
                            'kallId', :kallId,
                            'funksjon', :funksjon,
                            'status', 'INTENSJON',
                            'feilarsak', NULL,
                            'parametere', CAST(:parametere AS JSONB),
                            'startetAt', to_jsonb(statement_timestamp()),
                            'avsluttetAt', NULL
                        )
                    )
                )
                ON CONFLICT ON CONSTRAINT uq_innsynslogg_handling DO UPDATE
                SET kall = innsynslogg.kall || EXCLUDED.kall,
                    begrunnelse = COALESCE(innsynslogg.begrunnelse, EXCLUDED.begrunnelse),
                    oppdatert_at = GREATEST(innsynslogg.oppdatert_at, statement_timestamp())
                RETURNING *
                """.trimIndent(),
                MapSqlParameterSource(
                    mapOf(
                        "handlingId" to handlingId,
                        "miljo" to kilde.miljø.name,
                        "klientId" to kilde.avsender.value,
                        "aktor" to actor.value,
                        "subjektType" to subjektType,
                        "subjekt" to subjektVerdi,
                        "begrunnelse" to begrunnelse?.value,
                        "kallId" to kallId,
                        "funksjon" to funksjon.value,
                        "parametere" to objectMapper.writeValueAsString(parametere),
                    ),
                ),
            ) { rs, _ -> mapRow(rs) },
        )
        return RegistrertKall(logg = logg, kallId = kallId)
    }

    fun markerKallFullført(id: Long, kallId: String): Innsynslogg? =
        avsluttKall(id, kallId, Innsynsstatus.FULLFORT, null)

    fun markerKallFeilet(id: Long, kallId: String, årsak: Innsynsfeilårsak): Innsynslogg? =
        avsluttKall(id, kallId, Innsynsstatus.FEILET, årsak)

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
            MapSqlParameterSource(
                mapOf(
                    "id" to id,
                    "kallId" to kallId,
                    "status" to status.name,
                    "feilarsak" to årsak?.name,
                ),
            ),
        ) { rs, _ -> mapRow(rs) }.firstOrNull()

    fun finnVedId(miljø: Miljø, id: Long): Innsynslogg? = jdbc.query(
        "SELECT * FROM innsynslogg WHERE miljo = :miljo AND id = :id",
        MapSqlParameterSource(mapOf("miljo" to miljø.name, "id" to id)),
    ) { rs, _ -> mapRow(rs) }.firstOrNull()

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
              OR (:subjektType = 'RESSURS' AND subjekt_type IS NOT NULL AND subjekt_type NOT IN ('FNR', 'PERSON_ID', 'BEHANDLING'))
              OR subjekt_type = :subjektType
          )
          AND (
              CAST(:status AS VARCHAR) IS NULL
              OR EXISTS (SELECT 1 FROM jsonb_array_elements(kall) AS elem WHERE elem->>'status' = :status)
          )
        ORDER BY startet_at DESC
        LIMIT :limit
        """.trimIndent(),
        MapSqlParameterSource(
            mapOf(
                "miljo" to miljø.name,
                "fra" to fra.tilDatabaseTid(),
                "til" to til.tilDatabaseTid(),
                "actor" to actor?.trim()?.takeIf(String::isNotEmpty),
                "subjekt" to subjekt?.trim()?.takeIf(String::isNotEmpty),
                "subjektType" to subjektType?.name,
                "status" to status?.name,
                "limit" to limit,
            ),
        ),
    ) { rs, _ -> mapRow(rs) }

    private fun mapRow(rs: ResultSet): Innsynslogg = Innsynslogg(
        id = rs.getLong("id"),
        handlingId = rs.getString("handling_id"),
        opphav = Opphav(
            miljø = Miljø.valueOf(rs.getString("miljo")),
            avsender = KlientId(rs.getObject("avsender_klient_id", UUID::class.java)),
        ),
        actor = Navident.fra(rs.getString("aktor")),
        subjekt = lesSubjekt(rs),
        begrunnelse = rs.getString("begrunnelse")?.let(Begrunnelse::fra),
        startetAt = rs.requiredInstant("startet_at"),
        oppdatertAt = rs.requiredInstant("oppdatert_at"),
        kall = objectMapper.readValue(rs.getString("kall"), Array<KallRad>::class.java).map(KallRad::tilDomene),
    )

    private fun lesSubjekt(rs: ResultSet): InnsynsSubjekt? {
        val type = rs.getString("subjekt_type") ?: return null
        val verdi = rs.getString("subjekt")
        return when (type) {
            "FNR" -> InnsynsSubjekt.Fnr(FnrValue.fra(verdi))
            "PERSON_ID" -> InnsynsSubjekt.PoppPersonId(PoppPersonIdValue.fra(verdi))
            "BEHANDLING" -> InnsynsSubjekt.Behandling(RessursId.fra(verdi))
            else -> InnsynsSubjekt.Ressurs(Ressurstype.fra(type), RessursId.fra(verdi))
        }
    }

    private fun InnsynsSubjekt?.tilKolonner(): Pair<String?, String?> = when (this) {
        null -> null to null
        is InnsynsSubjekt.Fnr -> "FNR" to ident.value
        is InnsynsSubjekt.PoppPersonId -> "PERSON_ID" to id.value
        is InnsynsSubjekt.Behandling -> "BEHANDLING" to id.value
        is InnsynsSubjekt.Ressurs -> type.value to id.value
    }

    private data class KallRad(
        val kallId: String,
        val funksjon: String,
        val status: Innsynsstatus,
        val feilarsak: Innsynsfeilårsak? = null,
        val parametere: Map<String, String> = emptyMap(),
        val startetAt: OffsetDateTime,
        val avsluttetAt: OffsetDateTime? = null,
    ) {
        fun tilDomene(): Innsynskall = Innsynskall(
            kallId = kallId,
            funksjon = Innsynsfunksjon.fra(funksjon),
            utfall = when (status) {
                Innsynsstatus.INTENSJON -> Innsynsutfall.Intensjon
                Innsynsstatus.FULLFORT -> Innsynsutfall.Fullført(avsluttetAt!!.toInstant())
                Innsynsstatus.FEILET -> Innsynsutfall.Feilet(avsluttetAt!!.toInstant(), feilarsak!!)
            },
            parametere = parametere,
            startetAt = startetAt.toInstant(),
        )
    }
}
