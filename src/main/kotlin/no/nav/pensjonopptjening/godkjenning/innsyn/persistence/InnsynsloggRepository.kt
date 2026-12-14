package no.nav.pensjonopptjening.godkjenning.innsyn.persistence

import java.sql.ResultSet
import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjektType
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynshendelse
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynslogg
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsressurs
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.KorrelasjonsId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Personreferanse
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.RessursId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Ressurstype
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Uttrekksomfang
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.time.requiredInstant
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations

class InnsynsloggRepository(private val jdbc: NamedParameterJdbcOperations) {
    fun lagre(logg: Innsynslogg.Ny, kilde: Opphav): Innsynslogg {
        val hendelse = logg.hendelse
        val subjectParameters = hendelse.subjekt.toSqlParameters()
        return requireNotNull(jdbc.queryForObject(
            """
                INSERT INTO innsynslogg
                    (aktor, operasjon, funksjon, subjekt_type, subjekt, subjekt_ressurstype, begrunnelse, korrelasjons_id,
                     registrert_at, miljo, avsender_klient_id)
                VALUES
                    (:aktor, :operasjon, :funksjon, :subjektType, :subjekt, :subjektRessurstype, :begrunnelse, :korrelasjonsId,
                     statement_timestamp(), :miljo, :klientId)
                RETURNING id, registrert_at
            """.trimIndent(),
            MapSqlParameterSource(
                mapOf(
                    "aktor" to logg.actor.value,
                    "operasjon" to hendelse.operasjon.name,
                    "funksjon" to hendelse.funksjon.value,
                    "begrunnelse" to hendelse.begrunnelse?.value,
                    "korrelasjonsId" to logg.korrelasjonsId.value,
                    "miljo" to kilde.miljø.name,
                    "klientId" to kilde.avsender.value,
                ) + subjectParameters
            ),
        ) { rs, _ ->
            Innsynslogg(
                id = rs.getLong("id"),
                actor = logg.actor,
                hendelse = hendelse,
                korrelasjonsId = logg.korrelasjonsId,
                registrertAt = rs.requiredInstant("registrert_at"),
            )
        })
    }

    fun finn(
        miljø: Miljø,
        fra: Instant,
        til: Instant,
        actor: String?,
        subjekt: String?,
        subjektType: InnsynsSubjektType?,
        limit: Int,
    ): List<Innsynslogg> {
        return jdbc.query(
            """
                SELECT *
                FROM innsynslogg
                WHERE miljo = :miljo
                  AND registrert_at >= :fra
                  AND registrert_at < :til
                  AND (CAST(:aktor AS VARCHAR) IS NULL OR LOWER(aktor) = LOWER(:aktor))
                  AND (CAST(:subjekt AS VARCHAR) IS NULL OR subjekt = :subjekt)
                  AND (CAST(:subjektType AS VARCHAR) IS NULL OR subjekt_type = :subjektType)
                ORDER BY registrert_at DESC
                LIMIT :limit
            """.trimIndent(),
            MapSqlParameterSource(
                mapOf(
                    "miljo" to miljø.name,
                    "fra" to fra.tilDatabaseTid(), "til" to til.tilDatabaseTid(),
                    "aktor" to actor, "subjekt" to subjekt, "subjektType" to subjektType?.name,
                    "limit" to limit.coerceIn(1, 1000),
                )
            ),
        ) { rs, _ -> mapRow(rs) }
    }

