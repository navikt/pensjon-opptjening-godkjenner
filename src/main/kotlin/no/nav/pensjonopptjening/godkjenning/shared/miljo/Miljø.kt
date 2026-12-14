package no.nav.pensjonopptjening.godkjenning.shared.miljo

import java.util.UUID

enum class Miljø {
    Q0, Q1, Q2, Q5, PROD;

    val nøkkel: String = name.lowercase()
    val scope: String = "miljo.$nøkkel"
}

@JvmInline
value class KlientId(val value: UUID) {
    companion object {
        fun fraClaim(raw: String): KlientId? {
            val uuid = try {
                UUID.fromString(raw)
            } catch (_: IllegalArgumentException) {
                return null
            }
            return KlientId(uuid).takeIf { uuid.toString().equals(raw, ignoreCase = true) }
        }
    }
}

data class Opphav(val miljø: Miljø, val avsender: KlientId)
