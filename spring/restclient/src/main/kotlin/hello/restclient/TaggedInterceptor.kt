package hello.restclient

import org.slf4j.LoggerFactory
import org.springframework.http.HttpRequest
import org.springframework.http.client.ClientHttpRequestExecution
import org.springframework.http.client.ClientHttpRequestInterceptor
import org.springframework.http.client.ClientHttpResponse

class TaggedInterceptor(
    private val tag: String,
    private val recorder: EventRecorder? = null,
) : ClientHttpRequestInterceptor {

    private val log = LoggerFactory.getLogger("interceptor.$tag")

    override fun intercept(
        request: HttpRequest,
        body: ByteArray,
        execution: ClientHttpRequestExecution,
    ): ClientHttpResponse {
        recorder?.record("BEFORE:$tag")
        log.info(">>> [$tag] BEFORE  ${request.method} ${request.uri}")
        try {
            val response = execution.execute(request, body)
            recorder?.record("AFTER:$tag:${response.statusCode}")
            log.info("<<< [$tag] AFTER   status=${response.statusCode}")
            return response
        } catch (ex: Exception) {
            recorder?.record("EXCEPTION:$tag:${ex.javaClass.simpleName}")
            log.warn("!!! [$tag] EXCEPTION ${ex.javaClass.simpleName}: ${ex.message}")
            throw ex
        }
    }
}
