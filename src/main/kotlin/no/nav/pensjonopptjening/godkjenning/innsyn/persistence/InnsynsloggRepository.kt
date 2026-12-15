package no.nav.pensjonopptjening.godkjenning.innsyn.persistence

import java.sql.ResultSet
import java.time.Instant
import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjektType
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfeilårsak
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynslogg
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsstatus
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsutfall
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.KorrelasjonsId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.RessursId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Ressurstype
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.time.optionalInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.requiredInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations

class InnsynsloggRepository(private val jdbc: NamedParameterJdbcOperations) {
    fun lagreIntensjon(
        actor: Navident,
        funksjon: Innsynsfunksjon,
        subjekt: InnsynsSubjekt?,
        begrunnelse: Begrunnelse?,
        korrelasjonsId: KorrelasjonsId,
        kilde: Opphav,
    ): Innsynslogg = requireNotNull(
        jdbc.queryForObject(
            """
            INSERT INTO innsynslogg
                (aktor, funksjon, subjekt_type, subjekt, subjekt_ressurstype,
                 begrunnelse, korrelasjons_id, status, feilarsak,
                 registrert_at, avsluttet_at, miljo, avsender_klient_id)
            VALUES
                (:aktor, :funksjon, :subjektType, :subjekt, :subjektRessurstype,
                 :begrunnelse, :korrelasjonsId, 'INTENSJON', NULL,
                 statement_timestamp(), NULL, :miljo, :klientId)
            RETURNING *
            """.trimIndent(),
            MapSqlParameterSource(
                mapOf(
                    "aktor" to actor.value,
                    "funksjon" to funksjon.value,
                    "begrunnelse" to begrunnelse?.value,
                    "korrelasjonsId" to korrelasjonsId.value,
                    "miljo" to kilde.miljø.name,
                    "klientId" to kilde.avsender.value,
                ) + subjekt.toSqlParameters(),
            ),
        ) { rs, _ -> mapRow(rs) },
    )

    fun markerFullført(opphav: Opphav, actor: Navident, id: Long): Innsynslogg? = jdbc.query(
        """
        UPDATE innsynslogg
        SET status = 'FULLFORT', avsluttet_at = statement_timestamp()
        WHERE miljo = :miljo
          AND avsender_klient_id = :klientId
          AND LOWER(aktor) = LOWER(:aktor)
          AND id = :id
          AND status = 'INTENSJON'
        RETURNING *
        """.trimIndent(),
        MapSqlParameterSource(
            mapOf(
                "miljo" to opphav.miljø.name,
                "klientId" to opphav.avsender.value,
                "aktor" to actor.value,
                "id" to id,
            ),
        ),
    ) { rs, _ -> mapRow(rs) }.firstOrNull()

    fun markerFeilet(opphav: Opphav, actor: Navident, id: Long, årsak: Innsynsfeilårsak): Innsynslogg? = jdbc.query(
        """
        UPDATE innsynslogg
        SET status = 'FEILET', feilarsak = :feilarsak, avsluttet_at = statement_timestamp()
        WHERE miljo = :miljo
          AND avsender_klient_id = :klientId
          AND LOWER(aktor) = LOWER(:aktor)
          AND id = :id
          AND status = 'INTENSJON'
        RETURNING *
        """.trimIndent(),
        MapSqlParameterSource(
            mapOf(
                "miljo" to opphav.miljø.name,
                "klientId" to opphav.avsender.value,
                "aktor" to actor.value,
                "id" to id,
                "feilarsak" to årsak.name,
            ),
        ),
    ) { rs, _ -> mapRow(rs) }.firstOrNull()

    fun finnVedId(miljø: Miljø, id: Long): Innsynslogg? = jdbc.query(
        """
            SELECT *
            FROM innsynslogg
            WHERE miljo = :miljo AND id = :id
        """.trimIndent(),
        MapSqlParameterSource(mapOf("miljo" to miljø.name, "id" to id)),
    ) { rs, _ -> mapRow(rs) }.firstOrNull()

    fun finn(
        miljø: Miljø,
        fra: Instant,
        til: Instant,
        actor: String?,
        subjekt: String?,
        subjektType: InnsynsSubjektType?,
        status: Innsynsstatus? = null,
        limit: Int,
    ): List<Innsynslogg> = jdbc.query(
        """
            SELECT *
            FROM innsynslogg
            WHERE miljo = :miljo
              AND registrert_at >= :fra
              AND registrert_at < :til
              AND (CAST(:aktor AS VARCHAR) IS NULL OR LOWER(aktor) = LOWER(:aktor))
              AND (CAST(:subjekt AS VARCHAR) IS NULL OR subjekt = :subjekt)
              AND (CAST(:subjektType AS VARCHAR) IS NULL OR subjekt_type = :subjektType)
              AND (CAST(:status AS VARCHAR) IS NULL OR status = :status)
            ORDER BY registrert_at DESC
            LIMIT :limit
        """.trimIndent(),
        MapSqlParameterSource(
            mapOf(
                "miljo" to miljø.name,
                "fra" to fra.tilDatabaseTid(),
                "til" to til.tilDatabaseTid(),
                "aktor" to actor,
                "subjekt" to subjekt,
                "subjektType" to subjektType?.name,
                "status" to status?.name,
                "limit" to limit.coerceIn(1, 1000),
            ),
        ),
    ) { rs, _ -> mapRow(rs) }

