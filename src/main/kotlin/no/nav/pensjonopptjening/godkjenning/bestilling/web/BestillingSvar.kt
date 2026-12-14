package no.nav.pensjonopptjening.godkjenning.bestilling.web

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonUnwrapped
import io.swagger.v3.oas.annotations.media.Schema
import java.time.Instant

@Schema(name = "BestillingListe")
data class Bestillingsliste(val bestillinger: List<BestillingVisning>) {
    val type = "PENDING"
}

@Schema(name = "BestillingDetalj")
data class Bestillingsdetalj(val bestilling: BestillingVisning) {
    val type = "BESTILLING"
}

data class GodkjentSvar(
    val bestillingId: String,
    val godkjentAt: Instant,
    val status: String,
) {
    val type = "GODKJENT"
}

@Schema(name = "Utfort")
data class UtførtSvar(
    val bestillingId: String,
    @JsonProperty("utfortAv") val utførtAv: String,
    @JsonProperty("utforelsesStatus") val utførelsesStatus: String,
    @JsonProperty("utforelsesFeil") val utførelsesFeil: String? = null,
) {
    val type = "UTFORT"
}

data class AvvistSvar(
    val bestillingId: String,
    val avvistAv: String,
    val avvistAt: Instant,
    val kommentar: String? = null,
) {
    val type = "AVVIST"
}

data class OverstyrtSvar(
    val bestillingId: String,
    @JsonProperty("utforelsesStatus") val utførelsesStatus: String,
    @JsonProperty("utforelsesFeil") val utførelsesFeil: String? = null,
) {
    val type = "OVERSTYRT"
}

data class AvstemtSvar(
    val bestillingId: String,
    val utfall: String,
    @JsonProperty("utforelsesStatus") val utførelsesStatus: String,
) {
    val type = "AVSTEMT"
}

data class BestillingVisning(
    val bestillingId: String,
    val app: String? = null,
    @JsonUnwrapped val approval: Beslutningsinfo,
    @JsonUnwrapped val creation: Opprettelsesinfo,
    val parameterSammendrag: String,
    @JsonUnwrapped val execution: Utførelsesinfo,
    @JsonUnwrapped val override: Overstyringsinfo,
    val tillatteHandlinger: List<String> = emptyList(),
) {
    @Schema(name = "ApprovalInfo")
    data class Beslutningsinfo(
        val status: String,
        val approvalStatus: String,
    )

    @Schema(name = "CreationInfo")
    data class Opprettelsesinfo(
        val opprettetAv: String,
        val opprettetAt: Instant,
        @JsonProperty("utloperAt") val utløperAt: Instant,
    )

    @Schema(name = "ExecutionInfo")
    data class Utførelsesinfo(
        @JsonProperty("utforelsesStatus") val utførelsesStatus: String,
        @JsonProperty("utfortAv") val utførtAv: String? = null,
        @JsonProperty("utforelsesStartetAt") val utførelsesStartetAt: Instant? = null,
        @JsonProperty("utforelsesAvsluttetAt") val utførelsesAvsluttetAt: Instant? = null,
        @JsonProperty("utforelsesFeil") val utførelsesFeil: String? = null,
        @JsonProperty("utforelsesHttpStatus") val utførelsesHttpStatus: Int? = null,
    )

    @Schema(name = "OverrideInfo")
    data class Overstyringsinfo(
        val executionPath: String,
        val overrideAv: String? = null,
        val overrideAt: Instant? = null,
        val overrideEligible: Boolean = false,
        val overrideBegrunnelse: String? = null,
    )
}
