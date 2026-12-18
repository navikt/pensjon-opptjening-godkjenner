package no.nav.pensjonopptjening.godkjenning.bestilling.web

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling.Bestillingsstatus
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling.TillattHandling
import no.nav.pensjonopptjening.godkjenning.bestilling.domain.LagretBestilling.Utførelsesstatus
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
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
    val utførtAv: String,
    val utførelsesstatus: Utførelsesstatus,
    val utførelsesFeil: String? = null,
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
    val utførelsesstatus: Utførelsesstatus,
    val utførelsesFeil: String? = null,
) : BestillingSvar {
    val type = "OVERSTYRT"
}

data class AvstemtSvar(
    val bestillingId: String,
    val utfall: String,
    val utførelsesstatus: Utførelsesstatus,
) : BestillingSvar {
    val type = "AVSTEMT"
}

data class Bestillingsendring(val status: String) : BestillingSvar

data class Bestillingsfeil(val message: String) : BestillingSvar

data class BestillingVisning(
    val bestillingId: String,
    val bestillingsstatus: Bestillingsstatus,
    val bestiller: Navident,
    val bestillingsbegrunnelse: Begrunnelse?,
    val bestiltAvInnloggetBruker: Boolean,
    val avvisningsbegrunnelse: String? = null,
    val sammendrag: String,
    val innhold: String,
    val utførelsesstatus: Utførelsesstatus,
    val hastebegrunnelse: Begrunnelse? = null,
    val tillatteHandlinger: List<TillattHandling>,
)
