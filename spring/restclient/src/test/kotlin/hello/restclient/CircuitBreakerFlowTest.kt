package hello.restclient

import io.github.resilience4j.circuitbreaker.CircuitBreaker as R4jCircuitBreaker
import java.net.ServerSocket
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

/**
 * 프로덕션 [HttpExchangeConfig.apiClient] 와 [RestClientConfig.restClient] 빈을 그대로 주입받아
 * 동작을 검증한다.
 *
 * 두 가지만 신경쓴다:
 *  1) RestClient 의 baseUrl 이 application.yaml 에 8080 으로 박혀 있고, 테스트는
 *     동적 포트가 필요하므로 — 미리 OS 에서 빈 포트를 잡아 server.port 와
 *     app.base-url 양쪽에 같은 값을 [DynamicPropertySource] 로 주입한다.
 *  2) 프로덕션 [RestClientConfig] 가 [EventRecorder] 빈이 컨텍스트에 있으면
 *     인터셉터/에러핸들러에 끼워넣어 주므로 — 테스트는 [TestConfig] 에서
 *     recorder 빈만 등록하면 프로덕션 RestClient 가 그대로 관찰 가능해진다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@Import(CircuitBreakerFlowTest.TestConfig::class)
class CircuitBreakerFlowTest {

    @TestConfiguration
    class TestConfig {
        @Bean
        fun recorder(): EventRecorder = EventRecorder()
    }

    companion object {
        // 클래스 로딩 시점에 OS 에서 빈 포트를 미리 잡아둔다.
        // ServerSocket 은 곧바로 닫히지만, 컨텍스트가 그 포트로 바인딩하기 전까지의
        // 짧은 윈도우 안에 다른 프로세스가 잡을 가능성은 사실상 무시할 수 있다.
        private val testPort: Int = ServerSocket(0).use { it.localPort }

        @JvmStatic
        @DynamicPropertySource
        fun overrideProperties(registry: DynamicPropertyRegistry) {
            registry.add("server.port") { testPort }
            registry.add("app.base-url") { "http://localhost:$testPort" }
        }
    }

    @Autowired
    private lateinit var apiClient: ApiClient

    @Autowired
    private lateinit var recorder: EventRecorder

    @Autowired
    private lateinit var circuitBreakerFactory: Resilience4JCircuitBreakerFactory

    private val cbName = "circuit-breaker"
    private lateinit var r4jCb: R4jCircuitBreaker

    @BeforeEach
    fun resetState() {
        // 같은 이름의 r4j CB 는 레지스트리가 캐시 → 매 테스트 상태/메트릭 초기화
        r4jCb = circuitBreakerFactory.circuitBreakerRegistry.circuitBreaker(cbName)
        r4jCb.reset()
        recorder.clear()
    }

    // ────────────────────────────────────────────────────────────────────────
    // CLOSED + 정상 응답: fallback 미사용, 인터셉터 체인은 양파 구조 그대로
    // ────────────────────────────────────────────────────────────────────────

    @Test
    fun `CB가 CLOSED + 정상 응답이면 실제 응답이 그대로 반환된다 (fallback 미개입)`() {
        val result = apiClient.ok()

        assertThat(result["message"]).isEqualTo("hello")
        assertThat(result).doesNotContainKey("status")
    }

    @Test
    fun `CB가 CLOSED + 정상 응답이면 인터셉터 체인이 BEFORE outer→inner, AFTER inner→outer 순서로 실행된다`() {
        apiClient.ok()

        assertThat(recorder.chainEvents()).containsExactly(
            "BEFORE:A-outer",
            "BEFORE:B-middle",
            "BEFORE:C-inner",
            "AFTER:C-inner:200 OK",
            "AFTER:B-middle:200 OK",
            "AFTER:A-outer:200 OK",
        )
    }

    @Test
    fun `CB가 CLOSED + 정상 응답이면 r4j CB는 그 호출을 성공으로 기록한다`() {
        apiClient.ok()

        assertThat(r4jCb.metrics.numberOfSuccessfulCalls).isEqualTo(1)
        assertThat(r4jCb.metrics.numberOfFailedCalls).isZero()
    }

    // ────────────────────────────────────────────────────────────────────────
    // CLOSED + 5xx: 인터셉터 체인 전부 풀림 → 에러 핸들러 → 예외 → CB 실패 기록 → fallback
    // ────────────────────────────────────────────────────────────────────────

    @Test
    fun `CB가 CLOSED + 5xx면 fallback 결과로 호출자에게는 정상 객체가 반환된다 (예외가 escape하지 않음)`() {
        val result = apiClient.serverError()

        assertThat(result["status"]).isEqualTo("error")
        assertThat(result["data"]).isEqualTo(emptyMap<String, Any>())
    }

    @Test
    fun `CB가 CLOSED + 5xx 흐름 - 인터셉터 BEFORE 체인, AFTER 체인, ResponseErrorHandler 순으로 진행되고 그 뒤에야 fallback이 결과를 만든다`() {
        apiClient.serverError()

        assertThat(recorder.snapshot()).containsSubsequence(
            "BEFORE:A-outer",
            "BEFORE:B-middle",
            "BEFORE:C-inner",
            "AFTER:C-inner:500 INTERNAL_SERVER_ERROR",
            "AFTER:B-middle:500 INTERNAL_SERVER_ERROR",
            "AFTER:A-outer:500 INTERNAL_SERVER_ERROR",
            "errorHandler.hasError:500 INTERNAL_SERVER_ERROR:true",
            "errorHandler.handleError:500 INTERNAL_SERVER_ERROR",
        )
    }

    @Test
    fun `CB가 CLOSED + 5xx면 인터셉터 AFTER는 정상 리턴 형태로 끝난다 (handleError throw가 인터셉터 chain 바깥에서 일어나므로 EXCEPTION 이벤트는 없다)`() {
        apiClient.serverError()

        assertThat(recorder.snapshot()).noneMatch { it.startsWith("EXCEPTION:") }
    }

    @Test
    fun `CB가 CLOSED + 5xx면 r4j CB는 fallback이 결과를 가렸어도 그 호출을 실패로 카운트한다`() {
        apiClient.serverError()

        assertThat(r4jCb.metrics.numberOfFailedCalls).isEqualTo(1)
        assertThat(r4jCb.metrics.numberOfSuccessfulCalls).isZero()
    }

    // ────────────────────────────────────────────────────────────────────────
    // OPEN(강제) + 어떤 호출이든: supplier 가 실행되지 않고 fallback 이 즉시 호출됨
    // → 인터셉터/에러 핸들러는 절대 진입하지 않음 (CB 가 데코레이터 가장 바깥)
    // ────────────────────────────────────────────────────────────────────────

    @Test
    fun `CB가 OPEN이면 fallback이 즉시 결과를 만든다 (서버를 호출하지 않는다)`() {
        r4jCb.transitionToForcedOpenState()

        val result = apiClient.ok()

        assertThat(result["status"]).isEqualTo("fallback")
        assertThat(result["message"]).isEqualTo("Service is temporarily unavailable")
    }

    @Test
    fun `CB가 OPEN이면 RestClient 인터셉터는 BEFORE조차 진입하지 않고 ResponseErrorHandler도 호출되지 않는다`() {
        r4jCb.transitionToForcedOpenState()

        apiClient.ok()

        assertThat(recorder.chainEvents()).isEmpty()
        assertThat(recorder.errorHandlerEvents()).isEmpty()
        assertThat(recorder.snapshot()).isEmpty()
    }

    @Test
    fun `CB가 OPEN이면 호출 인자가 fallback 클래스의 동일 시그니처 메서드로 그대로 전달된다`() {
        r4jCb.transitionToForcedOpenState()

        val result = apiClient.echo(tag = "x-tag", body = mapOf("k" to 1, "v" to "two"))

        assertThat(result["tag"]).isEqualTo("x-tag")
        @Suppress("UNCHECKED_CAST")
        val echoedBody = result["body"] as Map<String, Any>
        assertThat(echoedBody).containsEntry("k", 1).containsEntry("v", "two")
        assertThat(result["note"]).isEqualTo("fallback_echo")
    }

    @Test
    fun `CB가 OPEN이면 fallback 호출은 CB에서 NotPermitted 카운터로 잡힌다 (성공도 실패도 아님)`() {
        r4jCb.transitionToForcedOpenState()

        apiClient.ok()

        assertThat(r4jCb.metrics.numberOfNotPermittedCalls).isEqualTo(1)
        assertThat(r4jCb.metrics.numberOfSuccessfulCalls).isZero()
        assertThat(r4jCb.metrics.numberOfFailedCalls).isZero()
    }
}
