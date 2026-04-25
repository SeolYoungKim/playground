package hello.restclient

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class InterceptorOrderTest : RestClientFlowTestBase() {

    @Test
    fun `인터셉터는 양파 구조로 동작한다 - 먼저 등록된 것이 가장 바깥이며 BEFORE는 먼저, AFTER는 가장 나중에 호출된다`() {
        restClient.get().uri("/api/ok").retrieve().body(Map::class.java)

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
    fun `에러 핸들러는 인터셉터 체인이 모두 풀린 다음에야 호출된다`() {
        runCatching {
            restClient.get().uri("/api/server-error").retrieve().body(Map::class.java)
        }

        val all = recorder.snapshot()
        val lastChain = all.indexOfLast { it.startsWith("BEFORE:") || it.startsWith("AFTER:") }
        val firstError = all.indexOfFirst { it.startsWith("errorHandler.") }

        assertThat(lastChain).isGreaterThanOrEqualTo(0)
        assertThat(firstError).isGreaterThan(lastChain)
    }

    @Test
    fun `인터셉터는 서버가 실제로 내려준 응답 상태 코드를 그대로 관찰한다`() {
        runCatching {
            restClient.get().uri("/api/client-error").retrieve().body(Map::class.java)
        }

        assertThat(recorder.chainEvents()).containsExactly(
            "BEFORE:A-outer",
            "BEFORE:B-middle",
            "BEFORE:C-inner",
            "AFTER:C-inner:400 BAD_REQUEST",
            "AFTER:B-middle:400 BAD_REQUEST",
            "AFTER:A-outer:400 BAD_REQUEST",
        )
    }
}
