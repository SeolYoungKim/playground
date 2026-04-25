# `@HttpExchange` + Spring Cloud Circuit Breaker 학습 정리

`@HttpExchange` 인터페이스에 Spring Cloud Circuit Breaker(Resilience4j)를 직접 끼워보면서 정리한 내용. 어떻게 동작하는지, 어디서 잘못 박기 쉬운지, 테스트는 어떻게 짜야 의미가 있는지를 다룬다.

---

## 1. 우리가 다룬 클래스들

| 클래스                                                    | 모듈                                               | 역할                                                                                         |
|--------------------------------------------------------|--------------------------------------------------|--------------------------------------------------------------------------------------------|
| `CircuitBreakerAdapterDecorator`                       | `spring-cloud-commons:5.0.1`                     | `HttpExchangeAdapter` 의 모든 `exchange*` 메서드를 `circuitBreaker.run(supplier, fallback)` 로 감싼다 |
| `CircuitBreakerRequestValueProcessor`                  | 〃                                                | fallback 매칭에 필요한 `spring.cloud.method.*` 속성을 `HttpRequestValues` 에 박는다                     |
| `HttpServiceFallback`                                  | 〃                                                | fallback 클래스를 선언하는 어노테이션 (그룹/서비스 단위로 매핑)                                                   |
| `Resilience4JCircuitBreakerFactory`                    | `spring-cloud-circuitbreaker-resilience4j:5.0.1` | Spring `CircuitBreaker` 인터페이스를 Resilience4j 로 구현하는 팩토리                                     |
| `io.github.resilience4j.circuitbreaker.CircuitBreaker` | `resilience4j-circuitbreaker:2.3.0`              | 실제 상태머신(CLOSED/OPEN/HALF_OPEN). 메트릭/강제 전이 API 보유                                           |

> 패키지 한 줄 요약: `org.springframework.cloud.client.circuitbreaker.httpservice.*` 는 Spring Boot 4 / Spring Cloud 2025.1.1에서 새로 들어온 **HTTP Interface 전용 CB 통합 레이어**다. 어노테이션-AOP 방식 (`@CircuitBreaker`) 과는 완전히 다른 통합 지점이다.

---

## 2. `@HttpExchange` 호출 한 번이 거치는 길

`apiClient.ok()` 한 번이 어떻게 흘러가는지 시점별로 표시한다. 별표 친 곳이 우리가 끼운 두 종류의 데코레이션.

```
caller
  └─ apiClient.ok()
       └─ JDK Dynamic Proxy (HttpServiceProxyFactory.createClient 가 만든 것)
            └─ HttpServiceMethod
                 ├─ @HttpExchange / @GetExchange 메타 파싱
                 ├─ HttpRequestValues 빌드
                 │    └─ HttpRequestValues.Processor 실행
                 │         └─ CircuitBreakerRequestValueProcessor: spring.cloud.method.* 속성 추가
                 │
                 └─ HttpExchangeAdapter 호출
                      │
                      ▼  ★ 시점 ① — exchangeAdapterDecorator
                      CircuitBreakerAdapterDecorator.exchangeFor*(...)
                        ↑ exchange / exchangeForHeaders / exchangeForBody /
                          exchangeForBodilessEntity / exchangeForEntity 모두 동일하게 감쌈
                        └─ circuitBreaker.run(
                             supplier = {
                                  RestClientAdapter.exchangeFor*(...)
                                    └─ restClient.method(GET).uri(...).retrieve().body(Map::class)
                                         │
                                         ▼  ★ 시점 ② — ClientHttpRequestInterceptor
                                         A-outer.intercept
                                           └─ B-middle.intercept
                                                └─ C-inner.intercept
                                                     └─ ClientHttpRequest.execute()  ── 실제 HTTP IO
                                                     ▲ Response 수신
                                                ← C-inner 리턴
                                           ← B-middle 리턴
                                         ← A-outer 리턴
                                         │
                                         ▼  ★ 시점 ③ — ResponseErrorHandler
                                         LoggingErrorHandler.hasError(response)
                                           └─ 4xx/5xx 면 handleError(...) → throw
                                         │
                                         바디 역직렬화 → Map
                             },
                             fallback = { throwable ->
                                  // supplier 가 throw 했거나 CB 가 OPEN 일 때 진입
                                  HttpServiceFallback 으로 매핑된 클래스에서
                                  같은 시그니처 메서드를 리플렉션 호출
                             }
                           )
                      ▲ result 캐스팅
            ← 호출자에게 반환
```

