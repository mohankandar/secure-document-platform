package com.securedoc.platform.api.intake.external;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.api.exception.GlobalExceptionHandler;
import com.securedoc.platform.application.intake.external.ExternalIntakeService;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import com.securedoc.platform.api.testsupport.MultipartBody;
import com.securedoc.platform.api.upload.StreamedUpload;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Task 0063: where the PDF password may come from, how it is handed on, and that no answer repeats it. */
class PdfPasswordUploadTest {

    private static final String PASSWORD = "Quartz-Lantern-58\u00e9";

    private final ExternalIntakeService intake = mock(ExternalIntakeService.class);
    private final List<String> seen = new ArrayList<>();
    private final List<char[]> arrays = new ArrayList<>();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        RequestContextResolver context = mock(RequestContextResolver.class);
        when(context.resolveIntegrationPrincipal(any())).thenReturn(
                AuthenticatedPrincipal.of(ActorId.generate(), TenantId.generate(), "source", Set.of()));
        when(context.resolveCorrelationId(any())).thenReturn(CorrelationId.generate());
        when(intake.receivePushDocument(any(), any(), any(), any(), any(), any(), any(char[].class), any(), any()))
                .thenAnswer(call -> {
                    char[] password = call.getArgument(6);
                    seen.add(new String(password));
                    arrays.add(password);
                    throw new com.securedoc.platform.application.exception.ValidationException(
                            com.securedoc.platform.domain.error.LvErrorCode.INT_036, "The password does not open this PDF");
                });
        mvc = MockMvcBuilders.standaloneSetup(new ExternalIntakeController(intake, context))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(MultipartBody.resolver()).build();
    }

    @Test
    void thePartIsHandedOnOnceAndClearedAndTheAnswerDoesNotRepeatIt() throws Exception {
        MvcResult result = send(upload("", password(PASSWORD)), true, null);
        assertEquals(400, result.getResponse().getStatus());
        assertTrue(result.getResponse().getContentAsString().contains("LV-INT-036"));
        assertFalse(result.getResponse().getContentAsString(StandardCharsets.UTF_8).contains(PASSWORD));
        assertEquals(List.of(PASSWORD), seen);
        assertArrayEquals(new char[PASSWORD.length()], arrays.get(0), "cleared after use, also when refused");
    }

    @Test
    void theAddressAndPlainHttpAreRefused() throws Exception {
        for (String query : List.of("?password=" + "Quartz", "?x=1&PASSWORD=Quartz", "?pass%77ord=Quartz")) {
            assertRefused(send(upload(query), true, null));
        }
        assertRefused(send(upload("", password(PASSWORD)), false, null));
        assertRefused(send(upload("", password(PASSWORD)), false, "http"));
        assertTrue(seen.isEmpty());
        verify(intake, never()).receivePushDocument(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void httpsAtTheProxyCounts() throws Exception {
        send(upload("", password(PASSWORD)), false, "https");
        assertEquals(1, seen.size());
    }

    @Test
    void aPasswordNoPdfCanHaveIsRefusedWithoutReadingIt() throws Exception {
        MvcResult result = send(upload("", password("x".repeat(128))), true, null);
        assertTrue(result.getResponse().getContentAsString().contains("LV-INT-036"));
        assertTrue(seen.isEmpty());
        // R27-C2b: a part far longer than any password is not kept at all, and refused the same way.
        MvcResult longer = send(upload("", password("x".repeat(5000))), true, null);
        assertTrue(longer.getResponse().getContentAsString().contains("LV-INT-036"));
        assertTrue(seen.isEmpty());
    }

    @Test
    void withoutAPasswordTheUploadIsAsBefore() throws Exception {
        send(upload(""), false, null);
        verify(intake).receivePushDocument(any(), any(), any(), any(), any(), any(), any(), any());
        assertTrue(seen.isEmpty());
    }

    /**
     * R27-C2b: the servlet's own multipart reading is off, so it writes no part (a password neither) to a file; the
     * upload keeps the password part in memory only ({@link StreamedUpload#MAX_FIELD_BYTES}). Was: small parts stay in
     * memory by the servlet's threshold.
     */
    @Test
    void theServletWritesNoPartAndThePasswordIsKeptInMemoryOnly() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Object enabled = yaml.getObject().get("spring.servlet.multipart.enabled");
        assertNotNull(enabled);
        assertEquals("false", enabled.toString());
        assertTrue(StreamedUpload.MAX_FIELD_BYTES > PdfPasswordPart.MAX_BYTES);
    }

    private static MultipartBody.Part password(String value) {
        return MultipartBody.field("password", value.getBytes(StandardCharsets.UTF_8));
    }

    private static MockHttpServletRequestBuilder upload(String query, MultipartBody.Part... extra) {
        MultipartBody.Part[] parts = new MultipartBody.Part[extra.length + 1];
        parts[0] = MultipartBody.pdf();
        System.arraycopy(extra, 0, parts, 1, extra.length);
        return MultipartBody.post(java.net.URI.create("/api/v1/external-intakes/" + UUID.randomUUID() + "/documents/DOC-1"
                + query), parts);
    }

    private MvcResult send(MockHttpServletRequestBuilder upload, boolean secure, String forwardedProto) throws Exception {
        upload.header("Idempotency-Key", "k").header("X-Content-SHA256", "a".repeat(64));
        if (forwardedProto != null) upload.header("X-Forwarded-Proto", forwardedProto);
        upload.with(request -> {
            request.setSecure(secure);
            request.setRemoteAddr("10.1.2.3");
            return request;
        });
        return mvc.perform(upload).andReturn();
    }

    private static void assertRefused(MvcResult result) throws Exception {
        assertEquals(400, result.getResponse().getStatus());
        assertTrue(result.getResponse().getContentAsString().contains("LV-INT-037"), result.getResponse().getContentAsString());
        assertFalse(result.getResponse().getContentAsString().contains("Quartz"));
    }
}