    private fun mapRow(rs: ResultSet): Innsynslogg = Innsynslogg(
        id = rs.getLong("id"),
        opphav = Opphav(
            miljø = Miljø.valueOf(rs.getString("miljo")),
            avsender = KlientId(rs.getObject("avsender_klient_id", UUID::class.java)),
        ),
        actor = Navident.fra(rs.getString("aktor")),
        funksjon = Innsynsfunksjon.fra(rs.getString("funksjon")),
        subjekt = lesSubjekt(rs),
        begrunnelse = rs.getString("begrunnelse")?.let(Begrunnelse::fra),
        korrelasjonsId = KorrelasjonsId.fra(rs.getString("korrelasjons_id")),
        registrertAt = rs.requiredInstant("registrert_at"),
        utfall = lesUtfall(rs),
    )

    private fun lesUtfall(rs: ResultSet): Innsynsutfall {
        val statusNavn = rs.getString("status")
        val status = Innsynsstatus.fraNavnEllerNull(statusNavn) ?: error("Ukjent status i innsynslogg: $statusNavn")
        val avsluttetAt = rs.optionalInstant("avsluttet_at")
        val feilårsak = rs.getString("feilarsak")
        return when (status) {
            Innsynsstatus.INTENSJON -> {
                check(avsluttetAt == null && feilårsak == null) { "INTENSJON kan ikke ha avsluttet_at eller feilarsak" }
                Innsynsutfall.Intensjon
            }

            Innsynsstatus.FULLFORT -> {
                check(feilårsak == null) { "FULLFORT kan ikke ha feilarsak" }
                Innsynsutfall.Fullført(checkNotNull(avsluttetAt) { "FULLFORT krever avsluttet_at" })
            }

            Innsynsstatus.FEILET -> {
                val årsak = checkNotNull(feilårsak?.let(Innsynsfeilårsak::fraNavnEllerNull)) {
                    "FEILET krever gyldig feilarsak: $feilårsak"
                }
                Innsynsutfall.Feilet(checkNotNull(avsluttetAt) { "FEILET krever avsluttet_at" }, årsak)
            }
        }
    }

    private fun lesSubjekt(rs: ResultSet): InnsynsSubjekt? {
        val navn = rs.getString("subjekt_type") ?: return null
        val type = InnsynsSubjektType.fraNavnEllerNull(navn) ?: error("Ukjent subjekt-type i innsynslogg: $navn")
        return when (type) {
            InnsynsSubjektType.FNR -> InnsynsSubjekt.Fnr(FnrValue.fra(rs.getString("subjekt")))
            InnsynsSubjektType.PERSON_ID -> InnsynsSubjekt.PoppPersonId(PoppPersonIdValue.fra(rs.getString("subjekt")))
            InnsynsSubjektType.BEHANDLING -> InnsynsSubjekt.Behandling(RessursId.fra(rs.getString("subjekt")))
            InnsynsSubjektType.RESSURS -> InnsynsSubjekt.Ressurs(
                type = Ressurstype.fra(rs.getString("subjekt_ressurstype")),
                id = RessursId.fra(rs.getString("subjekt")),
            )
        }
    }

    private fun InnsynsSubjekt?.toSqlParameters(): Map<String, Any?> = when (this) {
        null -> mapOf("subjektType" to null, "subjekt" to null, "subjektRessurstype" to null)
        is InnsynsSubjekt.Fnr -> mapOf(
            "subjektType" to InnsynsSubjektType.FNR.name,
            "subjekt" to ident.value,
            "subjektRessurstype" to null,
        )

        is InnsynsSubjekt.PoppPersonId -> mapOf(
            "subjektType" to InnsynsSubjektType.PERSON_ID.name,
            "subjekt" to id.value,
            "subjektRessurstype" to null,
        )

        is InnsynsSubjekt.Behandling -> mapOf(
            "subjektType" to InnsynsSubjektType.BEHANDLING.name,
            "subjekt" to id.value,
            "subjektRessurstype" to null,
        )

        is InnsynsSubjekt.Ressurs -> mapOf(
            "subjektType" to InnsynsSubjektType.RESSURS.name,
            "subjekt" to id.value,
            "subjektRessurstype" to type.value,
        )
    }
}