### 시점별 책임

| # | 시점 | 누가 | 무엇을 |
|---|---|---|---|
| ★① | `HttpExchangeAdapter` 진입 직전 | `CircuitBreakerAdapterDecorator` | **CB 보호 / fallback 디스패치**. 호출 전체를 `circuitBreaker.run` 으로 감싸 OPEN 이면 즉시 fallback. |
| ★② | 실제 HTTP 요청 직전/직후 | `ClientHttpRequestInterceptor` | **요청·응답 가공·로깅·인증 헤더·재시도** 등. RestClient 빌더에 등록. |
| ★③ | 응답 수신 직후 | `ResponseErrorHandler` | **상태코드 평가**. 4xx/5xx 면 throw → 그 예외가 ★① 의 supplier 에서 escape → fallback 으로 점프. |

### ★① 과 ★② 의 결정적 차이

- **★①** — `HttpExchangeAdapter` 레벨. 호출 인자(`HttpRequestValues`)와 메서드 시그니처를 보유 → fallback 매칭이 가능. **실제 HTTP 가 어떻게 생겼는지는 모른다.**
- **★②** — `RestClient` 레벨. 실제 `HttpRequest` + 바디 바이트를 손에 쥔다. 헤더 수정/재시도 등 와이어 위의 작업. **어느 `@HttpExchange` 메서드에서 왔는지는 모른다.**

### 상태별 흐름 비교

```
[CLOSED + 200]
  ★① supplier 진입 → ★② intercept → ★③ hasError=false
  → 결과 반환 → CB.onSuccess

[CLOSED + 5xx]
  ★① supplier 진입 → ★② intercept (정상 리턴) → ★③ handleError throw
  → ★① CB 가 throw 받음 → CB.onError → fallback 호출

[OPEN]
  ★① circuitBreaker.run 진입 → supplier 실행 안 함 → fallback 즉시 호출
  → ★② 진입 안 함, ★③ 진입 안 함, 네트워크 IO 없음
```

마지막 케이스가 ★① 을 ★② "바깥" 에 두는 이유다 — OPEN 일 때 **소켓을 안 여는** 게 서킷브레이커의 핵심 효용이다.

---

## 3. 자주 빠뜨리는 함정 — Decorator 와 Processor 는 한 쌍이다

직접 와이어링할 때 가장 빠뜨리기 쉬운 것:

```kotlin
// 잘못된 예 — fallback 이 항상 NoFallbackAvailableException 으로 죽는다
HttpServiceProxyFactory.builderFor(adapter)
    .exchangeAdapterDecorator { CircuitBreakerAdapterDecorator(it, cb, fallbacks) }
    .build()
```

`CircuitBreakerAdapterDecorator` 의 fallback 매칭 로직(`CircuitBreakerConfigurerUtils.getFallback`)은 `HttpRequestValues` 의 attribute 에서 메서드명/파라미터 타입/인자/선언클래스를 읽는다. **이 attribute 를 박아주는 게 `CircuitBreakerRequestValueProcessor` 다.** 둘 중 하나만 등록하면 데코레이터는 작동하는 것 같지만 fallback 디스패치 단계에서 매칭에 실패한다.

```kotlin
// 올바른 예 — 두 개를 한 쌍으로 등록
HttpServiceProxyFactory.builderFor(adapter)
    .httpRequestValuesProcessor(CircuitBreakerRequestValueProcessor())   // ← 이게 빠지면 안 된다
    .exchangeAdapterDecorator { CircuitBreakerAdapterDecorator(it, cb, fallbacks) }
    .build()
```

