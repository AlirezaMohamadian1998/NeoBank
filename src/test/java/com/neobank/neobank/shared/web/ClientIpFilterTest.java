package com.neobank.neobank.shared.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpFilterTest {

    private static final String SECRET = "proxy-secret";
    private static final String PROXY_IP = "104.23.124.53";

    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");

    @BeforeEach
    void setUp() {
        request.setRemoteAddr(PROXY_IP);
    }

    @Test
    void withTheSecretTheFirstForwardedAddressIsTheVisitor() throws Exception {
        request.addHeader("X-Proxy-Secret", SECRET);
        request.addHeader("X-Forwarded-For", "203.0.113.7, 198.51.100.1");

        assertThat(remoteAddressSeenBehindTheFilter(SECRET)).isEqualTo("203.0.113.7");
    }

    @Test
    void withoutTheSecretTheForwardedAddressIsIgnored() throws Exception {
        request.addHeader("X-Forwarded-For", "203.0.113.7");

        assertThat(remoteAddressSeenBehindTheFilter(SECRET)).isEqualTo(PROXY_IP);
    }

    @Test
    void withAWrongSecretTheForwardedAddressIsIgnored() throws Exception {
        request.addHeader("X-Proxy-Secret", "guess");
        request.addHeader("X-Forwarded-For", "203.0.113.7");

        assertThat(remoteAddressSeenBehindTheFilter(SECRET)).isEqualTo(PROXY_IP);
    }

    @Test
    void anEmptySecretMatchesNothingWhenNoneIsConfigured() throws Exception {
        request.addHeader("X-Proxy-Secret", "");
        request.addHeader("X-Forwarded-For", "203.0.113.7");

        assertThat(remoteAddressSeenBehindTheFilter("")).isEqualTo(PROXY_IP);
    }

    @Test
    void withoutAForwardedAddressTheConnectionAddressIsKept() throws Exception {
        request.addHeader("X-Proxy-Secret", SECRET);

        assertThat(remoteAddressSeenBehindTheFilter(SECRET)).isEqualTo(PROXY_IP);
    }

    private String remoteAddressSeenBehindTheFilter(String configuredSecret) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        new ClientIpFilter(configuredSecret).doFilter(request, new MockHttpServletResponse(), chain);
        return chain.getRequest().getRemoteAddr();
    }
}
