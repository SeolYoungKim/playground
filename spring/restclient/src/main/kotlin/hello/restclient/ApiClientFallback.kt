package hello.restclient

import org.slf4j.LoggerFactory

open class ApiClientFallback : ApiClient {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun ok(): Map<String, Any> {
        return mapOf("status" to "fallback", "message" to "Service is temporarily unavailable")
    }

    override fun clientError(): Map<String, Any> {
        // 클라이언트 에러(4xx) 상황에서도 서킷이 오픈되었다면 보여줄 기본 응답
        return mapOf("error" to "fallback_active")
    }

    override fun serverError(): Map<String, Any> {
        return mapOf("status" to "error", "data" to emptyMap<String, Any>())
    }

    override fun slow(delayMs: Long): Map<String, Any> {
        // 타임아웃 등으로 서킷 오픈 시 반환
        return mapOf("info" to "default_slow_response")
    }

    override fun echo(tag: String, body: Map<String, Any>): Map<String, Any> {
        // 전달받은 데이터를 일부 가공해서 돌려주거나 에러 메시지 반환
        return mapOf("tag" to tag, "body" to body, "note" to "fallback_echo")
    }
}