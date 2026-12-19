package com.securedoc.platform.api.testsupport;

import com.securedoc.platform.api.upload.StreamedUpload;
import com.securedoc.platform.api.upload.StreamedUploadArgumentResolver;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.util.unit.DataSize;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * R27-C2b: a real multipart body for tests. Servlet multipart is off and uploads are read from the request body
 * ({@link StreamedUpload}), so a test sends the bytes a browser or client would send.
 */
public final class MultipartBody {
    public static final String BOUNDARY = "lexavault-test-boundary-7f3a";

    /** A part: a file when {@code fileName} is not null, else a field. */
    public record Part(String name, String fileName, String contentType, byte[] content) {
    }

    private MultipartBody() {
    }

    public static Part file(String fileName, String contentType, byte[] content) {
        return new Part(StreamedUpload.FILE, fileName, contentType, content);
    }

    public static Part pdf() {
        return file("x.pdf", "application/pdf", new byte[]{'%', 'P', 'D', 'F'});
    }

    public static Part field(String name, byte[] value) {
        return new Part(name, null, null, value);
    }

    public static String contentType() {
        return "multipart/form-data; boundary=" + BOUNDARY;
    }

    public static byte[] body(Part... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (Part part : parts) {
            StringBuilder head = new StringBuilder("--").append(BOUNDARY).append("\r\n")
                    .append("Content-Disposition: form-data; name=\"").append(part.name()).append('"');
            if (part.fileName() != null) head.append("; filename=\"").append(part.fileName()).append('"');
            head.append("\r\n");
            if (part.contentType() != null) head.append("Content-Type: ").append(part.contentType()).append("\r\n");
            head.append("\r\n");
            out.writeBytes(head.toString().getBytes(StandardCharsets.UTF_8));
            out.writeBytes(part.content());
            out.writeBytes("\r\n".getBytes(StandardCharsets.US_ASCII));
        }
        out.writeBytes(("--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        return out.toByteArray();
    }

    public static MockHttpServletRequestBuilder post(String url, Part... parts) {
        return MockMvcRequestBuilders.post(url).contentType(contentType()).content(body(parts));
    }

    public static MockHttpServletRequestBuilder post(URI url, Part... parts) {
        return MockMvcRequestBuilders.post(url).contentType(contentType()).content(body(parts));
    }

    /** A request holding {@code parts}, for a controller called directly. */
    public static MockHttpServletRequest request(Part... parts) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/");
        request.setContentType(contentType());
        request.setContent(body(parts));
        return request;
    }

    /** The upload as the app reads it, for a controller called directly. */
    public static StreamedUpload upload(Part... parts) throws Exception {
        var limit = com.securedoc.platform.domain.document.FileSizeLimit.DEFAULT;
        return StreamedUpload.read(request(parts), limit.bytes(),
                com.securedoc.platform.api.config.FileSizeLimitConfig.requestBytes(limit), Set.of(StreamedUpload.PASSWORD));
    }

    /** The resolver the app registers, with the app's default limits, for a standalone MockMvc. */
    public static StreamedUploadArgumentResolver resolver() {
        var limit = com.securedoc.platform.domain.document.FileSizeLimit.DEFAULT;
        return new StreamedUploadArgumentResolver(DataSize.ofBytes(limit.bytes()),
                DataSize.ofBytes(com.securedoc.platform.api.config.FileSizeLimitConfig.requestBytes(limit)));
    }
}
