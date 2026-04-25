package hello.restclient

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.client.RestClient

@Configuration
class RestClientConfig {

    @Bean
    fun loggingErrorHandler(): LoggingErrorHandler = LoggingErrorHandler()

    @Bean
    fun restClient(
        errorHandler: LoggingErrorHandler,
        @Value("\${app.base-url:http://localhost:8080}") baseUrl: String,
    ): RestClient {
        return RestClient.builder()
            .baseUrl(baseUrl)
            .requestInterceptor(TaggedInterceptor("A-outer"))
            .requestInterceptor(TaggedInterceptor("B-middle"))
            .requestInterceptor(TaggedInterceptor("C-inner"))
            .defaultStatusHandler(errorHandler)
            .build()
    }
}
