package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import no.nav.pensjonopptjening.godkjenning.shared.domain.Sha256Digest
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø

/**
 * Lager et fingeravtrykk som Godkjenner bruker for å sjekke at bestillingen ikke er endret.
 *
 * Endres det lagrede miljøet fra Q2 til Q1, stemmer ikke fingeravtrykket lenger.
 * I prod er miljøet alltid PROD, men en endring av behandlings-ID fra 42 til 43
 * i stien gir fortsatt et annet fingeravtrykk.
 *
 * Fingeravtrykket dekker miljø og den opprinnelige JSON-teksten.
 * Også endret mellomrom eller feltrekkefølge i JSON gir et annet fingeravtrykk.
 * Godkjenner fastsetter miljøet fra det validerte tokenet, ikke fra forespørselens
 * JSON eller egne headere. Fingeravtrykket gir ikke tilgang og er ikke en signatur.
 */
@JvmInline
value class BestillingDigest private constructor(val sha256: Sha256Digest) {
    val value: String get() = sha256.value

    companion object {
        fun beregn(miljø: Miljø, kall: LagretSkrivekall): BestillingDigest {
            val fields = listOf(miljø.name, kall.json)
            val bytes = fields.fold(ByteArray(0)) { acc, value ->
                val encoded = value.toByteArray(StandardCharsets.UTF_8)
                acc + ByteBuffer.allocate(4).putInt(encoded.size).array() + encoded
            }
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            return BestillingDigest(Sha256Digest(hash))
        }

        fun fraLagret(raw: String): BestillingDigest = BestillingDigest(Sha256Digest(raw.trim().lowercase()))
    }
}
