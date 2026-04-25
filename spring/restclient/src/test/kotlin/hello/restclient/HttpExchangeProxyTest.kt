package hello.restclient

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.web.client.HttpServerErrorException

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HttpExchangeProxyTest : RestClientFlowTestBase() {

    @Test
    fun `프록시 호출도 RestClient 직접 호출과 동일한 인터셉터 체인을 거친다`() {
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
    fun `프록시 호출의 5xx도 동일한 기본 ResponseErrorHandler가 디코딩한다`() {
        val ex = assertThrows<HttpServerErrorException> { apiClient.serverError() }

        assertThat(ex.statusCode.value()).isEqualTo(500)
        assertThat(recorder.errorHandlerEvents()).contains(
            "errorHandler.handleError:500 INTERNAL_SERVER_ERROR",
        )
    }

    @Test
    fun `프록시는 요청을 보내기 전에 @RequestParam을 쿼리 스트링으로, @RequestBody를 JSON으로 변환한다`() {
        val echoed = apiClient.echo(tag = "from-proxy", body = mapOf("k" to 1, "v" to "two"))

        assertThat(echoed["tag"]).isEqualTo("from-proxy")
        @Suppress("UNCHECKED_CAST")
        val received = echoed["received"] as Map<String, Any>
        assertThat(received).containsEntry("k", 1).containsEntry("v", "two")
    }
}
