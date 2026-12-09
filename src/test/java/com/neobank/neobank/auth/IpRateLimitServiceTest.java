package com.neobank.neobank.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IpRateLimitServiceTest {

    @Test
    void anIpv4AddressIsItsOwnKey() {
        assertThat(IpRateLimitService.clientKey("203.0.113.7")).isEqualTo("203.0.113.7");
    }

    @Test
    void ipv6AddressesInOneSlash64ShareAKeyWhateverTheirSpelling() {
        assertThat(IpRateLimitService.clientKey("2001:db8:1:2::1"))
                .isEqualTo(IpRateLimitService.clientKey("2001:0DB8:0001:0002:abcd:0:0:9"))
                .isEqualTo("20010db800010002/64");
    }

    @Test
    void ipv6AddressesInDifferentSlash64sGetDifferentKeys() {
        assertThat(IpRateLimitService.clientKey("2001:db8:1:2::1"))
                .isNotEqualTo(IpRateLimitService.clientKey("2001:db8:1:3::1"));
    }

    @Test
    void theZoneIdOfAnIpv6AddressIsIgnored() {
        assertThat(IpRateLimitService.clientKey("fe80::1%eth0"))
                .isEqualTo(IpRateLimitService.clientKey("fe80::2"));
    }

    @Test
    void anIpv4MappedIpv6AddressCountsAsTheIpv4Address() {
        assertThat(IpRateLimitService.clientKey("::ffff:203.0.113.7")).isEqualTo("203.0.113.7");
    }
}
