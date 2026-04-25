package hello.restclient

import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.service.annotation.GetExchange
import org.springframework.web.service.annotation.HttpExchange
import org.springframework.web.service.annotation.PostExchange

@HttpExchange(url = "/api")
interface ApiClient {

    @GetExchange("/ok")
    fun ok(): Map<String, Any>

    @GetExchange("/client-error")
    fun clientError(): Map<String, Any>

    @GetExchange("/server-error")
    fun serverError(): Map<String, Any>

    @GetExchange("/slow")
    fun slow(@RequestParam delayMs: Long): Map<String, Any>

    @PostExchange("/echo")
    fun echo(@RequestParam tag: String, @RequestBody body: Map<String, Any>): Map<String, Any>
}
