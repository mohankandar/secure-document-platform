package com.securedoc.platform.api.intake.sender;

import com.documentplatform.integration.testkit.TestCertificates;
import com.securedoc.platform.application.exception.AccessDeniedException;
import com.securedoc.platform.application.integration.PresentedCertificate;
import com.securedoc.platform.domain.error.LvErrorCode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0309b: the certificate header is taken only from the proxy, and LexaVault reads the certificate itself. */
class SenderCertificateReaderTest {

    @TempDir
    static Path dir;
    static TestCertificates.Credential sender;

    @BeforeAll
    static void certificates() throws Exception {
        sender = TestCertificates.credential(dir, "sender", -1, 60);
    }

    /** As the proxy sends it: every byte outside the unreserved set percent-escaped. */
    static String escaped(String pem) {
        return URLEncoder.encode(pem, StandardCharsets.UTF_8).replace("+", "%20");
    }

    static MockHttpServletRequest from(String address, String header) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/external-intakes");
        request.setServletPath("/api/v1/external-intakes");
        request.setRemoteAddr(address);
        if (header != null) request.addHeader("X-Client-Cert", header);
        return request;
    }

    static String sha256(byte[] der) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(der));
    }

    final SenderCertificateReader reader = new SenderCertificateReader(List.of("10.0.0.0/24", " 127.0.0.1 ", "::1"),
            "X-Client-Cert");

    @Test
    void fromTheProxyTheCertificateIsReadByLexaVaultItself() throws Exception {
        PresentedCertificate read = reader.read(from("10.0.0.7", escaped(sender.pem()))).orElseThrow();
        assertEquals(sha256(sender.certificate().getEncoded()), read.sha256());
        assertEquals(sender.certificate().getNotAfter().toInstant(), read.notAfter());
        assertEquals(sender.certificate().getNotBefore().toInstant(), read.notBefore());
        assertTrue(reader.read(from("::1", escaped(sender.pem()))).isPresent());
    }

    @Test
    void aPlusLeftUnescapedStaysPartOfTheBase64() throws Exception {
        String keepPlus = URLEncoder.encode(sender.pem(), StandardCharsets.UTF_8).replace("+", "%20").replace("%2B", "+");
        assertEquals(sha256(sender.certificate().getEncoded()),
                reader.read(from("127.0.0.1", keepPlus)).orElseThrow().sha256());
    }

    @Test
    void theHeaderFromAnyOtherAddressIsRefused() {
        AccessDeniedException refused = assertThrows(AccessDeniedException.class,
                () -> reader.read(from("10.0.1.7", escaped(sender.pem()))));
        assertEquals(LvErrorCode.AUT_011, refused.lvCode());
    }

    @Test
    void withNoProxyConfiguredTheHeaderIsNeverReadAndARequestCarryingItIsRefused() {
        SenderCertificateReader none = new SenderCertificateReader(List.of(), "X-Client-Cert");
        assertFalse(none.configured());
        assertEquals(LvErrorCode.AUT_011, assertThrows(AccessDeniedException.class,
                () -> none.read(from("127.0.0.1", escaped(sender.pem())))).lvCode());
        assertEquals(Optional.empty(), none.read(from("127.0.0.1", null)));
    }

    @Test
    void noHeaderMeansNoCertificate() {
        assertEquals(Optional.empty(), reader.read(from("10.0.0.7", null)));
        assertEquals(Optional.empty(), reader.read(from("203.0.113.9", "  ")));
    }

    @Test
    void aHeaderThatIsNotACertificateIsRefusedNotIgnored() {
        assertEquals(LvErrorCode.AUT_012, assertThrows(AccessDeniedException.class,
                () -> reader.read(from("10.0.0.7", "not-a-certificate"))).lvCode());
    }

    @Test
    void aProxyEntryThatIsNotAnAddressStopsTheStart() {
        assertThrows(IllegalArgumentException.class,
                () -> new SenderCertificateReader(List.of("proxy.example.internal"), "X-Client-Cert"));
        assertThrows(IllegalArgumentException.class, () -> new SenderCertificateReader(List.of(), " "));
    }
}
