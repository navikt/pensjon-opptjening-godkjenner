@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.innsyn.persistence

import no.nav.pensjonopptjening.godkjenning.innsyn.enesteInnsynssubjekttype
import no.nav.pensjonopptjening.godkjenning.innsyn.lagreHistoriskIkkePersonbundetUttrekkIQ2
import no.nav.pensjonopptjening.godkjenning.innsyn.tømInnsynslogg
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
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.test.Integrasjonstest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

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
    fun `personinnsyn med fødselsnummer lagres som PERSON og leses tilbake uendret`() {
        val hendelse = Innsynshendelse.Personinnsyn(
            Innsynsfunksjon.fra("hent person"), FnrValue.fra("12345678901"), Begrunnelse.fra("tjenstlig behov"),
        )
        roundTrip(hendelse, "PERSON")
    }

    @Test
    fun `personinnsyn med POPP person-ID lagres som TEKNISK og leses tilbake uendret`() {
        val hendelse = Innsynshendelse.Personinnsyn(
            Innsynsfunksjon.fra("hent person med personId"),
            Personreferanse.PoppPersonId(PoppPersonIdValue.fra("26492518")),
            Begrunnelse.fra("tjenstlig behov"),
        )
        roundTrip(hendelse, "TEKNISK")
    }

    @Test
    fun `personbundet datauttrekk lagres som PERSON og leses tilbake uendret`() {
        val hendelse = Innsynshendelse.Datauttrekk(
            Innsynsfunksjon.fra("hent pgi"), Uttrekksomfang.Person(FnrValue.fra("12345678901")), null,
        )
        roundTrip(hendelse, "PERSON")
    }

    @Test
    fun `datauttrekk med behandling som subjekt leses tilbake uendret`() {
        val hendelse = Innsynshendelse.Datauttrekk(
            Innsynsfunksjon.fra("hent behandling"),
            Uttrekksomfang.Ressurs(Innsynsressurs.Behandling(RessursId.fra("behandling-42"))),
            null,
        )
        roundTrip(hendelse, "BEHANDLING")
    }

    @Test
    fun `datauttrekk med teknisk subjekt leses tilbake uendret`() {
        val hendelse = Innsynshendelse.Datauttrekk(
            Innsynsfunksjon.fra("hent teknisk"),
            Uttrekksomfang.Ressurs(Innsynsressurs.Teknisk(Ressurstype.fra("PGI"), RessursId.fra("jobb-42"))),
            null,
        )
        roundTrip(hendelse, "TEKNISK")
    }

    @Test
    fun `ikke personbundet datauttrekk leses tilbake uendret`() {
        val hendelse = Innsynshendelse.Datauttrekk(
            Innsynsfunksjon.fra("hent liste"), Uttrekksomfang.IkkePersonbundet, null,
        )
        roundTrip(hendelse, "IKKE_PERSONBUNDET")
    }

    @Test
    fun `datauttrekk med person som ressurs leses tilbake som personbundet`() {
        val hendelse = Innsynshendelse.Datauttrekk(
            Innsynsfunksjon.fra("hent personressurs"),
            Uttrekksomfang.Ressurs(Innsynsressurs.Person(FnrValue.fra("12345678901"))),
            null,
        )
        val expected = hendelse.copy(omfang = Uttrekksomfang.Person(FnrValue.fra("12345678901")))
        roundTrip(hendelse, "PERSON", expected)
    }

    @Test
    fun `administrativ lesing av person leses tilbake uendret`() {
        val hendelse = Innsynshendelse.AdministrativLesing(
            Innsynsfunksjon.fra("hent person"), Innsynsressurs.Person(FnrValue.fra("12345678901")), null,
        )
        roundTrip(hendelse, "PERSON")
    }

    @Test
    fun `administrativ lesing uten ressurs leses tilbake uendret`() {
        val hendelse = Innsynshendelse.AdministrativLesing(Innsynsfunksjon.fra("hent status"), null, null)
        roundTrip(hendelse, null)
    }

    @Test
    fun `HTTP-mapping kan ikke konstruere Ressurs Person`() {
        val subjectTypes = InnsynsSubjektType.entries
        subjectTypes.forEach { type ->
            val request = no.nav.pensjonopptjening.godkjenning.innsyn.web.RegistrerInnsynRequest.Datauttrekk(
                funksjon = "test",
                subjekt = no.nav.pensjonopptjening.godkjenning.innsyn.web.InnsynsSubjektRequest(
                    type = type,
                    verdi = if (type == InnsynsSubjektType.IKKE_PERSONBUNDET) null else "12345678901",
                    ressurstype = if (type == InnsynsSubjektType.TEKNISK) "PGI" else null,
                ),
            )
            val event = request.tilHendelse()
            if (type == InnsynsSubjektType.PERSON) {
                assertIs<Uttrekksomfang.Person>((event as Innsynshendelse.Datauttrekk).omfang)
            }
        }
    }

    @Test
    fun `POL-intensjon fra Q2 bevarer klienten og vises bare i rapporten for Q2`() {
        val klientId = UUID.randomUUID()
        val nyLogg = Innsynslogg.Ny(
            Navident.fra("audit-user"),
            Innsynshendelse.Datauttrekk(
                Innsynsfunksjon.fra("POL_INNSYN"),
                Uttrekksomfang.Ressurs(Innsynsressurs.Teknisk(Ressurstype.PERSON_ID, RessursId.fra("42"))),
                Begrunnelse.fra("test av POL-innsyn"),
            ),
            KorrelasjonsId.fra("pol-test"),
        )
        val logg = repository.lagre(nyLogg, Opphav(Miljø.Q2, KlientId(klientId)))
        val now = logg.registrertAt

        val rad = jdbc.jdbcOperations.queryForMap("SELECT miljo, avsender_klient_id, subjekt FROM innsynslogg")
        assertEquals("Q2", rad["miljo"])
        assertEquals(klientId, rad["avsender_klient_id"])
        assertEquals("42", rad["subjekt"])
        assertEquals(logg.id, repository.finn(Miljø.Q2, now.minusSeconds(1), now.plusSeconds(1), null, null, null, 10).single().id)
        assertEquals(emptyList(), repository.finn(Miljø.Q1, now.minusSeconds(1), now.plusSeconds(1), null, null, null, 10))
    }

    @Test
    fun `innsyn på begge sider av høstens klokkeomstilling beholder ulike tidspunkt i PostgreSQL`() {
        val forste = Instant.parse("2026-10-25T00:30:00Z")
        val andre = Instant.parse("2026-10-25T01:30:00Z")
        jdbc.lagreHistoriskIkkePersonbundetUttrekkIQ2(forste)
        jdbc.lagreHistoriskIkkePersonbundetUttrekkIQ2(andre)

        val rader = repository.finn(Miljø.Q2, andre.minusSeconds(1), andre.plusSeconds(1), null, null, null, 10)
        assertEquals(andre, rader.single().registrertAt)
        assertEquals(
            setOf(forste, andre),
            repository.finn(Miljø.Q2, forste.minusSeconds(1), andre.plusSeconds(1), null, null, null, 10)
                .map { it.registrertAt }.toSet(),
        )
    }

    @Test
    fun `PostgreSQL avviser innsynsrad uten avsenderklient`() {
        val manglerAvsender = """
            INSERT INTO innsynslogg(aktor, operasjon, funksjon, korrelasjons_id, registrert_at, miljo)
            VALUES ('audit-user', 'ADMINISTRATIV_LESING', 'test', 'innsyn-test', now(), 'Q2')
        """.trimIndent()
        assertFailsWith<DataIntegrityViolationException> {
            jdbc.jdbcOperations.update(manglerAvsender)
        }
        assertEquals(0, jdbc.jdbcOperations.queryForObject("SELECT count(*) FROM innsynslogg", Int::class.java))
    }

    private fun roundTrip(
        hendelse: Innsynshendelse,
        expectedType: String?,
        expectedHendelse: Innsynshendelse = hendelse,
    ) {
        val nyLogg = Innsynslogg.Ny(Navident.fra("audit-user"), hendelse, KorrelasjonsId.fra("roundtrip-${UUID.randomUUID()}"))
        val lagret = repository.lagre(nyLogg, Opphav(Miljø.Q2, KlientId(UUID.randomUUID())))
        assertEquals(expectedType, jdbc.enesteInnsynssubjekttype())
        val tidspunkt = lagret.registrertAt
        val loaded = repository.finn(Miljø.Q2, tidspunkt.minusSeconds(1), tidspunkt.plusSeconds(1), "audit-user", null, null, 10).single()
        assertEquals(expectedHendelse, loaded.hendelse)
        assertEquals(tidspunkt, loaded.registrertAt)
    }
}
