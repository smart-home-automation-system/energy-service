package cloud.cholewa.energy.shedding.oven;

import cloud.cholewa.energy.shedding.oven.ElectroluxClient.TokenPair;
import cloud.cholewa.energy.shedding.oven.ElectroluxException.Kind;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

//the client of the Electrolux cloud (HAS-563) against a stub: the refresh as the reference gives it, the state read with
//the key and the access token, every failure by its kind without the body; no command at all
class ElectroluxClientTest {

    static final String APPLIANCE = "999011524_00:94700001-443E070ABC12";
    static final String PAIR = """
        {"accessToken":"%s","expiresIn":43200,"tokenType":"Bearer","refreshToken":"%s","scope":"email offline_access"}""";
    static final String STATE = """
        {"applianceId":"999011524_00:94700001-443E070ABC12","connectionState":"connected","status":"enabled",
         "properties":{"reported":{"applianceState":"%s","doorState":"CLOSED"}}}""";

    private MockWebServer server;
    private ElectroluxClient client;

    static OvenProperties properties(final MockWebServer server) {
        return new OvenProperties(URI.create("http://localhost:" + server.getPort()), "the-key", "first-refresh",
            APPLIANCE);
    }

    static MockResponse json(final int status, final String body) {
        return new MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build();
    }

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        client = new ElectroluxClient(WebClient.builder(), JsonMapper.builder().build(), properties(server));
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    @Test
    void should_exchange_the_refresh_token_for_a_new_pair() throws InterruptedException {
        server.enqueue(json(200, PAIR.formatted("access-2", "refresh-2")));

        client.refresh("refresh-1").as(StepVerifier::create)
            .expectNext(new TokenPair("access-2", "refresh-2", Duration.ofHours(12)))
            .verifyComplete();

        final RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("POST");
        assertThat(request.getUrl().encodedPath()).isEqualTo("/api/v1/token/refresh");
        assertThat(request.getHeaders().get("x-api-key")).isEqualTo("the-key");
        assertThat(request.getHeaders().get("Authorization")).isNull();
        assertThat(request.getHeaders().get("Content-Type")).startsWith("application/json");
        assertThat(request.getBody().utf8()).isEqualTo("{\"refreshToken\":\"refresh-1\"}");
    }

    //the token is not taken - the owner has to take a new one
    @ParameterizedTest
    @ValueSource(ints = {401, 403})
    void should_take_a_refusal_of_the_refresh_token_as_refused(final int status) {
        server.enqueue(json(status, "{\"error\":\"cas_3400\",\"message\":\"Unauthorized\",\"detail\":\"refresh-1\"}"));

        client.refresh("refresh-1").as(StepVerifier::create)
            .expectErrorSatisfies(failure -> assertThat(failure).isInstanceOfSatisfying(ElectroluxException.class,
                electrolux -> {
                    assertThat(electrolux.kind()).isEqualTo(Kind.REFUSED);
                    assertThat(electrolux.getMessage()).contains(String.valueOf(status)).doesNotContain("refresh-1");
                }))
            .verify();
    }

    @Test
    void should_take_a_pair_without_its_tokens_as_a_failure() {
        server.enqueue(json(200, "{\"accessToken\":\"access-2\",\"expiresIn\":43200}"));

        client.refresh("refresh-1").as(StepVerifier::create)
            .expectErrorSatisfies(failure -> assertThat(((ElectroluxException) failure).kind()).isEqualTo(Kind.FAILED))
            .verify();
    }

    //a request the cloud no longer takes, or its fault - the token may well be live: no refusal, so no alert
    @ParameterizedTest
    @ValueSource(ints = {400, 500})
    void should_take_a_bad_request_or_a_server_error_of_the_refresh_as_a_failure_not_a_refusal(final int status) {
        server.enqueue(json(status, "{\"error\":\"developers_0005\"}"));

        client.refresh("refresh-1").as(StepVerifier::create)
            .expectErrorSatisfies(failure -> assertThat(((ElectroluxException) failure).kind()).isEqualTo(Kind.FAILED))
            .verify();
    }

    @Test
    void should_read_the_state_with_the_key_and_the_access_token() throws InterruptedException {
        server.enqueue(json(200, STATE.formatted("RUNNING")));

        client.state("access-1").as(StepVerifier::create)
            .assertNext(answer -> assertThat(answer.path("properties").path("reported").path("applianceState")
                .asString()).isEqualTo("RUNNING"))
            .verifyComplete();

        final RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("GET");
        assertThat(request.getUrl().encodedPath()).isEqualTo("/api/v1/appliances/" + APPLIANCE + "/state");
        assertThat(request.getHeaders().get("x-api-key")).isEqualTo("the-key");
        assertThat(request.getHeaders().get("Authorization")).isEqualTo("Bearer access-1");
    }

    @Test
    void should_take_a_401_of_the_read_as_unauthorized() {
        server.enqueue(json(401, "{}"));

        client.state("access-1").as(StepVerifier::create)
            .expectErrorSatisfies(failure -> assertThat(((ElectroluxException) failure).kind())
                .isEqualTo(Kind.UNAUTHORIZED))
            .verify();
    }

    @Test
    void should_take_a_429_as_too_many() {
        server.enqueue(json(429, "{}"));

        client.state("access-1").as(StepVerifier::create)
            .expectErrorSatisfies(failure -> assertThat(((ElectroluxException) failure).kind()).isEqualTo(Kind.TOO_MANY))
            .verify();
    }

    @Test
    void should_take_an_answer_that_is_not_json_as_a_failure() {
        server.enqueue(json(200, "<html>maintenance</html>"));

        client.state("access-1").as(StepVerifier::create)
            .expectErrorSatisfies(failure -> assertThat(failure).isInstanceOfSatisfying(ElectroluxException.class,
                electrolux -> assertThat(electrolux.getMessage()).doesNotContain("maintenance")))
            .verify();
    }

    //read only, never stopped (owner, 2026-11-30): the client has no way to send a command
    @Test
    void should_offer_nothing_but_the_refresh_and_the_read() {
        assertThat(Arrays.stream(ElectroluxClient.class.getDeclaredMethods())
            .filter(method -> Modifier.isPublic(method.getModifiers()))
            .map(Method::getName))
            .containsExactlyInAnyOrder("refresh", "state");
    }

    @Test
    void should_never_print_the_tokens_of_a_pair_or_the_key() {
        assertThat(new TokenPair("access-2", "refresh-2", Duration.ofHours(12)).toString())
            .doesNotContain("access-2").doesNotContain("refresh-2");
        assertThat(properties(server).toString()).doesNotContain("the-key").doesNotContain("first-refresh");
    }
}
