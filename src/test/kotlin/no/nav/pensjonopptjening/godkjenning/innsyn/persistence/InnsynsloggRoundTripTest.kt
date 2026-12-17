@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.innsyn.persistence

import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfeilårsak
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsutfall
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.RessursId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Ressurstype
import no.nav.pensjonopptjening.godkjenning.innsyn.enesteInnsynssubjekttype
import no.nav.pensjonopptjening.godkjenning.innsyn.lagreHistoriskInnsynUtenSubjektIQ2
import no.nav.pensjonopptjening.godkjenning.innsyn.tømInnsynslogg
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.test.Integrasjonstest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations

@Integrasjonstest
class InnsynsloggRoundTripTest {
    @Autowired
    private lateinit var repository: InnsynsloggRepository

    @Autowired
    private lateinit var jdbc: NamedParameterJdbcOperations

    @AfterEach
    fun cleanUp() {
        jdbc.tømInnsynslogg()
    }

    @Test
    fun `innsyn med fødselsnummer lagres som FNR og leses tilbake uendret`() = roundTrip(
        funksjon = Innsynsfunksjon.fra("hent person"),
        subjekt = InnsynsSubjekt.Fnr(FnrValue.fra("12345678901")),
        begrunnelse = Begrunnelse.fra("tjenstlig behov"),
        forventetType = "FNR",
    )

    @Test
    fun `innsyn med POPP person-ID lagres som PERSON_ID og leses tilbake uendret`() = roundTrip(
        funksjon = Innsynsfunksjon.fra("hent person med personId"),
        subjekt = InnsynsSubjekt.PoppPersonId(PoppPersonIdValue.fra("26492518")),
        begrunnelse = Begrunnelse.fra("tjenstlig behov"),
        forventetType = "PERSON_ID",
    )

    @Test
    fun `innsyn med behandling som subjekt lagres som BEHANDLING og leses tilbake uendret`() = roundTrip(
        funksjon = Innsynsfunksjon.fra("hent behandling"),
        subjekt = InnsynsSubjekt.Behandling(RessursId.fra("behandling-42")),
        begrunnelse = null,
        forventetType = "BEHANDLING",
    )

    @Test
    fun `innsyn med ressurs som subjekt lagres med ressurstypen som subjekttype og leses tilbake uendret`() = roundTrip(
        funksjon = Innsynsfunksjon.fra("hent teknisk"),
        subjekt = InnsynsSubjekt.Ressurs(Ressurstype.fra("PGI"), RessursId.fra("jobb-42")),
        begrunnelse = null,
        forventetType = "PGI",
    )

    @Test
    fun `innsyn uten subjekt lagres med null subjekttype og leses tilbake uendret`() = roundTrip(
        funksjon = Innsynsfunksjon.fra("hent liste"),
        subjekt = null,
        begrunnelse = null,
        forventetType = null,
    )

    @Test
    fun `parallelle PGI-kall kan registreres og fullføres selv om handlingsraden har et nyere tidspunkt`() {
        val handlingId = UUID.randomUUID().toString()
        val opphav = Opphav(Miljø.Q2, KlientId(UUID.randomUUID()))
        val aktør = Navident.fra("audit-user")
        fun registrer(funksjon: Innsynsfunksjon) =
            repository.registrerKallIntensjon(handlingId, opphav, aktør, funksjon, null, null)

        val første = registrer(Innsynsfunksjon.PGI_STATUS)
        val id = første.logg.id
        val nyereTidspunkt = første.logg.oppdatertAt.plusSeconds(60)
        jdbc.update(
            "UPDATE innsynslogg SET oppdatert_at = :tid WHERE id = :id",
            mapOf("tid" to java.sql.Timestamp.from(nyereTidspunkt), "id" to id),
        )

        val funksjoner = listOf(Innsynsfunksjon.PGI_FEILET_LIST, Innsynsfunksjon.PGI_FEILET_HANDLING_LIST)
        val start = CyclicBarrier(funksjoner.size)
        Executors.newFixedThreadPool(funksjoner.size).use { pool ->
            val resultater = funksjoner.map { funksjon ->
                pool.submit {
                    start.await(5, TimeUnit.SECONDS)
                    val kall = registrer(funksjon)
                    assertEquals(id, kall.logg.id)
                    assertNotNull(repository.markerKallFullført(id, kall.kallId))
                }
            }
            resultater.forEach { it.get(10, TimeUnit.SECONDS) }
        }

        val logg = assertNotNull(repository.markerKallFullført(id, første.kallId))
        assertEquals(nyereTidspunkt, logg.oppdatertAt)
        assertEquals(3, logg.kall.size)
        assertEquals(funksjoner.toSet() + Innsynsfunksjon.PGI_STATUS, logg.kall.map { it.funksjon }.toSet())
        logg.kall.forEach { assertIs<Innsynsutfall.Fullført>(it.utfall) }
    }

