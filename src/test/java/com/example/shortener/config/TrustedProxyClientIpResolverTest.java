package com.example.shortener.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TrustedProxyClientIpResolverTest {
    @Test
    void ignoresForwardedAddressFromUntrustedPeer() {
        TrustedProxyClientIpResolver resolver = new TrustedProxyClientIpResolver("10.0.0.0/8");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.9");
        request.addHeader("X-Forwarded-For", "192.0.2.10");

        assertEquals("203.0.113.9", resolver.resolve(request));
    }

    @Test
    void resolvesClientAddressThroughExplicitlyTrustedProxyChain() {
        TrustedProxyClientIpResolver resolver =
                new TrustedProxyClientIpResolver("10.0.0.0/8,198.51.100.0/24");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.1.2.3");
        request.addHeader("X-Forwarded-For", "192.0.2.10, 198.51.100.20");

        assertEquals("192.0.2.10", resolver.resolve(request));
    }

    @Test
    void fallsBackToPeerWhenForwardedChainIsMalformed() {
        TrustedProxyClientIpResolver resolver = new TrustedProxyClientIpResolver("10.0.0.0/8");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.1.2.3");
        request.addHeader("X-Forwarded-For", "client.example");

        assertEquals("10.1.2.3", resolver.resolve(request));
    }
}
