package co.fixgo.access.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import co.fixgo.access.client.ClientProfileGateway;
import co.fixgo.access.client.ClientProfileGateway.NewClientProfile;
import co.fixgo.access.client.http.ClientServiceHttpGateway;
import co.fixgo.access.exception.ExternalServiceException;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ClientServiceClientConfigTest {

    @EnableConfigurationProperties({ClientServiceProperties.class, ExternalCallProperties.class,
        InternalKeyProperties.class})
    static class Props { }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(Props.class, ClientServiceClientConfig.class);

    @Test
    void realModeBuildsTheHttpGatewayAndNeedsTheKey() {
        runner.withPropertyValues("fixgo.internal.key=k").run(ctx ->
            assertThat(ctx.getBean(ClientProfileGateway.class)).isInstanceOf(ClientServiceHttpGateway.class));
        runner.withPropertyValues("fixgo.integrations.mode=real", "fixgo.internal.key=k").run(ctx ->
            assertThat(ctx).hasSingleBean(ClientProfileGateway.class));
        runner.run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void fakeModeDoesNotBuildTheHttpGatewayNorNeedTheKey() {
        runner.withPropertyValues("fixgo.integrations.mode=fake").run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx).doesNotHaveBean(ClientProfileGateway.class);
        });
    }

    @Test
    void aSlowClientServiceFailsAfterTheReadTimeout() throws Exception {
        HttpServer slow = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        slow.createContext("/", exchange -> {
            try {
                Thread.sleep(1500);
                exchange.sendResponseHeaders(201, -1);
            } catch (Exception ignored) {
                // the client already gave up
            } finally {
                exchange.close();
            }
        });
        slow.start();
        try {
            var gateway = new ClientServiceHttpGateway(
                ClientServiceClientConfig.restClient(
                    new ClientServiceProperties("http://127.0.0.1:" + slow.getAddress().getPort()),
                    new ExternalCallProperties(Duration.ofMillis(500), Duration.ofMillis(300))),
                new InternalKeyProperties("k"));
            long start = System.nanoTime();
            assertThatThrownBy(() -> gateway.createProfile(new NewClientProfile(1L, "Ana", "3000000000")))
                .isInstanceOf(ExternalServiceException.class);
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(1300));
        } finally {
            slow.stop(0);
        }
    }

    @Test
    void aClosedPortFailsInAControlledWay() {
        var gateway = new ClientServiceHttpGateway(
            ClientServiceClientConfig.restClient(new ClientServiceProperties("http://127.0.0.1:1"),
                new ExternalCallProperties(Duration.ofMillis(500), Duration.ofMillis(500))),
            new InternalKeyProperties("k"));
        assertThatThrownBy(() -> gateway.deleteProfile(1L)).isInstanceOf(ExternalServiceException.class);
    }
}
