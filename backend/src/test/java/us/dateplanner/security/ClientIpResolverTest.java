package us.dateplanner.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import us.dateplanner.config.SecurityProperties;

class ClientIpResolverTest {

    static ClientIpResolver resolver(boolean trust, int hops) {
        return new ClientIpResolver(new SecurityProperties(
                new SecurityProperties.ClientIp(trust, hops), null, null, null, null, null));
    }

    static MockHttpServletRequest req(String remote, String xff) {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setRemoteAddr(remote);
        if (xff != null) r.addHeader("X-Forwarded-For", xff);
        return r;
    }

    @Test
    void defaultsAreOnWithOneHopAndGateOnThePeer() {
        SecurityProperties.ClientIp d = new SecurityProperties.ClientIp(true, 1);
        ClientIpResolver byDefault = new ClientIpResolver(new SecurityProperties(d, null, null, null, null, null));
        // behind nginx (private peer): the proxy-appended rightmost entry, spoofed prefix ignored
        assertThat(byDefault.resolve(req("172.18.0.5", "6.6.6.6, 198.51.100.7"))).isEqualTo("198.51.100.7");
        // local development, no header: the loopback socket
        assertThat(byDefault.resolve(req("127.0.0.1", null))).isEqualTo("127.0.0.1");
        // Internet peer straight to the container: forged header ignored
        assertThat(byDefault.resolve(req("203.0.113.9", "1.2.3.4"))).isEqualTo("203.0.113.9");
    }

    @Test
    void disabledIgnoresTheHeaderSoAClientCannotPickItsOwnBucket() {
        assertThat(resolver(false, 1).resolve(req("203.0.113.9", "1.2.3.4"))).isEqualTo("203.0.113.9");
        assertThat(resolver(false, 1).resolve(req("172.18.0.5", "1.2.3.4"))).isEqualTo("172.18.0.5");
    }

    @Test
    void trustedProxyUsesTheEntryNginxWrote() {
        // nginx: proxy_set_header X-Forwarded-For $remote_addr  -> exactly one entry
        assertThat(resolver(true, 1).resolve(req("172.18.0.5", "198.51.100.7"))).isEqualTo("198.51.100.7");
    }

    @Test
    void spoofedLeadingEntriesAreIgnoredBecauseTheRightmostIsTaken() {
        // nginx: $proxy_add_x_forwarded_for appends the real peer; the client-supplied prefix is untrusted
        assertThat(resolver(true, 1).resolve(req("10.0.0.2", "6.6.6.6, 198.51.100.7"))).isEqualTo("198.51.100.7");
        assertThat(resolver(true, 2).resolve(req("10.0.0.2", "6.6.6.6, 198.51.100.7, 10.0.0.9"))).isEqualTo("198.51.100.7");
    }

    @Test
    void headerFromAPublicPeerIsNotTrustedEvenWhenEnabled() {
        // the container port reached directly from the Internet
        assertThat(resolver(true, 1).resolve(req("203.0.113.9", "1.2.3.4"))).isEqualTo("203.0.113.9");
    }

    @Test
    void fallsBackToTheSocketOnMissingShortOrGarbageHeaders() {
        assertThat(resolver(true, 1).resolve(req("172.18.0.5", null))).isEqualTo("172.18.0.5");
        assertThat(resolver(true, 1).resolve(req("172.18.0.5", " "))).isEqualTo("172.18.0.5");
        assertThat(resolver(true, 3).resolve(req("172.18.0.5", "1.1.1.1"))).isEqualTo("172.18.0.5");
        assertThat(resolver(true, 1).resolve(req("172.18.0.5", "evil.example.com"))).isEqualTo("172.18.0.5");
        assertThat(resolver(true, 1).resolve(req("172.18.0.5", "<script>"))).isEqualTo("172.18.0.5");
    }

    @Test
    void loopbackAndIpv6PrivatePeersAreInternal() {
        assertThat(ClientIpResolver.isInternal("127.0.0.1")).isTrue();
        assertThat(ClientIpResolver.isInternal("192.168.1.4")).isTrue();
        assertThat(ClientIpResolver.isInternal("fd12:3456::1")).isTrue();
        assertThat(ClientIpResolver.isInternal("8.8.8.8")).isFalse();
        assertThat(ClientIpResolver.isInternal("not-an-ip")).isFalse();
    }
}
