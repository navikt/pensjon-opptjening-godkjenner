package no.nav.pensjonopptjening.godkjenning.shared.time

import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

fun ResultSet.optionalInstant(column: String): Instant? = getObject(column, OffsetDateTime::class.java)?.toInstant()

fun ResultSet.requiredInstant(column: String): Instant = optionalInstant(column) ?: error("Kolonnen $column kan ikke være null")

fun Instant.tilDatabaseTid(): OffsetDateTime = atOffset(ZoneOffset.UTC)
