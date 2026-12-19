package com.securedoc.platform.api.config;

import com.securedoc.platform.domain.document.CaseLimits;
import com.securedoc.platform.domain.document.FileSizeLimit;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.util.unit.DataSize;

/**
 * The installation's file size limit ({@value #SETTING}, default 250MB, at most 2GB), the same for every way a case is
 * filled. The app does not start with a value it can't read, one outside that range, or an upload setting that says
 * otherwise: a file must never be refused by one limit and taken by another.
 */
@Configuration
public class FileSizeLimitConfig {

    public static final String SETTING = "securedoc.intake.max-file-size";
    /** The upload setting the streamed upload used to read; it follows {@link #SETTING} and may not differ from it. */
    static final String UPLOAD_SETTING = "spring.servlet.multipart.max-file-size";
    /** Room in one upload for its other parts (a password, the part headers) beside the file. */
    static final long OTHER_PARTS_BYTES = 1024L * 1024L;

    @Bean
    public FileSizeLimit fileSizeLimit(Environment environment) {
        FileSizeLimit limit = parse(environment.getProperty(SETTING));
        String upload = environment.getProperty(UPLOAD_SETTING);
        if (upload != null && size(upload, UPLOAD_SETTING) != limit.bytes()) {
            throw new IllegalStateException(UPLOAD_SETTING + " (" + upload.strip() + ") differs from " + SETTING + " ("
                    + limit.shown() + "): set only " + SETTING);
        }
        return limit;
    }

    /** The setting's value as a limit; none set is the default. */
    public static FileSizeLimit parse(String value) {
        if (value == null || value.isBlank()) return FileSizeLimit.DEFAULT;
        long bytes = size(value, SETTING);
        if (bytes < 1 || bytes > CaseLimits.MAX_BYTES_PER_FILE) {
            throw new IllegalStateException(SETTING + " must be between 1 byte and 2GB, not " + value.strip());
        }
        return new FileSizeLimit(bytes);
    }

    /** The largest upload request: the file and its other parts. */
    public static long requestBytes(FileSizeLimit limit) {
        return limit.bytes() + OTHER_PARTS_BYTES;
    }

    private static long size(String value, String setting) {
        try {
            return DataSize.parse(value.strip()).toBytes();
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(setting + " is not a size (such as 250MB or 2GB): " + value.strip());
        }
    }
}
