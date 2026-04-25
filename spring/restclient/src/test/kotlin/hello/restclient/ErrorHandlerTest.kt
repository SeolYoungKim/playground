package hello.restclient

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ErrorHandlerTest : RestClientFlowTestBase() {

    @Test
    fun `4xx 응답에서 retrieve() 체인에 onStatus를 등록하지 않으면 빌더의 기본 ResponseErrorHandler가 호출된다`() {
        val ex = assertThrows<HttpClientErrorException> {
            restClient.get().uri("/api/client-error").retrieve().body(Map::class.java)
        }

        assertThat(ex.statusCode.value()).isEqualTo(400)
        assertThat(recorder.errorHandlerEvents()).contains(
            "errorHandler.hasError:400 BAD_REQUEST:true",
            "errorHandler.handleError:400 BAD_REQUEST",
        )
    }

    @Test
    fun `5xx 응답에서 retrieve() 체인에 onStatus를 등록하지 않으면 빌더의 기본 ResponseErrorHandler가 호출된다`() {
        val ex = assertThrows<HttpServerErrorException> {
            restClient.get().uri("/api/server-error").retrieve().body(Map::class.java)
        }

        assertThat(ex.statusCode.value()).isEqualTo(500)
        assertThat(recorder.errorHandlerEvents()).contains(
            "errorHandler.handleError:500 INTERNAL_SERVER_ERROR",
        )
    }

    @Test
    fun `retrieve() 체인의 onStatus 조건이 매치되면 빌더의 기본 ResponseErrorHandler를 가로챈다`() {
        val ex = assertThrows<IllegalStateException> {
            restClient.get().uri("/api/client-error")
                .retrieve()
                .onStatus({ it.is4xxClientError }) { _, _ ->
                    throw IllegalStateException("caught by per-call onStatus")
                }
                .body(Map::class.java)
        }

        assertThat(ex.message).isEqualTo("caught by per-call onStatus")
        assertThat(recorder.errorHandlerEvents())
            .noneMatch { it.startsWith("errorHandler.handleError") }
    }

    @Test
    fun `retrieve() 체인의 onStatus 조건이 매치되지 않으면 빌더의 기본 ResponseErrorHandler가 그대로 동작한다`() {
        val ex = assertThrows<HttpServerErrorException> {
            restClient.get().uri("/api/server-error")
                .retrieve()
                .onStatus({ it.is4xxClientError }) { _, _ ->
                    throw IllegalStateException("never matched, this should not run")
                }
                .body(Map::class.java)
        }

        assertThat(ex.statusCode.value()).isEqualTo(500)
        assertThat(recorder.errorHandlerEvents()).contains(
            "errorHandler.handleError:500 INTERNAL_SERVER_ERROR",
        )
    }

    @Test
    fun `exchange()는 상태 핸들러를 모두 우회한다 - 5xx에도 예외가 던져지지 않는다`() {
        val statusCode = restClient.get().uri("/api/server-error")
            .exchange { _, response -> response.statusCode.value() }

        assertThat(statusCode).isEqualTo(500)
        assertThat(recorder.errorHandlerEvents()).isEmpty()
    }
}
