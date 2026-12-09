package co.fixgo.access.config;

import co.fixgo.access.client.ClientProfileGateway;
import co.fixgo.access.client.http.ClientServiceHttpGateway;
import java.net.http.HttpClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Real client-service adapter, used when the client-service integration is in real mode (the default). */
@Configuration
@ConditionalOnIntegration(port = "client-service", mode = "real")
public class ClientServiceClientConfig {

    /** Timeouts come from fixgo.external.* (RNF-12). */
    static RestClient restClient(ClientServiceProperties properties, ExternalCallProperties timeouts) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(timeouts.connectTimeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(timeouts.readTimeout());
        return RestClient.builder().baseUrl(properties.baseUrl()).requestFactory(factory).build();
    }

    @Bean
    ClientProfileGateway clientProfileGateway(ClientServiceProperties properties, ExternalCallProperties timeouts,
                                              InternalKeyProperties internalKey) {
        return new ClientServiceHttpGateway(restClient(properties, timeouts), internalKey);
    }
}
