package com.linagora.sensitivedata.detection.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

class IpAddressRuleTest {

    private final IpAddressRule rule = new IpAddressRule();

    @Test
    void findsAnAddressAfterAContextWordAndReportsOnlyTheAddress() {
        final String text = "Connexion de M. Test, adresse IP : 82.64.10.20 le 3 mars.";
        final int start = text.indexOf("82.");

        final List<Match> matches = rule.find(new PageText(3, text));

        assertEquals(1, matches.size());
        assertEquals(EntityType.IP_ADDRESS, matches.get(0).type());
        assertEquals(3, matches.get(0).page());
        assertEquals(start, matches.get(0).start());
        assertEquals(start + "82.64.10.20".length(), matches.get(0).end());
    }

    @Test
    void findsAnIpv6AddressAfterAContextWord() {
        final String text = "IP address 2a01:e0a:12:3400::2f";

        assertEquals(1, rule.find(new PageText(1, text)).size());
    }

    @Test
    void addressWithoutContextIsIgnored() {
        assertTrue(rule.find(new PageText(1, "Listen on 0.0.0.0:8080, upstream 82.64.10.20:5432")).isEmpty());
    }

    @Test
    void contextOnAnotherLineIsIgnored() {
        assertTrue(rule.find(new PageText(1, "adresse IP\n82.64.10.20")).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.1.2.3", "192.168.0.12", "172.16.5.4", "127.0.0.1", "169.254.1.1", "0.0.0.0",
            "100.64.0.9", "224.0.0.5", "::1", "fe80::1", "fd12:3456:789a::1"})
    void privateAndReservedRangesAreIgnoredWhateverTheContext(final String address) {
        assertTrue(rule.find(new PageText(1, "adresse IP : " + address)).isEmpty(), address);
    }

    @ParameterizedTest
    @ValueSource(strings = {"256.1.1.1", "1.2.3", "1.2.3.4.5", "version 1.2.3.400"})
    void notAnAddress(final String text) {
        assertTrue(rule.find(new PageText(1, "adresse IP : " + text)).isEmpty(), text);
    }

    @Test
    void aTimeOrAMacAddressIsNotAnIpv6Address() {
        assertTrue(rule.find(new PageText(1, "IP : 12:30:45")).isEmpty());
        assertTrue(rule.find(new PageText(1, "IP : 00:1a:2b:3c:4d:5e")).isEmpty());
    }
}
