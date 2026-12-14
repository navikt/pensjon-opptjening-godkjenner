package no.nav.pensjonopptjening.godkjenning.shared.security

import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import org.springframework.core.MethodParameter
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer

sealed class Kalleravvisning(melding: String) : RuntimeException(melding) {
    class ManglerIdentitet : Kalleravvisning("Tokenet mangler gyldig brukeridentitet")

    class IkkeAutorisert : Kalleravvisning("Tokenet kommer ikke fra en tillatt avsender for denne instansen")
}

/** Kjører etter token-supports `@Protected`-kontroll, slik at controllerne bare mottar en validert [Kaller] eller et validert [Opphav]. */
class KallerArgumentResolver(private val kontekst: Kallerkontekst) : HandlerMethodArgumentResolver {
    override fun supportsParameter(parameter: MethodParameter): Boolean =
        parameter.parameterType == Kaller::class.java || parameter.parameterType == Opphav::class.java

    override fun resolveArgument(
        parameter: MethodParameter,
        mavContainer: ModelAndViewContainer?,
        webRequest: NativeWebRequest,
        binderFactory: WebDataBinderFactory?,
    ): Any = when (parameter.parameterType) {
        Kaller::class.java -> kontekst.krevKaller()
        else -> kontekst.krevOpphav()
    }
}