    private fun mapRow(rs: ResultSet): Innsynslogg {
        val subjekt = rs.getString("subjekt_type")
            ?.let { navn ->
                InnsynsSubjektType.fraNavnEllerNull(navn) ?: error("Ukjent subjekt-type i innsynslogg: $navn")
            }
            ?.let {
                when (it) {
                    InnsynsSubjektType.PERSON -> InnsynsSubjekt.Person(FnrValue.fra(rs.getString("subjekt")))
                    InnsynsSubjektType.BEHANDLING -> InnsynsSubjekt.Ressurs(
                        Innsynsressurs.Behandling(RessursId.fra(rs.getString("subjekt")))
                    )

                    InnsynsSubjektType.TEKNISK -> InnsynsSubjekt.Ressurs(
                        Innsynsressurs.Teknisk(
                            type = Ressurstype.fra(rs.getString("subjekt_ressurstype")),
                            id = RessursId.fra(rs.getString("subjekt")),
                        ),
                    )

                    InnsynsSubjektType.IKKE_PERSONBUNDET -> InnsynsSubjekt.IkkePersonbundet
                }
            }
        return Innsynslogg(
            id = rs.getLong("id"),
            actor = Navident.fra(rs.getString("aktor")),
            hendelse = when (Innsynslogg.Operasjon.valueOf(rs.getString("operasjon"))) {
                Innsynslogg.Operasjon.PERSONINNSYN -> Innsynshendelse.Personinnsyn(
                    funksjon = Innsynsfunksjon.fra(rs.getString("funksjon")),
                    person = subjekt.toPersonreferanse(),
                    begrunnelse = rs.getString("begrunnelse")?.let(Begrunnelse::fra),
                )

                Innsynslogg.Operasjon.DATAUTTREKK -> Innsynshendelse.Datauttrekk(
                    funksjon = Innsynsfunksjon.fra(rs.getString("funksjon")),
                    omfang = (subjekt ?: error("DATAUTTREKK mangler subjekt"))
                        .toUttrekksomfang(),
                    begrunnelse = rs.getString("begrunnelse")?.let(Begrunnelse::fra),
                )

                Innsynslogg.Operasjon.ADMINISTRATIV_LESING -> Innsynshendelse.AdministrativLesing(
                    funksjon = Innsynsfunksjon.fra(rs.getString("funksjon")),
                    ressurs = subjekt?.toRessurs(),
                    begrunnelse = rs.getString("begrunnelse")?.let(Begrunnelse::fra),
                )
            },
            korrelasjonsId = KorrelasjonsId.fra(rs.getString("korrelasjons_id")),
            registrertAt = rs.requiredInstant("registrert_at"),
        )
    }

    private fun InnsynsSubjekt?.toPersonreferanse(): Personreferanse = when (this) {
        is InnsynsSubjekt.Person -> Personreferanse.Fnr(FnrValue.fra(ident.value))
        is InnsynsSubjekt.Ressurs -> when (val resource = ressurs) {
            is Innsynsressurs.Teknisk -> {
                require(resource.type == Ressurstype.PERSON_ID) {
                    "PERSONINNSYN kan bare ha TEKNISK/PERSON_ID"
                }
                Personreferanse.PoppPersonId(PoppPersonIdValue.fra(resource.id.value))
            }
            else -> error("PERSONINNSYN har ugyldig ressurs")
        }
        else -> error("PERSONINNSYN mangler personreferanse")
    }

    private fun InnsynsSubjekt.toUttrekksomfang() = when (this) {
        is InnsynsSubjekt.Person -> Uttrekksomfang.Person(ident)
        is InnsynsSubjekt.Ressurs -> Uttrekksomfang.Ressurs(ressurs)
        InnsynsSubjekt.IkkePersonbundet -> Uttrekksomfang.IkkePersonbundet
    }

    private fun InnsynsSubjekt.toRessurs() = when (this) {
        is InnsynsSubjekt.Person -> Innsynsressurs.Person(ident)
        is InnsynsSubjekt.Ressurs -> ressurs
        InnsynsSubjekt.IkkePersonbundet -> error("IKKE_PERSONBUNDET kan ikke være ressurs")
    }

    private fun InnsynsSubjekt?.toSqlParameters(): Map<String, Any?> =
        if (this == null) {
            mapOf(
                "subjektType" to null,
                "subjekt" to null,
                "subjektRessurstype" to null,
            )
        } else {
            when (this) {
                is InnsynsSubjekt.Person -> mapOf(
                    "subjektType" to InnsynsSubjektType.PERSON.name,
                    "subjekt" to ident.value,
                    "subjektRessurstype" to null,
                )
                is InnsynsSubjekt.Ressurs -> when (val resource = ressurs) {
                    is Innsynsressurs.Person -> mapOf(
                        "subjektType" to InnsynsSubjektType.PERSON.name,
                        "subjekt" to resource.ident.value,
                        "subjektRessurstype" to null,
                    )
                    is Innsynsressurs.Behandling -> mapOf(
                        "subjektType" to InnsynsSubjektType.BEHANDLING.name,
                        "subjekt" to resource.id.value,
                        "subjektRessurstype" to null,
                    )
                    is Innsynsressurs.Teknisk -> mapOf(
                        "subjektType" to InnsynsSubjektType.TEKNISK.name,
                        "subjekt" to resource.id.value,
                        "subjektRessurstype" to resource.type.value,
                    )
                }
                InnsynsSubjekt.IkkePersonbundet -> mapOf(
                    "subjektType" to InnsynsSubjektType.IKKE_PERSONBUNDET.name,
                    "subjekt" to null,
                    "subjektRessurstype" to null,
                )
            }
        }
}
