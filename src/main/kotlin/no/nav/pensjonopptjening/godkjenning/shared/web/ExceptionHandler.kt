package no.nav.pensjonopptjening.godkjenning.shared.web

import no.nav.pensjonopptjening.godkjenning.shared.logging.AppLogger
import no.nav.pensjonopptjening.godkjenning.shared.security.Kalleravvisning
import no.nav.security.token.support.spring.validation.interceptor.JwtTokenUnauthorizedException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.ControllerAdvice
import org.springframework.web.bind.annotation.ExceptionHandler as SpringExceptionHandler
import org.springframework.web.context.request.WebRequest
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler

@ControllerAdvice
class ExceptionHandler : ResponseEntityExceptionHandler() {

    private val log = AppLogger(ExceptionHandler::class)

    override fun handleHttpMessageNotReadable(ex: HttpMessageNotReadableException, headers: HttpHeaders, status: HttpStatusCode, request: WebRequest): ResponseEntity<Any>? {
        log.info("Ugyldig request-body")
        return handleExceptionInternal(ex, Feilsvar("Ugyldig JSON i request"), headers, HttpStatus.BAD_REQUEST, request)
    }

    override fun handleMethodArgumentNotValid(ex: MethodArgumentNotValidException, headers: HttpHeaders, status: HttpStatusCode, request: WebRequest): ResponseEntity<Any>? {
        val messages = ex.bindingResult.fieldErrors.joinToString(", ") { "${it.field}: ${it.defaultMessage}" }
        log.info("Request feilet validering")
        return handleExceptionInternal(ex, Feilsvar("Ugyldig request: $messages"), headers, HttpStatus.BAD_REQUEST, request)
    }

    @SpringExceptionHandler(value = [JwtTokenUnauthorizedException::class])
    fun handleUnauthorized(ex: JwtTokenUnauthorizedException, request: WebRequest): ResponseEntity<Feilsvar> =
        feilsvar(HttpStatus.UNAUTHORIZED, "Mangler gyldig token")

    @SpringExceptionHandler(value = [Kalleravvisning::class])
    fun handleKalleravvisning(ex: Kalleravvisning, request: WebRequest): ResponseEntity<Feilsvar> {
        val (status, melding) = when (ex) {
            is Kalleravvisning.ManglerIdentitet -> HttpStatus.UNAUTHORIZED to "Mangler betrodd brukeridentitet"
            is Kalleravvisning.IkkeAutorisert -> HttpStatus.FORBIDDEN to "Kallet har ikke tilgang til et entydig miljø"
        }
        return feilsvar(status, melding)
    }

    @SpringExceptionHandler(value = [MethodArgumentTypeMismatchException::class])
    fun handleTypeMismatch(ex: MethodArgumentTypeMismatchException, request: WebRequest): ResponseEntity<Feilsvar> {
        log.info("Ugyldig request-parameter")
        return feilsvar(HttpStatus.BAD_REQUEST, "Ugyldig verdi for parameter '${ex.name}'")
    }

    @SpringExceptionHandler(value = [IllegalArgumentException::class])
    fun handleIllegalArgument(ex: IllegalArgumentException, request: WebRequest): ResponseEntity<Feilsvar> {
        log.info("Ugyldig forespørsel")
        return feilsvar(HttpStatus.BAD_REQUEST, ex.message ?: "Ugyldig forespørsel")
    }

    @SpringExceptionHandler(value = [ResponseStatusException::class])
    fun handleResponseStatus(ex: ResponseStatusException, request: WebRequest): ResponseEntity<Feilsvar> =
        feilsvar(ex.statusCode, "Forespørselen ble avvist")

    @SpringExceptionHandler(value = [Exception::class])
    fun handleUnknown(ex: Exception, request: WebRequest): ResponseEntity<Feilsvar> {
        log.error("Uhåndtert feil", ex)
        return feilsvar(HttpStatus.INTERNAL_SERVER_ERROR, "Ukjent feil")
    }

    private fun feilsvar(status: HttpStatusCode, melding: String): ResponseEntity<Feilsvar> =
        ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(Feilsvar(melding))

    override fun handleExceptionInternal(ex: Exception, body: Any?, headers: HttpHeaders, statusCode: HttpStatusCode, request: WebRequest): ResponseEntity<Any>? {
        if (body !is Feilsvar) {
            log.info("Spring-håndtert feil (${ex.javaClass.simpleName})")
        }
        val safeBody = body as? Feilsvar ?: Feilsvar("Feil i request")
        val safeHeaders = headers.apply { contentType = MediaType.APPLICATION_JSON }
        return super.handleExceptionInternal(ex, safeBody, safeHeaders, statusCode, request)
    }
}
