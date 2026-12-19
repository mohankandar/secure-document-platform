package com.securedoc.platform.api.upload;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.fileupload2.core.FileItemInput;
import org.apache.commons.fileupload2.core.FileItemInputIterator;
import org.apache.commons.fileupload2.core.FileUploadSizeException;
import org.apache.commons.fileupload2.core.DiskFileItem;
import org.apache.commons.fileupload2.core.DiskFileItemFactory;
import org.apache.commons.fileupload2.jakarta.servlet6.JakartaServletFileUpload;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * R27-C2b: a multipart upload read part by part as it arrives, with the servlet's own multipart reading off
 * ({@code spring.servlet.multipart.enabled=false}). The {@code file} part goes straight into an encrypted work file
 * ({@link MultipartUploadContent}); nothing of an upload is ever written to a plain file. Of the other parts only those
 * asked for are kept, in memory and at most {@link #MAX_FIELD_BYTES} of each; the rest are skipped unread.
 *
 * <p>Refusals are the ones the servlet's reading gave, so clients see the same answers: not a multipart body
 * ({@link MultipartException}), larger than a limit ({@link MaxUploadSizeExceededException}), no {@code file} part
 * ({@link MissingServletRequestPartException}). A second {@code file} part, or more than {@link #MAX_PARTS} parts, is
 * refused as unreadable (fail closed: which file was meant is not clear). The caller closes it, which deletes the copy
 * and wipes the kept fields.
 */
public final class StreamedUpload implements AutoCloseable {

    public static final String FILE = "file";
    /** The PDF password part (task 0063), the one field an upload keeps. */
    public static final String PASSWORD = "password";
    /** The most bytes kept of a field asked for (a PDF password is at most 127 bytes); a longer one is never kept. */
    public static final int MAX_FIELD_BYTES = 128;
    /** The most parts read: an upload is one file and a few fields. */
    static final int MAX_PARTS = 16;

    private final MultipartUploadContent content;
    private final String fileName;
    private final String contentType;
    private final Map<String, byte[]> fields;
    private final Set<String> tooLong;

    private StreamedUpload(MultipartUploadContent content, String fileName, String contentType, Map<String, byte[]> fields,
                           Set<String> tooLong) {
        this.content = content;
        this.fileName = fileName;
        this.contentType = contentType;
        this.fields = fields;
        this.tooLong = tooLong;
    }

    /**
     * Reads the whole upload.
     *
     * @param maxFileBytes    the most bytes of the file part
     * @param maxRequestBytes the most bytes of the whole body
     * @param fieldsWanted    the names of the other parts to keep (in memory, at most {@link #MAX_FIELD_BYTES} each)
     */
    public static StreamedUpload read(HttpServletRequest request, long maxFileBytes, long maxRequestBytes,
                                      Set<String> fieldsWanted) throws MissingServletRequestPartException {
        if (!JakartaServletFileUpload.isMultipartContent(request)) {
            throw new MultipartException("The body is not a multipart upload");
        }
        JakartaServletFileUpload<DiskFileItem, DiskFileItemFactory> upload = new JakartaServletFileUpload<>();
        upload.setMaxFileSize(maxFileBytes);
        upload.setMaxSize(maxRequestBytes);
        upload.setHeaderCharset(StandardCharsets.UTF_8);
        MultipartUploadContent content = null;
        String fileName = null;
        String contentType = null;
        Map<String, byte[]> fields = new HashMap<>();
        Set<String> tooLong = new java.util.HashSet<>();
        try {
            FileItemInputIterator parts = upload.getItemIterator(request);
            int count = 0;
            while (parts.hasNext()) {
                FileItemInput part = parts.next();
                if (++count > MAX_PARTS) throw new MultipartException("Too many parts");
                String name = part.getFieldName();
                if (FILE.equals(name) && !part.isFormField()) {
                    if (content != null) throw new MultipartException("More than one file part");
                    try (InputStream in = part.getInputStream()) {
                        content = MultipartUploadContent.from(in);
                    }
                    fileName = part.getName();
                    contentType = part.getContentType();
                } else if (name != null && fieldsWanted.contains(name)) {
                    // As for the file: when a field comes twice, which one was meant is not clear (A's look note 1).
                    if (fields.containsKey(name) || tooLong.contains(name)) {
                        throw new MultipartException("More than one part of a field");
                    }
                    try (InputStream in = part.getInputStream()) {
                        byte[] bytes = in.readNBytes(MAX_FIELD_BYTES + 1);
                        if (bytes.length > MAX_FIELD_BYTES) {
                            Arrays.fill(bytes, (byte) 0);
                            tooLong.add(name);
                        } else {
                            fields.put(name, bytes);
                        }
                    }
                }
                // Any other part is skipped unread when the next one is asked for.
            }
        } catch (IOException | RuntimeException e) {
            if (content != null) content.close();
            fields.values().forEach(b -> Arrays.fill(b, (byte) 0));
            FileUploadSizeException tooLarge = sizeLimit(e);
            if (tooLarge != null) throw new MaxUploadSizeExceededException(tooLarge.getPermitted());
            if (e instanceof RuntimeException runtime && !(e instanceof java.io.UncheckedIOException)) throw runtime;
            // The cause is left out: it could repeat what was sent.
            throw new MultipartException("The upload could not be read");
        }
        if (content == null) {
            fields.values().forEach(b -> Arrays.fill(b, (byte) 0));
            throw new MissingServletRequestPartException(FILE);
        }
        return new StreamedUpload(content, fileName, contentType, fields, tooLong);
    }

    private static FileUploadSizeException sizeLimit(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof FileUploadSizeException limit) return limit;
        }
        return null;
    }

    /** The file as sent, in its encrypted working copy. */
    public MultipartUploadContent content() {
        return content;
    }

    /** The file name the client gave, or null. */
    public String fileName() {
        return fileName;
    }

    /** The file part's content type as sent, or null. */
    public String contentType() {
        return contentType;
    }

    /** A field asked for, as sent (the caller wipes it after use); null when it was not sent. */
    public byte[] field(String name) {
        return fields.get(name);
    }

    /** Whether a field asked for was longer than {@link #MAX_FIELD_BYTES} (then it was not kept). */
    public boolean fieldTooLong(String name) {
        return tooLong.contains(name);
    }

    /** Deletes the copy and wipes the fields kept. */
    @Override
    public void close() {
        fields.values().forEach(b -> Arrays.fill(b, (byte) 0));
        content.close();
    }
}
