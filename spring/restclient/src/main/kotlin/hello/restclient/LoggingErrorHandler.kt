package hello.restclient

import org.slf4j.LoggerFactory
import org.springframework.http.HttpMethod
import org.springframework.http.client.ClientHttpResponse
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.ResponseErrorHandler
import org.springframework.web.client.UnknownHttpStatusCodeException
import java.net.URI

class LoggingErrorHandler(
    private val recorder: EventRecorder? = null,
) : ResponseErrorHandler {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun hasError(response: ClientHttpResponse): Boolean {
        val isError = response.statusCode.isError
        recorder?.record("errorHandler.hasError:${response.statusCode}:$isError")
        log.info("[errorHandler] hasError? status=${response.statusCode} -> $isError")
        return isError
    }

    override fun handleError(url: URI, method: HttpMethod, response: ClientHttpResponse) {
        val statusCode = response.statusCode
        val statusText = response.statusText
        val headers = response.headers
        val body = response.body.readAllBytes()
        recorder?.record("errorHandler.handleError:$statusCode")
        log.warn("[errorHandler] handleError $method $url status=$statusCode bodyBytes=${body.size}")

        when {
            statusCode.is4xxClientError ->
                throw HttpClientErrorException.create(statusCode, statusText, headers, body, null)
            statusCode.is5xxServerError ->
                throw HttpServerErrorException.create(statusCode, statusText, headers, body, null)
            else ->
                throw UnknownHttpStatusCodeException(statusCode.value(), statusText, headers, body, null)
        }
    }
}
