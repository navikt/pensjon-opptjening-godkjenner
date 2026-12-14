package no.nav.pensjonopptjening.godkjenning.shared.config

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.util.UUID
import org.slf4j.MDC
import org.springframework.web.filter.OncePerRequestFilter

/** Gir loggene fra samme forespørsel en felles ID, slik at hendelser kan følges også når avsenderen ikke sendte `x-request-id`. */
class RequestIdMdcFilter : OncePerRequestFilter() {

    companion object {
        const val REQUEST_ID_HEADER = "x-request-id"
        const val MDC_REQUEST_ID = "requestId"
    }

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, filterChain: FilterChain) {
        val requestId = request.getHeader(REQUEST_ID_HEADER) ?: UUID.randomUUID().toString()
        MDC.put(MDC_REQUEST_ID, requestId)
        try {
            filterChain.doFilter(request, response)
        } finally {
            MDC.remove(MDC_REQUEST_ID)
        }
    }
}
