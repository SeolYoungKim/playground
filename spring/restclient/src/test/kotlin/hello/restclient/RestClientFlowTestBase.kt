package hello.restclient

import org.junit.jupiter.api.BeforeEach
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.web.client.RestClient
import org.springframework.web.client.support.RestClientAdapter
import org.springframework.web.service.invoker.HttpServiceProxyFactory

abstract class RestClientFlowTestBase {

    @LocalServerPort
    protected var port: Int = 0

    protected lateinit var recorder: EventRecorder
    protected lateinit var restClient: RestClient
    protected lateinit var apiClient: ApiClient

    @BeforeEach
    fun wireRestClient() {
        recorder = EventRecorder()
        restClient = RestClient.builder()
            .baseUrl("http://localhost:$port")
            .requestInterceptor(TaggedInterceptor("A-outer", recorder))
            .requestInterceptor(TaggedInterceptor("B-middle", recorder))
            .requestInterceptor(TaggedInterceptor("C-inner", recorder))
            .defaultStatusHandler(LoggingErrorHandler(recorder))
            .build()

        val adapter = RestClientAdapter.create(restClient)
        apiClient = HttpServiceProxyFactory.builderFor(adapter).build()
            .createClient(ApiClient::class.java)
    }
}
