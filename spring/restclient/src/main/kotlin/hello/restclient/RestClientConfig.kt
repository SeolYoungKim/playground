package hello.restclient

import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.client.RestClient

@Configuration
class RestClientConfig {

    // EventRecorder 빈은 컨텍스트에 없을 수도(프로덕션) 있고 있을 수도(테스트) 있다.
    // ObjectProvider 로 받아 있을 때만 인터셉터/에러핸들러에 끼워넣는다 — 프로덕션 동작은
    // recorder=null 인 채로 그대로 유지되고, 테스트는 EventRecorder 빈만 등록하면
    // 프로덕션 RestClient 가 그대로 관찰 가능해진다.
    @Bean
    fun loggingErrorHandler(recorderProvider: ObjectProvider<EventRecorder>): LoggingErrorHandler =
        LoggingErrorHandler(recorderProvider.ifAvailable)

    @Bean
    fun restClient(
        errorHandler: LoggingErrorHandler,
        recorderProvider: ObjectProvider<EventRecorder>,
        @Value("\${app.base-url:http://localhost:8080}") baseUrl: String,
    ): RestClient {
        val recorder: EventRecorder? = recorderProvider.ifAvailable
        return RestClient.builder()
            .baseUrl(baseUrl)
            .requestInterceptor(TaggedInterceptor("A-outer", recorder))
            .requestInterceptor(TaggedInterceptor("B-middle", recorder))
            .requestInterceptor(TaggedInterceptor("C-inner", recorder))
            .defaultStatusHandler(errorHandler)
            .build()
    }
}
