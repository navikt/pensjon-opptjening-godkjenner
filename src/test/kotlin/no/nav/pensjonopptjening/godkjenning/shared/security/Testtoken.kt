package no.nav.pensjonopptjening.godkjenning.shared.security

import no.nav.pensjonopptjening.godkjenning.shared.miljo.Miljø
import no.nav.security.mock.oauth2.MockOAuth2Server
import no.nav.security.mock.oauth2.token.DefaultOAuth2TokenCallback

const val GODKJENNER_TESTKLIENT = "00000000-0000-4000-8000-000000000001"
const val ADMINISTRASJON_Q2_TESTKLIENT = "00000000-0000-0000-0000-000000000001"

fun MockOAuth2Server.testtoken(
    actor: String?,
    scope: String = "${Miljø.Q2.scope} defaultaccess",
    klientId: String = ADMINISTRASJON_Q2_TESTKLIENT,
): String = issueToken(
    issuerId = "azuread",
    clientId = klientId,
    tokenCallback = DefaultOAuth2TokenCallback(
        issuerId = "azuread",
        audience = listOf(GODKJENNER_TESTKLIENT),
        claims = listOfNotNull(
            "scp" to scope,
            actor?.let { "NAVident" to it },
        ).toMap(),
    ),
).serialize()
