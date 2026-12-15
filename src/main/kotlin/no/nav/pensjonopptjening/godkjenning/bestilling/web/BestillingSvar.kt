package no.nav.pensjonopptjening.godkjenning.bestilling.web

import com.fasterxml.jackson.annotation.JsonProperty
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

sealed interface BestillingSvar

@Schema(name = "BestillingListe")
data class Bestillingsliste(val bestillinger: List<BestillingVisning>) {
    val type = "PENDING"
}

@Schema(name = "BestillingDetalj")
data class Bestillingsdetalj(val bestilling: BestillingVisning) : BestillingSvar {
    val type = "BESTILLING"
}

data class GodkjentSvar(
    val bestillingId: String,
    val godkjentAt: Instant,
    val status: String,
) : BestillingSvar {
    val type = "GODKJENT"
}

@Schema(name = "Utfort")
data class UtførtSvar(
    val bestillingId: String,
    @JsonProperty("utfortAv") val utførtAv: String,
    @JsonProperty("utforelsesStatus") val utførelsesStatus: String,
    @JsonProperty("utforelsesFeil") val utførelsesFeil: String? = null,
) : BestillingSvar {
    val type = "UTFORT"
}

data class AvvistSvar(
    val bestillingId: String,
    val avvistAv: String,
    val avvistAt: Instant,
    val kommentar: String? = null,
) : BestillingSvar {
    val type = "AVVIST"
}

data class OverstyrtSvar(
    val bestillingId: String,
    @JsonProperty("utforelsesStatus") val utførelsesStatus: String,
    @JsonProperty("utforelsesFeil") val utførelsesFeil: String? = null,
) : BestillingSvar {
    val type = "OVERSTYRT"
}

data class AvstemtSvar(
    val bestillingId: String,
    val utfall: String,
    @JsonProperty("utforelsesStatus") val utførelsesStatus: String,
) : BestillingSvar {
    val type = "AVSTEMT"
}

data class Bestillingsfeil(val message: String) : BestillingSvar

data class BestillingVisning(
    val bestillingId: String,
    val app: String? = null,
    val status: String,
    val approvalStatus: String,
    val opprettetAv: String,
    val opprettetAt: Instant,
    @JsonProperty("utloperAt") val utløperAt: Instant,
    val parameterSammendrag: String,
    @JsonProperty("utforelsesStatus") val utførelsesStatus: String,
    @JsonProperty("utfortAv") val utførtAv: String? = null,
    @JsonProperty("utforelsesStartetAt") val utførelsesStartetAt: Instant? = null,
    @JsonProperty("utforelsesAvsluttetAt") val utførelsesAvsluttetAt: Instant? = null,
    @JsonProperty("utforelsesFeil") val utførelsesFeil: String? = null,
    @JsonProperty("utforelsesHttpStatus") val utførelsesHttpStatus: Int? = null,
    val executionPath: String,
    val overrideAv: String? = null,
    val overrideAt: Instant? = null,
    val overrideEligible: Boolean = false,
    val overrideBegrunnelse: String? = null,
    val tillatteHandlinger: List<String> = emptyList(),
)
