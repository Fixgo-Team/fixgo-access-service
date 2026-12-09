package co.fixgo.access.controller;

import static org.assertj.core.api.Assertions.assertThat;

import co.fixgo.access.config.HttpProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientIpResolverTest {

    private static MockHttpServletRequest request(String remote, String forwarded) {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setRemoteAddr(remote);
        if (forwarded != null) {
            r.addHeader("X-Forwarded-For", forwarded);
        }
        return r;
    }

    @Test
    void usesTheSocketAddressByDefaultAndIgnoresAForgedHeader() {
        ClientIpResolver resolver = new ClientIpResolver(new HttpProperties(false));

        assertThat(resolver.resolve(request("10.0.0.5", "1.2.3.4"))).isEqualTo("10.0.0.5");
    }

    @Test
    void usesTheFirstForwardedHopOnlyWhenTrusted() {
        ClientIpResolver resolver = new ClientIpResolver(new HttpProperties(true));

        assertThat(resolver.resolve(request("10.0.0.5", " 1.2.3.4 , 10.0.0.9"))).isEqualTo("1.2.3.4");
    }

    @Test
    void fallsBackToTheSocketWhenTheHeaderIsMissingOrBlank() {
        ClientIpResolver resolver = new ClientIpResolver(new HttpProperties(true));

        assertThat(resolver.resolve(request("10.0.0.5", null))).isEqualTo("10.0.0.5");
        assertThat(resolver.resolve(request("10.0.0.5", "  "))).isEqualTo("10.0.0.5");
        assertThat(resolver.resolve(request("10.0.0.5", " , 9.9.9.9"))).isEqualTo("10.0.0.5");
    }

    @Test
    void theResultFitsTheAuditColumn() {
        ClientIpResolver resolver = new ClientIpResolver(new HttpProperties(true));

        assertThat(resolver.resolve(request("10.0.0.5", "x".repeat(100)))).hasSize(45);
    }
}