Spring Cloud 자체의 `CircuitBreakerRestClientHttpServiceGroupConfigurer` 가 이 둘을 항상 함께 등록하는 이유다. 그룹 기반 설정(`@ImportHttpServices` + `CircuitBreakerFactory` 빈) 을 쓸 때는 자동으로 처리되지만, **이 프로젝트처럼 직접 `@Bean` 으로 짜는 경우엔 잊지 말아야 한다.**

---

## 4. 테스트가 무엇을 검증하는가

`CircuitBreakerFlowTest` 11개의 테스트가 다음 표를 채운다.

| 시나리오 | 검증 포인트 |
|---|---|
| **CLOSED + 200** | 실제 응답이 그대로 반환됨 (fallback 키 부재) |
| | 인터셉터 BEFORE outer→inner, AFTER inner→outer (`containsExactly`) |
| | `numberOfSuccessfulCalls` +1 |
| **CLOSED + 500** | fallback 결과가 호출자에게 반환됨 (예외 escape 안 함) |
| | 인터셉터 BEFORE 체인 → AFTER 체인 → `errorHandler.hasError` → `errorHandler.handleError` 순서 (`containsSubsequence`) |
| | 인터셉터 catch 는 발동 안 함 — `handleError` throw 가 인터셉터 chain 바깥에서 일어나기 때문 |
| | fallback 이 결과를 가렸어도 `numberOfFailedCalls` +1 |
| **OPEN (강제)** | fallback 이 즉시 호출됨, 서버 호출 없음 |
| | 인터셉터/에러핸들러 모두 진입 안 함 — recorder 가 비어있음으로 증명 |
| | 호출 인자가 fallback 클래스의 동일 시그니처 메서드로 그대로 전달됨 |
| | `numberOfNotPermittedCalls` +1, success/failure 카운터는 0 |

특히 마지막 두 줄이 ★① 이 ★② 보다 바깥에 있다는 결정적 증거다.

---

## 5. 한 줄 정리

- `CircuitBreakerAdapterDecorator` 는 **HTTP Interface 호출 전체** 를 `circuitBreaker.run` 으로 감싼다.
- `ClientHttpRequestInterceptor` 는 **실제 HTTP 요청만** 감싼다. CB 안쪽이다.
- 두 가지 데코레이션이 명확히 분리되어 있어, OPEN 상태에서는 인터셉터·HTTP IO 가 통째로 우회된다.
- 직접 와이어링할 때는 `CircuitBreakerAdapterDecorator` 와 `CircuitBreakerRequestValueProcessor` 를 **항상 한 쌍** 으로 등록한다.

---

## 디렉터리

```
src/main/kotlin/hello/restclient/
├── ApiClient.kt              ── @HttpExchange 인터페이스
├── ApiClientFallback.kt      ── ApiClient 구현체 (fallback 응답)
├── EchoController.kt         ── 테스트용 서버 엔드포인트
├── EventRecorder.kt          ── 흐름 관찰용 레코더
├── HttpExchangeConfig.kt     ── apiClient 빈 + CB 데코레이터 와이어링
├── LoggingErrorHandler.kt    ── ResponseErrorHandler 구현
├── RestClientConfig.kt       ── restClient 빈
└── TaggedInterceptor.kt      ── ClientHttpRequestInterceptor 구현

src/test/kotlin/hello/restclient/
├── CircuitBreakerFlowTest.kt    ── ★ 오늘의 결과물
├── ErrorHandlerTest.kt          ── ResponseErrorHandler 동작
├── HttpExchangeProxyTest.kt     ── HTTP Interface 프록시 동작
├── InterceptorExceptionTest.kt  ── 인터셉터 예외 전파
├── InterceptorOrderTest.kt      ── 인터셉터 양파 구조
└── RestClientFlowTestBase.kt    ── 공유 테스트 베이스
```
