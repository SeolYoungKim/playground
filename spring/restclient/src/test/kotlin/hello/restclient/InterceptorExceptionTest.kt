package hello.restclient

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.http.client.ClientHttpRequestInterceptor
import org.springframework.web.client.RestClient

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class InterceptorExceptionTest {

    @LocalServerPort
    private var port: Int = 0

    private class CircuitBreakerOpenException(message: String) : RuntimeException(message)

    private fun throwingInterceptor(
        tag: String,
        recorder: EventRecorder,
        ex: () -> Throwable,
    ): ClientHttpRequestInterceptor =
        ClientHttpRequestInterceptor { _, _, _ ->
            recorder.record("BEFORE:$tag")
            recorder.record("THROW:$tag")
            throw ex()
        }

    @Test
    fun `가장 안쪽 인터셉터가 비-HTTP 예외를 던지면 바깥 인터셉터들이 차례로 EXCEPTION을 받고 에러 핸들러는 호출되지 않는다`() {
        val recorder = EventRecorder()
        val client = RestClient.builder()
            .baseUrl("http://localhost:$port")
            .requestInterceptor(TaggedInterceptor("A-outer", recorder))
            .requestInterceptor(TaggedInterceptor("B-middle", recorder))
            .requestInterceptor(throwingInterceptor("circuit-breaker", recorder) {
                CircuitBreakerOpenException("circuit is OPEN")
            })
            .defaultStatusHandler(LoggingErrorHandler(recorder))
            .build()

        val ex = assertThrows<CircuitBreakerOpenException> {
            client.get().uri("/api/ok").retrieve().body(Map::class.java)
        }

        assertThat(ex.message).isEqualTo("circuit is OPEN")
        assertThat(recorder.snapshot()).containsExactly(
            "BEFORE:A-outer",
            "BEFORE:B-middle",
            "BEFORE:circuit-breaker",
            "THROW:circuit-breaker",
            "EXCEPTION:B-middle:CircuitBreakerOpenException",
            "EXCEPTION:A-outer:CircuitBreakerOpenException",
        )
        assertThat(recorder.errorHandlerEvents()).isEmpty()
    }

    @Test
    fun `중간 인터셉터에서 예외가 터지면 그 안쪽 인터셉터는 진입조차 하지 않는다`() {
        val recorder = EventRecorder()
        val client = RestClient.builder()
            .baseUrl("http://localhost:$port")
            .requestInterceptor(TaggedInterceptor("A-outer", recorder))
            .requestInterceptor(throwingInterceptor("B-middle-breaker", recorder) {
                CircuitBreakerOpenException("middle layer broke")
            })
            .requestInterceptor(TaggedInterceptor("C-inner", recorder))
            .defaultStatusHandler(LoggingErrorHandler(recorder))
            .build()

        assertThrows<CircuitBreakerOpenException> {
            client.get().uri("/api/ok").retrieve().body(Map::class.java)
        }

        assertThat(recorder.snapshot()).containsExactly(
            "BEFORE:A-outer",
            "BEFORE:B-middle-breaker",
            "THROW:B-middle-breaker",
            "EXCEPTION:A-outer:CircuitBreakerOpenException",
        )
        assertThat(recorder.snapshot()).noneMatch { it.contains("C-inner") }
    }

    @Test
    fun `안쪽 인터셉터가 예외를 던질 때 retrieve() 호출자에게 원본 예외가 래핑 없이 그대로 전달된다`() {
        val recorder = EventRecorder()
        val sentinel = CircuitBreakerOpenException("identity check")
        val client = RestClient.builder()
            .baseUrl("http://localhost:$port")
            .requestInterceptor(TaggedInterceptor("A-outer", recorder))
            .requestInterceptor(throwingInterceptor("circuit-breaker", recorder) { sentinel })
            .build()

        val thrown = assertThrows<CircuitBreakerOpenException> {
            client.get().uri("/api/ok").retrieve().body(Map::class.java)
        }

        assertThat(thrown).isSameAs(sentinel)
    }
}
