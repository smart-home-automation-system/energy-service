package cloud.cholewa.energy.config;

import cloud.cholewa.energy.shedding.oven.ElectroluxClient;
import cloud.cholewa.energy.shedding.oven.OvenProperties;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import org.zalando.logbook.Correlation;
import org.zalando.logbook.HttpRequest;
import org.zalando.logbook.HttpResponse;
import org.zalando.logbook.Logbook;
import org.zalando.logbook.Precorrelation;
import org.zalando.logbook.Sink;
import org.zalando.logbook.spring.webflux.LogbookExchangeFilterFunction;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

//DoD of HAS-563 - no token of the Electrolux cloud in a log: the client on a builder carrying the filter of Logbook, as
//cholewa-commons puts it on the injected one, with the filters of LogbookConfig. The refresh - its request and its answer
//hold the tokens - is never written; the read is, with the access token and the API key masked
class ElectroluxLogbookTest {

    private final List<String> written = new CopyOnWriteArrayList<>();
    private MockWebServer server;
    private ElectroluxClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        final LogbookConfig config = new LogbookConfig();
        final Logbook logbook = Logbook.builder()
            .headerFilter(config.sessionHeaderFilter())
            .bodyFilter(config.maskingBodyFilter())
            .sink(new Capture())
            .build();
        client = new ElectroluxClient(WebClient.builder().filter(new LogbookExchangeFilterFunction(logbook)),
            JsonMapper.builder().build(), new OvenProperties(URI.create("http://localhost:" + server.getPort()),
            "the-api-key", "first-refresh", "oven-1"));
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    private static MockResponse json(final String body) {
        return new MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build();
    }

    @Test
    void should_never_write_the_refresh() {
        server.enqueue(json("""
            {"accessToken":"secret-access","expiresIn":43200,"tokenType":"Bearer","refreshToken":"secret-refresh"}"""));

        client.refresh("used-refresh").as(StepVerifier::create).expectNextCount(1).verifyComplete();

        assertThat(written).isEmpty();
    }

    @Test
    void should_write_the_read_without_the_access_token_and_the_key() {
        server.enqueue(json("""
            {"connectionState":"connected","properties":{"reported":{"applianceState":"RUNNING"}}}"""));

        client.state("secret-access").as(StepVerifier::create).expectNextCount(1).verifyComplete();

        assertThat(written).isNotEmpty()
            .allSatisfy(line -> assertThat(line).doesNotContain("secret-access").doesNotContain("the-api-key"))
            .anySatisfy(line -> assertThat(line).contains("/api/v1/appliances/oven-1/state"))
            .anySatisfy(line -> assertThat(line).contains("RUNNING"));
    }

    //the request and the response as Logbook would write them, filtered
    private final class Capture implements Sink {

        @Override
        public void write(final Precorrelation precorrelation, final HttpRequest request) throws IOException {
            written.add(request.getRequestUri() + " " + request.getHeaders() + " " + request.getBodyAsString());
        }

        @Override
        public void write(final Correlation correlation, final HttpRequest request, final HttpResponse response)
            throws IOException {
            written.add(request.getRequestUri() + " " + request.getHeaders() + " " + request.getBodyAsString());
            written.add(response.getHeaders() + " " + response.getBodyAsString());
        }
    }
}
