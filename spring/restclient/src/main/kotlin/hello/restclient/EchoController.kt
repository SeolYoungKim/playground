package hello.restclient

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

@RestController
@RequestMapping("/api")
class EchoController {
    private val log = LoggerFactory.getLogger(javaClass)

    @GetMapping("/ok")
    fun ok(): Map<String, Any> {
        log.info("[server] /ok")
        return mapOf("message" to "hello", "ts" to Instant.now().toString())
    }

    @GetMapping("/client-error")
    fun clientError(): ResponseEntity<Map<String, Any>> {
        log.info("[server] /client-error -> 400")
        return ResponseEntity.badRequest().body(mapOf("error" to "bad request from server"))
    }

    @GetMapping("/server-error")
    fun serverError(): ResponseEntity<Map<String, Any>> {
        log.info("[server] /server-error -> 500")
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(mapOf("error" to "boom"))
    }

    @GetMapping("/slow")
    fun slow(@RequestParam(defaultValue = "300") delayMs: Long): Map<String, Any> {
        log.info("[server] /slow start delayMs=$delayMs")
        Thread.sleep(delayMs)
        return mapOf("delayedMs" to delayMs)
    }

    @PostMapping("/echo")
    fun echo(
        @RequestParam tag: String,
        @RequestBody body: Map<String, Any>,
    ): Map<String, Any> {
        log.info("[server] /echo tag=$tag body=$body")
        return mapOf("tag" to tag, "received" to body)
    }
}
