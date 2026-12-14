@file:Suppress("NonAsciiCharacters")

package no.nav.pensjonopptjening.godkjenning.shared.security

import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.test.Integrasjonstest
import no.nav.security.token.support.core.api.Protected
import no.nav.security.token.support.core.api.ProtectedWithClaims
import no.nav.security.token.support.core.api.RequiredIssuers
import no.nav.security.token.support.core.api.Unprotected
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.web.method.HandlerMethod
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Integrasjonstest
class EndepunktbeskyttelseTest {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private lateinit var handlerMapping: RequestMappingHandlerMapping

    private val tokenannotasjoner = listOf(Protected::class, ProtectedWithClaims::class, RequiredIssuers::class, Unprotected::class)

    private fun godkjennerEndepunkter(): List<HandlerMethod> =
        handlerMapping.handlerMethods.values
            .filter { it.beanType.packageName.startsWith("no.nav.pensjonopptjening.godkjenning") }

    @Test
    fun `alle Godkjenner-endepunkter har en eksplisitt token-support-annotasjon`() {
        val endepunkter = godkjennerEndepunkter()
        val uten = endepunkter.filterNot { endepunkt ->
            tokenannotasjoner.any { annotasjon ->
                AnnotatedElementUtils.hasAnnotation(endepunkt.method, annotasjon.java) ||
                    AnnotatedElementUtils.hasAnnotation(endepunkt.beanType, annotasjon.java)
            }
        }

        assertTrue(endepunkter.isNotEmpty(), "Fant ingen Godkjenner-endepunkter")
        assertEquals(emptyList(), uten.map { it.toString() })
    }

    @Test
    fun `alle Godkjenner-endepunkter tar kaller eller opphav som første parameter slik at miljø og avsender kontrolleres før requesten leses`() {
        val uten = godkjennerEndepunkter().filterNot { endepunkt ->
            endepunkt.methodParameters.firstOrNull()?.parameterType in setOf(Kaller::class.java, Opphav::class.java)
        }

        assertEquals(emptyList(), uten.map { it.toString() })
    }
}
