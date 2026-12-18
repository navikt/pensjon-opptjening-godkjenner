package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Bestillingsforløp
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Utførelse
import no.nav.pensjonopptjening.godkjenning.shared.time.tilDatabaseTid
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations

internal fun NamedParameterJdbcOperations.lagreTestbestilling(bestilling: LagretBestilling): Long {
    val utførelse = bestilling.utførelse
    val påbegynt = utførelse as? Utførelse.Påbegynt
    val avsluttet = utførelse as? Utførelse.Avsluttet
    val overstyring = (bestilling.forløp as? Bestillingsforløp.Hasteoverstyrt)?.overstyring
    val opprettelse = bestilling.opprettelse
    return requireNotNull(queryForObject(
        """
            INSERT INTO bestilling (
                miljo, avsender_klient_id, bestillingsstatus, utloper_at, skrivekall_json, bestillingsdigest,
                utforelsesstatus, utfort_av, utforelse_startet_at, utforelse_avsluttet_at,
                utforelse_http_status, utforelse_feil,
                overstyrt_av, overstyrt_at, overstyringsbegrunnelse,
                opprettet_av, opprettet_at, endret_av, endret_at
            ) VALUES (
                :miljo, :klientId, :bestillingsstatus, :utloperAt, CAST(:skrivekallJson AS JSON), :digest,
                :utforelsesstatus, :utfortAv, :startetAt, :avsluttetAt,
                :httpStatus, :feil,
                :overstyrtAv, :overstyrtAt, :overstyringsbegrunnelse,
                :opprettetAv, :opprettetAt, :opprettetAv, :opprettetAt
            ) RETURNING id
        """.trimIndent(),
        mapOf(
            "miljo" to bestilling.opphav.miljø.name,
            "klientId" to bestilling.opphav.avsender.value,
            "bestillingsstatus" to bestilling.status.name,
            "utloperAt" to requireNotNull(bestilling.utløperAt).tilDatabaseTid(),
            "skrivekallJson" to bestilling.kall.json,
            "digest" to bestilling.bestillingsdigest.value,
            "utforelsesstatus" to utførelse.status.name,
            "utfortAv" to påbegynt?.utfører?.value,
            "startetAt" to påbegynt?.startetAt?.tilDatabaseTid(),
            "avsluttetAt" to avsluttet?.avsluttetAt?.tilDatabaseTid(),
            "httpStatus" to avsluttet?.httpStatus,
            "feil" to (utførelse as? Utførelse.Feilet)?.feil?.take(500),
            "overstyrtAv" to overstyring?.overstyrtAv?.value,
            "overstyrtAt" to overstyring?.tidspunkt?.tilDatabaseTid(),
            "overstyringsbegrunnelse" to overstyring?.begrunnelse?.value?.take(1000),
            "opprettetAv" to opprettelse.bestiller.value,
            "opprettetAt" to opprettelse.tidspunkt.tilDatabaseTid(),
        ),
        Long::class.java,
    ))
}
