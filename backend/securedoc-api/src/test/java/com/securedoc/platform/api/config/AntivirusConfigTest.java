package com.securedoc.platform.api.config;

import com.documentplatform.integration.scan.ClamdScanner;
import com.documentplatform.integration.scan.IcapScanner;
import com.documentplatform.outbound.AddressGuard;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

/** The antivirus setting: off unless set, and the app does not start with one it can't use. */
class AntivirusConfigTest {

    private final AddressGuard guard = new AddressGuard(true);

    @Test
    void offUnlessSet() {
        assertNull(AntivirusConfig.scanner(new MockEnvironment(), guard));
        assertNull(AntivirusConfig.scanner(new MockEnvironment().withProperty(AntivirusConfig.KIND, " OFF "), guard));
        assertEquals("off", AntivirusConfig.kind(new MockEnvironment()));
    }

    @Test
    void clamdAndIcapAreBuiltFromTheirAddress() {
        MockEnvironment clamd = new MockEnvironment().withProperty(AntivirusConfig.KIND, "clamd")
                .withProperty(AntivirusConfig.HOST, "antivirus.internal").withProperty(AntivirusConfig.PORT, "3310");
        assertInstanceOf(ClamdScanner.class, AntivirusConfig.scanner(clamd, guard));
        MockEnvironment icap = new MockEnvironment().withProperty(AntivirusConfig.KIND, "icap")
                .withProperty(AntivirusConfig.HOST, "antivirus.internal").withProperty(AntivirusConfig.PORT, "1344")
                .withProperty(AntivirusConfig.TIMEOUT, "20s");
        assertInstanceOf(IcapScanner.class, AntivirusConfig.scanner(icap, guard));
        assertEquals("icap", AntivirusConfig.kind(icap));
    }

    @Test
    void theAppDoesNotStartWithASettingItCannotUse() {
        assertThrows(IllegalStateException.class, () -> AntivirusConfig.scanner(
                new MockEnvironment().withProperty(AntivirusConfig.KIND, "clamav"), guard), "an unknown kind");
        assertThrows(IllegalStateException.class, () -> AntivirusConfig.scanner(
                new MockEnvironment().withProperty(AntivirusConfig.KIND, "clamd").withProperty(AntivirusConfig.PORT, "3310"),
                guard), "no host");
        assertThrows(IllegalStateException.class, () -> AntivirusConfig.scanner(
                new MockEnvironment().withProperty(AntivirusConfig.KIND, "clamd").withProperty(AntivirusConfig.HOST, "av"),
                guard), "no port");
        assertThrows(IllegalStateException.class, () -> AntivirusConfig.scanner(
                new MockEnvironment().withProperty(AntivirusConfig.KIND, "icap").withProperty(AntivirusConfig.HOST, "av")
                        .withProperty(AntivirusConfig.PORT, "70000"), guard), "a port out of range");
        assertThrows(IllegalStateException.class, () -> AntivirusConfig.scanner(
                new MockEnvironment().withProperty(AntivirusConfig.KIND, "clamd").withProperty(AntivirusConfig.HOST, "av")
                        .withProperty(AntivirusConfig.PORT, "3310").withProperty(AntivirusConfig.TIMEOUT, "0s"), guard),
                "no time to answer");
    }
}
