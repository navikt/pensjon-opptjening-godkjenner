package no.nav.pensjonopptjening.godkjenning.shared.downstream

import com.nimbusds.oauth2.sdk.GrantType
import com.nimbusds.oauth2.sdk.auth.ClientAuthenticationMethod
import java.net.URI
import no.nav.pensjonopptjening.godkjenning.shared.miljo.KlientId
import no.nav.security.token.support.client.core.ClientAuthenticationProperties
import no.nav.security.token.support.client.core.ClientProperties
import no.nav.security.token.support.client.core.oauth2.OAuth2AccessTokenService

/** Holder valget av tokenmottaker knyttet til nedstrømsmålet, uten at hver klient må sette opp OAuth selv. */
interface Tokenkilde {
    /** Brukes når Godkjenner skal opptre som appen og ikke på vegne av en bruker. */
    fun maskintoken(mål: Mål): String

    /** Bevarer brukerens identitet i nedstrømskallet. Krever et validert brukertoken i den innkommende forespørselen. */
    fun brukertoken(mål: Mål): String
}

class AzureTokenkilde(
    private val klientId: KlientId,
    private val klienthemmelighet: String,
    private val tokenEndepunkt: URI,
    private val tokenService: OAuth2AccessTokenService,
) : Tokenkilde {
    override fun maskintoken(mål: Mål): String = hent(mål, GrantType.CLIENT_CREDENTIALS)

    override fun brukertoken(mål: Mål): String = hent(mål, GrantType.JWT_BEARER)

    private fun hent(mål: Mål, grantType: GrantType): String {
        val klient = ClientProperties(
            tokenEndepunkt,
            null,
            grantType,
            listOf("api://${mål.scope}/.default"),
            ClientAuthenticationProperties(klientId.value.toString(), ClientAuthenticationMethod.CLIENT_SECRET_BASIC, klienthemmelighet, null, null),
        )
        return tokenService.getAccessToken(klient).access_token ?: error("Token for ${mål.scope} mangler access_token")
    }
}
