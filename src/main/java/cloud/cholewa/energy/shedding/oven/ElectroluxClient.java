package cloud.cholewa.energy.shedding.oven;

import cloud.cholewa.energy.shedding.oven.ElectroluxException.Kind;
import io.netty.channel.ChannelOption;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.zalando.logbook.spring.webflux.LogbookExchangeFilterFunction;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Set;

//The Electrolux Group Developer API (HAS-563; explored in HAS-528, the reference of developer.electrolux.one read
//2026-11-30): every call carries x-api-key, a read also "Authorization: Bearer <access token>".
//- POST /api/v1/token/refresh {"refreshToken"} answers {accessToken, expiresIn (s), tokenType, refreshToken, scope}: a new
//  pair, the refresh token sent is dead from then on. A 401 or 403 is a refusal - the token is not taken.
//- GET /api/v1/appliances/{id}/state answers {applianceId, connectionState, status, properties: {reported: {...}}}.
//- There is no command here at all: PUT /command is never sent - the oven is read only, never stopped (owner, 2026-11-30).
//- The refresh is kept out of Logbook whole - its request and its answer carry the tokens: its client is built without
//  the filter of Logbook (LogbookExchangeFilterFunction of cholewa-commons on the injected builder). The read stays logged
//  - its body holds no token; the Authorization header is masked by the default header filter and x-api-key by
//  LogbookConfig.
//- Built from the injected builder (traced); 5 s to connect, 10 s for an answer, a new connection for every call (the
//  cloud is asked once a minute at most - a pooled connection closed in between would fail the next call); nothing is
//  retried here. A failure is an ElectroluxException with its kind and the status alone, never the body
@Component
public class ElectroluxClient {

    static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(10);
    static final int CONNECT_TIMEOUT_MILLIS = 5000;
    static final String API_KEY = "x-api-key";
    static final String REFRESH = "/api/v1/token/refresh";
    //the id of the oven has a colon (999011524_00:94700001-...), sent as it is - a path segment may hold one, while a
    //variable of a URI template would be encoded as %3A; the literal is still encoded where it is not legal
    static final String STATE = "/api/v1/appliances/%s/state";
    //a 400 may be a request the cloud no longer takes, with the token still live - a failure, not a refusal
    private static final Set<Integer> REFUSAL = Set.of(401, 403);

    private final WebClient api;
    private final WebClient tokens;
    private final JsonMapper jsonMapper;
    private final OvenProperties properties;

    public ElectroluxClient(
        final WebClient.Builder webClientBuilder,
        final JsonMapper jsonMapper,
        final OvenProperties properties
    ) {
        this.api = configured(webClientBuilder.clone(), properties).build();
        this.tokens = withoutLogbook(configured(webClientBuilder.clone(), properties)).build();
        this.jsonMapper = jsonMapper;
        this.properties = properties;
    }

    private static WebClient.Builder configured(final WebClient.Builder builder, final OvenProperties properties) {
        final HttpClient httpClient = HttpClient.newConnection()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, CONNECT_TIMEOUT_MILLIS)
            .responseTimeout(RESPONSE_TIMEOUT);
        return builder
            .baseUrl(properties.baseUrl().toString())
            .clientConnector(new ReactorClientHttpConnector(httpClient))
            .defaultHeader(API_KEY, properties.apiKey());
    }

    //the builder without the filter of Logbook: what goes through it is never logged
    static WebClient.Builder withoutLogbook(final WebClient.Builder builder) {
        return builder.filters(filters -> filters.removeIf(LogbookExchangeFilterFunction.class::isInstance));
    }

    //a new pair for this refresh token - which is dead once the cloud answered
    public Mono<TokenPair> refresh(final String refreshToken) {
        return tokens.post()
            .uri(REFRESH)
            .contentType(MediaType.APPLICATION_JSON)
            .accept(MediaType.APPLICATION_JSON)
            .bodyValue(jsonMapper.createObjectNode().put("refreshToken", refreshToken))
            .retrieve()
            .onStatus(status -> REFUSAL.contains(status.value()), response -> Mono.just(new ElectroluxException(
                Kind.REFUSED, "The Electrolux cloud refused the refresh token: HTTP " + response.statusCode().value())))
            .onStatus(HttpStatusCode::isError, ElectroluxClient::failure)
            .bodyToMono(String.class)
            .switchIfEmpty(Mono.error(() -> new ElectroluxException(Kind.FAILED, "The Electrolux cloud answered no token")))
            .map(this::pair)
            .onErrorMap(failure -> !(failure instanceof ElectroluxException), failure -> new ElectroluxException(
                Kind.FAILED, "The Electrolux cloud did not answer for a token: " + failure.getClass().getSimpleName()));
    }

    //the state of the oven as the cloud has it
    public Mono<JsonNode> state(final String accessToken) {
        return api.get()
            .uri(STATE.formatted(properties.applianceId()))
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
            .accept(MediaType.APPLICATION_JSON)
            .retrieve()
            .onStatus(status -> status.value() == HttpStatus.UNAUTHORIZED.value(), response -> Mono.just(
                new ElectroluxException(Kind.UNAUTHORIZED, "The Electrolux cloud did not take the access token")))
            .onStatus(HttpStatusCode::isError, ElectroluxClient::failure)
            .bodyToMono(String.class)
            .switchIfEmpty(Mono.error(() -> new ElectroluxException(Kind.FAILED,
                "The Electrolux cloud answered without a body")))
            .map(this::tree)
            .onErrorMap(failure -> !(failure instanceof ElectroluxException), failure -> new ElectroluxException(
                Kind.FAILED, "The Electrolux cloud did not answer: " + failure.getClass().getSimpleName()));
    }

    private static Mono<Throwable> failure(final ClientResponse response) {
        final int status = response.statusCode().value();
        return Mono.just(status == HttpStatus.TOO_MANY_REQUESTS.value()
            ? new ElectroluxException(Kind.TOO_MANY, "The Electrolux cloud answered HTTP 429 - the quota is used up")
            : new ElectroluxException(Kind.FAILED, "The Electrolux cloud answered HTTP " + status));
    }

    private TokenPair pair(final String body) {
        final JsonNode root = tree(body);
        final String accessToken = root.path("accessToken").asString("");
        final String refreshToken = root.path("refreshToken").asString("");
        final long expiresIn = root.path("expiresIn").asLong(0);
        if (accessToken.isBlank() || refreshToken.isBlank() || expiresIn <= 0) {
            throw new ElectroluxException(Kind.FAILED, "The Electrolux cloud gave no token pair");
        }
        return new TokenPair(accessToken, refreshToken, Duration.ofSeconds(expiresIn));
    }

    private JsonNode tree(final String body) {
        try {
            return jsonMapper.readTree(body);
        } catch (final RuntimeException notJson) {
            throw new ElectroluxException(Kind.FAILED, "The Electrolux cloud answered something that is not JSON");
        }
    }

    //a new pair of the cloud - never printed
    public record TokenPair(String accessToken, String refreshToken, Duration expiresIn) {

        @Override
        public String toString() {
            return "TokenPair[expiresIn=" + expiresIn + "]";
        }
    }
}
