package com.securedoc.platform.api.intake.sender;

import com.securedoc.platform.application.exception.AccessDeniedException;
import com.securedoc.platform.application.integration.PresentedCertificate;
import com.securedoc.platform.domain.error.LvErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.util.matcher.IpAddressMatcher;

import java.io.ByteArrayInputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Task 0309b: reads the sender certificate the front end (proxy) passed on. The header is taken only from a configured
 * proxy address; from any other address a request carrying it is refused (LV-AUT-011), so nobody can name a certificate
 * by sending the header themselves. LexaVault reads the certificate itself (fingerprint and dates); it takes no
 * fingerprint worked out by someone else. A header it cannot read is refused (LV-AUT-012), never ignored.
 */
public final class SenderCertificateReader {

    /** Address literals only, with an optional prefix length: a host name would make each check ask the DNS. */
    private static final Pattern ADDRESS = Pattern.compile("[0-9A-Fa-f:.]+(/\\d{1,3})?");

    private final List<IpAddressMatcher> proxies;
    private final String header;

    public SenderCertificateReader(Collection<String> trustedProxies, String header) {
        if (header == null || header.isBlank()) throw new IllegalArgumentException("client certificate header name is empty");
        this.header = header.trim();
        this.proxies = (trustedProxies == null ? List.<String>of() : List.copyOf(trustedProxies)).stream()
                .filter(Objects::nonNull).map(String::trim).filter(p -> !p.isEmpty())
                .map(SenderCertificateReader::matcher).toList();
    }

    private static IpAddressMatcher matcher(String entry) {
        if (!ADDRESS.matcher(entry).matches()) {
            throw new IllegalArgumentException("trusted proxy entry is not an address or range: " + entry);
        }
        return new IpAddressMatcher(entry);
    }

    public String header() {
        return header;
    }

    /** True when at least one proxy address is configured. */
    public boolean configured() {
        return !proxies.isEmpty();
    }

    /** The presented certificate, if the proxy passed one on. */
    public Optional<PresentedCertificate> read(HttpServletRequest request) {
        String value = request.getHeader(header);
        if (value == null || value.isBlank()) return Optional.empty();
        if (!fromProxy(request.getRemoteAddr())) {
            throw new AccessDeniedException(LvErrorCode.AUT_011,
                    "Client certificate header from an address that is not a trusted proxy");
        }
        try {
            // Percent escapes only: a '+' left as it is belongs to the base64 text, it is not a space.
            String pem = URLDecoder.decode(value.trim().replace("+", "%2B"), StandardCharsets.UTF_8);
            X509Certificate certificate = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII)));
            String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
            return Optional.of(new PresentedCertificate(sha256, certificate.getNotBefore().toInstant(),
                    certificate.getNotAfter().toInstant()));
        } catch (Exception unreadable) {
            throw new AccessDeniedException(LvErrorCode.AUT_012, "Client certificate passed on by the proxy is not readable");
        }
    }

    boolean fromProxy(String address) {
        if (address == null || address.isBlank()) return false;
        for (IpAddressMatcher proxy : proxies) {
            try {
                if (proxy.matches(address)) return true;
            } catch (IllegalArgumentException notAnAddress) {
                return false;
            }
        }
        return false;
    }
}
