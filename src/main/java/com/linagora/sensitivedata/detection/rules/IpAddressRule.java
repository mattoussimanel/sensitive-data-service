package com.linagora.sensitivedata.detection.rules;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.linagora.sensitivedata.domain.EntityType;
import com.linagora.sensitivedata.domain.Match;
import com.linagora.sensitivedata.domain.PageText;

/**
 * IP addresses that belong to a person: found only when a word such as "adresse IP" or
 * "connexion" stands just before it on the same line. The server addresses of a technical document
 * (a bare {@code 10.20.30.40:5432}) say nothing about a person and are left alone, and so are the
 * private, loopback and link-local ranges whatever the context.
 */
@Component
public class IpAddressRule implements Rule {

    private static final String OCTET = "(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)";

    private static final Pattern IPV4 = Pattern.compile(
            "(?<![\\d.])" + OCTET + "(?:\\." + OCTET + "){3}(?!\\d|\\.\\d)");

    /** Eight groups, or a {@code ::} shorthand: a time such as 12:30:45 or a MAC address is not matched. */
    private static final Pattern IPV6 = Pattern.compile(
            "(?<![\\w:.])(?:(?:[0-9A-Fa-f]{1,4}:){7}[0-9A-Fa-f]{1,4}"
                    + "|(?:[0-9A-Fa-f]{1,4}:){1,6}(?::[0-9A-Fa-f]{1,4}){1,6}"
                    + "|(?:[0-9A-Fa-f]{1,4}:){1,7}:|::(?:[0-9A-Fa-f]{1,4}:){0,6}[0-9A-Fa-f]{1,4})(?![\\w:.])");

    /** What must be written shortly before the address for it to be personal. */
    private static final Pattern CONTEXT = Pattern.compile(
            "(?i)(?:\\bip\\b|adresse\\s+ip|ip\\s+address|connexion|connect(?:é|e|ed)|logged\\s+in|sign(?:ed)?[ -]?in"
                    + "|remote[ _]addr|x-forwarded-for|visiteur|visitor)");

    /** How far back the context word may stand, on the same line. */
    private static final int CONTEXT_CHARS = 40;

    @Override
    public EntityType type() {
        return EntityType.IP_ADDRESS;
    }

    @Override
    public List<Match> find(final PageText page) {
        final List<Match> matches = new ArrayList<>();
        collect(IPV4.matcher(page.text()), page, matches);
        collect(IPV6.matcher(page.text()), page, matches);
        return matches;
    }

    private void collect(final Matcher matcher, final PageText page, final List<Match> matches) {
        while (matcher.find()) {
            if (isPublic(matcher.group()) && hasContext(page.text(), matcher.start())) {
                matches.add(new Match(EntityType.IP_ADDRESS, page.number(), matcher.start(), matcher.end(), 1.0));
            }
        }
    }

    private static boolean hasContext(final String text, final int start) {
        final int lineStart = text.lastIndexOf('\n', start - 1) + 1;
        final String before = text.substring(Math.max(lineStart, start - CONTEXT_CHARS), start);
        return CONTEXT.matcher(before).find();
    }

    /** A literal address is parsed without any name lookup. */
    private static boolean isPublic(final String literal) {
        try {
            final InetAddress address = InetAddress.getByName(literal);
            final byte[] bytes = address.getAddress();
            final boolean sharedSpace = bytes.length == 4 && (bytes[0] & 0xFF) == 100 && (bytes[1] & 0xC0) == 64;
            final boolean uniqueLocal = bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC;
            return !(address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                    || address.isSiteLocalAddress() || address.isMulticastAddress() || sharedSpace || uniqueLocal);
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