    @Test
    fun `flere kall med samme handlingId samles på én rad og kan avsluttes uavhengig mens trigger blokkerer tukling`() {
        val klientId = UUID.randomUUID()
        val opphav = Opphav(Miljø.Q2, KlientId(klientId))
        val aktør = Navident.fra("audit-user")
        val handlingId = "handling-${UUID.randomUUID()}"

        val første = repository.registrerKallIntensjon(
            handlingId = handlingId,
            kilde = opphav,
            actor = aktør,
            funksjon = Innsynsfunksjon.PGI_STATUS,
            subjekt = null,
            begrunnelse = null,
        )
        val andre = repository.registrerKallIntensjon(
            handlingId = handlingId,
            kilde = opphav,
            actor = aktør,
            funksjon = Innsynsfunksjon.PGI_FEILET_LIST,
            subjekt = null,
            begrunnelse = null,
        )

        assertEquals(første.logg.id, andre.logg.id)
        assertEquals(2, andre.logg.kall.size)

        val etterFørste = requireNotNull(repository.markerKallFullført(første.logg.id, første.kallId))
        assertIs<Innsynsutfall.Fullført>(etterFørste.kall[0].utfall)
        assertEquals(Innsynsutfall.Intensjon, etterFørste.kall[1].utfall)

        val etterAndre = requireNotNull(repository.markerKallFeilet(andre.logg.id, andre.kallId, Innsynsfeilårsak.NEDSTROMS_HTTP_FEIL))
        assertIs<Innsynsutfall.Fullført>(etterAndre.kall[0].utfall)
        val feil = assertIs<Innsynsutfall.Feilet>(etterAndre.kall[1].utfall)
        assertEquals(Innsynsfeilårsak.NEDSTROMS_HTTP_FEIL, feil.årsak)
        assertNotNull(feil.avsluttetAt)

        // Gjentatt avslutning av samme kallId avvises
        assertNull(repository.markerKallFullført(første.logg.id, første.kallId))

        // Trigger avviser sletting og fjerning/endring av eksisterende kall eller grunnfelter
        assertFailsWith<DataAccessException> {
            jdbc.update("DELETE FROM innsynslogg WHERE id = :id", mapOf("id" to første.logg.id))
        }
        assertFailsWith<DataAccessException> {
            jdbc.update("UPDATE innsynslogg SET kall = '[]'::jsonb WHERE id = :id", mapOf("id" to første.logg.id))
        }
        assertFailsWith<DataAccessException> {
            jdbc.update("UPDATE innsynslogg SET aktor = 'annen' WHERE id = :id", mapOf("id" to første.logg.id))
        }
    }

    @Test
    fun `innsyn på begge sider av høstens klokkeomstilling beholder ulike tidspunkt i PostgreSQL`() {
        val forste = Instant.parse("2026-10-25T00:30:00Z")
        val andre = Instant.parse("2026-10-25T01:30:00Z")
        jdbc.lagreHistoriskInnsynUtenSubjektIQ2(forste)
        jdbc.lagreHistoriskInnsynUtenSubjektIQ2(andre)

        val rader = repository.finn(Miljø.Q2, andre.minusSeconds(1), andre.plusSeconds(1), null, null, null, null, 10)
        assertEquals(andre, rader.single().startetAt)
        assertEquals(
            setOf(forste, andre),
            repository.finn(Miljø.Q2, forste.minusSeconds(1), andre.plusSeconds(1), null, null, null, null, 10)
                .map { it.startetAt }.toSet(),
        )
    }

    @Test
    fun `PostgreSQL avviser innsynsrad uten avsenderklient`() {
        val manglerAvsender = """
            INSERT INTO innsynslogg(handling_id, miljo, aktor, startet_at, oppdatert_at, kall)
            VALUES ('h-1', 'Q2', 'audit-user', now(), now(), '[]'::jsonb)
        """.trimIndent()
        assertFailsWith<DataIntegrityViolationException> {
            jdbc.jdbcOperations.update(manglerAvsender)
        }
        assertEquals(0, jdbc.jdbcOperations.queryForObject("SELECT count(*) FROM innsynslogg", Int::class.java))
    }

    private fun roundTrip(
        funksjon: Innsynsfunksjon,
        subjekt: InnsynsSubjekt?,
        begrunnelse: Begrunnelse?,
        forventetType: String?,
    ) {
        val opphav = Opphav(Miljø.Q2, KlientId(UUID.randomUUID()))
        val aktør = Navident.fra("audit-user")
        val registrert = repository.registrerKallIntensjon(
            handlingId = "roundtrip-${UUID.randomUUID()}",
            kilde = opphav,
            actor = aktør,
            funksjon = funksjon,
            subjekt = subjekt,
            begrunnelse = begrunnelse,
        )
        assertEquals(forventetType, jdbc.enesteInnsynssubjekttype())
        assertEquals(Innsynsutfall.Intensjon, registrert.logg.kall.single().utfall)

        val lagret = requireNotNull(repository.markerKallFullført(registrert.logg.id, registrert.kallId))
        val kall = lagret.kall.single()
        assertIs<Innsynsutfall.Fullført>(kall.utfall)
        val tidspunkt = lagret.startetAt
        val loaded = repository.finn(Miljø.Q2, tidspunkt.minusSeconds(1), tidspunkt.plusSeconds(1), "audit-user", null, null, null, 10).single()
        assertEquals(funksjon, loaded.kall.single().funksjon)
        assertEquals(subjekt, loaded.subjekt)
        assertEquals(begrunnelse, loaded.begrunnelse)
        assertEquals(tidspunkt, loaded.startetAt)
        assertEquals(kall.utfall, loaded.kall.single().utfall)
    }
}
