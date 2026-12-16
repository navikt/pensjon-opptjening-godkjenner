package no.nav.pensjonopptjening.godkjenning.shared.time

import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.junit.jupiter.api.Test
import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class TidTest {
    @Test
    fun `tidspunkt skrives med UTC-offset uten å endre tidspunktet`() {
        val tidspunkt = Instant.parse("2026-01-15T12:45:12Z")
        val databaseTid = tidspunkt.tilDatabaseTid()

        assertEquals(ZoneOffset.UTC, databaseTid.offset)
        assertEquals(tidspunkt, databaseTid.toInstant())
    }

    @Test
    fun `tidspunkt med offset fra databasen leses som samme instant`() {
        val rad = mock<ResultSet>()
        whenever(rad.getObject("tid", OffsetDateTime::class.java)) doReturn OffsetDateTime.parse("2026-01-15T13:45:12+01:00")

        assertEquals(Instant.parse("2026-01-15T12:45:12Z"), rad.requiredInstant("tid"))
    }

    @Test
    fun `null fra databasen er bare tillatt for et valgfritt tidspunkt`() {
        val rad = mock<ResultSet>()
        whenever(rad.getObject("tid", OffsetDateTime::class.java)) doReturn null

        assertNull(rad.optionalInstant("tid"))
        assertFailsWith<IllegalStateException> { rad.requiredInstant("tid") }
    }
}
