package no.nav.pensjonopptjening.godkjenning.shared.security

import no.nav.security.token.support.spring.SpringTokenValidationContextHolder

internal data class Kallerclaims(
    val scope: String?,
    val klientId: String?,
    val navident: String?,
    val alternativNavident: String?,
)

internal fun SpringTokenValidationContextHolder.validerteKallerclaims(): Kallerclaims? =
    getTokenValidationContext().anyValidClaims?.let { claims ->
        Kallerclaims(
            scope = claims.get("scp") as? String,
            klientId = claims.get("azp") as? String,
            navident = claims.get("NAVident") as? String,
            alternativNavident = claims.get("navident") as? String,
        )
    }
