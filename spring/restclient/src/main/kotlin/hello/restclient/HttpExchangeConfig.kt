package hello.restclient

import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory
import org.springframework.cloud.client.circuitbreaker.httpservice.CircuitBreakerAdapterDecorator
import org.springframework.cloud.client.circuitbreaker.httpservice.CircuitBreakerRequestValueProcessor
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.client.RestClient
import org.springframework.web.client.support.RestClientAdapter
import org.springframework.web.service.invoker.HttpServiceProxyFactory

@Configuration
class HttpExchangeConfig {

    @Bean
    fun apiClient(restClient: RestClient, circuitBreakerFactory: Resilience4JCircuitBreakerFactory): ApiClient {
        val circuitBreaker = circuitBreakerFactory.create("circuit-breaker")

        val adapter = RestClientAdapter.create(restClient)
        val factory = HttpServiceProxyFactory.builderFor(adapter)
            // 데코레이터의 fallback 매칭은 RequestValuesProcessor 가 박아주는
            // spring.cloud.method.* attribute 에 의존한다. 둘은 한 쌍이다.
            .httpRequestValuesProcessor(CircuitBreakerRequestValueProcessor())  // 폴백 프록시를 찾기 위한 각종 attribute를 넣어준다.
            .exchangeAdapterDecorator { CircuitBreakerAdapterDecorator(it, circuitBreaker, mapOf(
                // fallbackProxy 를 만들 때, CGLIB을 이용해서 만들기 때문에 ApiClientFallback는 open class여야 한다
                ApiClient::class.java.name to ApiClientFallback::class.java  // 실행한 클래스의 FQN으로 폴백 프록시를 찾는다.
            )) }
            .build()
        return factory.createClient(ApiClient::class.java)
    }
}
