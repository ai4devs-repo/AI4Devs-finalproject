package co.prestalab.auth.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientIpResolverTest {

    private static ClientIpResolver resolver(boolean trustForwardedFor) {
        return new ClientIpResolver(new AuthProperties(
                new AuthProperties.RegisterRateLimit(10, java.time.Duration.ofMinutes(15)), trustForwardedFor));
    }

    private static MockHttpServletRequest request(String forwardedFor) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.9");
        if (forwardedFor != null) {
            request.addHeader("X-Forwarded-For", forwardedFor);
        }
        return request;
    }

    @Test
    void takesTheFirstForwardedAddressWhenTrusted() {
        assertThat(resolver(true).resolve(request("203.0.113.5, 10.1.1.1"))).isEqualTo("203.0.113.5");
    }

    @Test
    void ignoresTheForwardedHeaderWhenNotTrusted() {
        assertThat(resolver(false).resolve(request("203.0.113.5"))).isEqualTo("10.0.0.9");
    }

    @Test
    void fallsBackToTheRemoteAddressWithoutOrWithBlankHeader() {
        assertThat(resolver(true).resolve(request(null))).isEqualTo("10.0.0.9");
        assertThat(resolver(true).resolve(request("  "))).isEqualTo("10.0.0.9");
        assertThat(resolver(true).resolve(request(" , 1.1.1.1"))).isEqualTo("10.0.0.9");
    }
}
