@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.innsyn.persistence

import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.InnsynsSubjekt
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfeilårsak
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsstatus
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsutfall
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.KorrelasjonsId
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
    fun `innsyn med ressurs som subjekt lagres som RESSURS og leses tilbake uendret`() = roundTrip(
        funksjon = Innsynsfunksjon.fra("hent teknisk"),
        subjekt = InnsynsSubjekt.Ressurs(Ressurstype.fra("PGI"), RessursId.fra("jobb-42")),
        begrunnelse = null,
        forventetType = "RESSURS",
    )

    @Test
    fun `innsyn uten subjekt lagres med null subjekttype og leses tilbake uendret`() = roundTrip(
        funksjon = Innsynsfunksjon.fra("hent liste"),
        subjekt = null,
        begrunnelse = null,
        forventetType = null,
    )

    @Test
    fun `intensjon kan oppdateres én gang til FULLFORT av samme opphav og aktør og er deretter låst`() {
        val klientId = UUID.randomUUID()
        val opphav = Opphav(Miljø.Q2, KlientId(klientId))
        val aktør = Navident.fra("audit-user")
        val intensjon = repository.lagreIntensjon(
            actor = aktør,
            funksjon = Innsynsfunksjon.POL_INNSYN,
            subjekt = InnsynsSubjekt.PoppPersonId(PoppPersonIdValue.fra("42")),
            begrunnelse = Begrunnelse.fra("test av POL-innsyn"),
            korrelasjonsId = KorrelasjonsId.fra("pol-test"),
            kilde = opphav,
        )
        assertEquals(Innsynsutfall.Intensjon, intensjon.utfall)

        assertNull(repository.markerFullført(Opphav(Miljø.Q1, KlientId(klientId)), aktør, intensjon.id))
        assertNull(repository.markerFullført(opphav, Navident.fra("annen-bruker"), intensjon.id))

        val fullført = requireNotNull(repository.markerFullført(opphav, aktør, intensjon.id))
        assertEquals(intensjon.id, fullført.id)
        val utfall = assertIs<Innsynsutfall.Fullført>(fullført.utfall)
        assertNotNull(utfall.avsluttetAt)
        assertNull(repository.markerFullført(opphav, aktør, intensjon.id))

        val rad = jdbc.jdbcOperations.queryForMap("SELECT miljo, avsender_klient_id, subjekt, status FROM innsynslogg")
        assertEquals("Q2", rad["miljo"])
        assertEquals(klientId, rad["avsender_klient_id"])
        assertEquals("42", rad["subjekt"])
        assertEquals("FULLFORT", rad["status"])

        val now = fullført.registrertAt
        assertEquals(
            fullført.id,
            repository.finn(Miljø.Q2, now.minusSeconds(1), now.plusSeconds(1), null, null, null, Innsynsstatus.FULLFORT, 10).single().id,
        )
        assertEquals(fullført, repository.finnVedId(Miljø.Q2, fullført.id))
        assertEquals(null, repository.finnVedId(Miljø.Q1, fullført.id))
        assertEquals(emptyList(), repository.finn(Miljø.Q1, now.minusSeconds(1), now.plusSeconds(1), null, null, null, null, 10))

        assertFailsWith<DataAccessException> {
            jdbc.update("UPDATE innsynslogg SET status = 'FEILET', feilarsak = 'IDENTITETSAVVIK' WHERE id = :id", mapOf("id" to fullført.id))
        }
        assertFailsWith<DataAccessException> {
            jdbc.update("DELETE FROM innsynslogg WHERE id = :id", mapOf("id" to fullført.id))
        }
    }

    @Test
    fun `intensjon kan oppdateres én gang til FEILET og trigger avviser endring av identitetsfelter`() {
        val opphav = Opphav(Miljø.Q2, KlientId(UUID.randomUUID()))
        val aktør = Navident.fra("audit-user")
        val intensjon = repository.lagreIntensjon(
            actor = aktør,
            funksjon = Innsynsfunksjon.POL_INNSYN,
            subjekt = InnsynsSubjekt.PoppPersonId(PoppPersonIdValue.fra("42")),
            begrunnelse = Begrunnelse.fra("test av POL-innsyn"),
            korrelasjonsId = KorrelasjonsId.fra("pol-feil"),
            kilde = opphav,
        )

        assertFailsWith<DataAccessException> {
            jdbc.update(
                "UPDATE innsynslogg SET aktor = 'annen', status = 'FULLFORT', avsluttet_at = now() WHERE id = :id",
                mapOf("id" to intensjon.id),
            )
        }

        val feilet = requireNotNull(repository.markerFeilet(opphav, aktør, intensjon.id, Innsynsfeilårsak.NEDSTROMS_HTTP_FEIL))
        val utfall = assertIs<Innsynsutfall.Feilet>(feilet.utfall)
        assertEquals(Innsynsfeilårsak.NEDSTROMS_HTTP_FEIL, utfall.årsak)

        assertFailsWith<DataAccessException> {
            jdbc.update(
                "UPDATE innsynslogg SET status = 'FULLFORT', feilarsak = NULL WHERE id = :id",
                mapOf("id" to feilet.id),
            )
        }
    }

    @Test
    fun `innsyn på begge sider av høstens klokkeomstilling beholder ulike tidspunkt i PostgreSQL`() {
        val forste = Instant.parse("2026-10-25T00:30:00Z")
        val andre = Instant.parse("2026-10-25T01:30:00Z")
        jdbc.lagreHistoriskInnsynUtenSubjektIQ2(forste)
        jdbc.lagreHistoriskInnsynUtenSubjektIQ2(andre)

        val rader = repository.finn(Miljø.Q2, andre.minusSeconds(1), andre.plusSeconds(1), null, null, null, null, 10)
        assertEquals(andre, rader.single().registrertAt)
        assertEquals(
            setOf(forste, andre),
            repository.finn(Miljø.Q2, forste.minusSeconds(1), andre.plusSeconds(1), null, null, null, null, 10)
                .map { it.registrertAt }.toSet(),
        )
    }

    @Test
    fun `PostgreSQL avviser innsynsrad uten avsenderklient`() {
        val manglerAvsender = """
            INSERT INTO innsynslogg(aktor, funksjon, korrelasjons_id, status, registrert_at, miljo)
            VALUES ('audit-user', 'test', 'innsyn-test', 'INTENSJON', now(), 'Q2')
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
        val intensjon = repository.lagreIntensjon(
            actor = aktør,
            funksjon = funksjon,
            subjekt = subjekt,
            begrunnelse = begrunnelse,
            korrelasjonsId = KorrelasjonsId.fra("roundtrip-${UUID.randomUUID()}"),
            kilde = opphav,
        )
        assertEquals(forventetType, jdbc.enesteInnsynssubjekttype())
        assertEquals(Innsynsutfall.Intensjon, intensjon.utfall)

        val lagret = requireNotNull(repository.markerFullført(opphav, aktør, intensjon.id))
        assertIs<Innsynsutfall.Fullført>(lagret.utfall)
        val tidspunkt = lagret.registrertAt
        val loaded = repository.finn(Miljø.Q2, tidspunkt.minusSeconds(1), tidspunkt.plusSeconds(1), "audit-user", null, null, null, 10).single()
        assertEquals(funksjon, loaded.funksjon)
        assertEquals(subjekt, loaded.subjekt)
        assertEquals(begrunnelse, loaded.begrunnelse)
        assertEquals(tidspunkt, loaded.registrertAt)
        assertEquals(lagret.utfall, loaded.utfall)
    }
}
