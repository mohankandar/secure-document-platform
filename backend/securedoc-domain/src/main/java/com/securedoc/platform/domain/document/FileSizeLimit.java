package com.securedoc.platform.domain.document;

/**
 * The largest file intake takes, set once for the installation and the same for every way a case is filled (manual
 * upload, push, polling, scanner, watched folder). The default is {@link CaseLimits#DEFAULT_BYTES_PER_FILE}; IT may set
 * it up to {@link CaseLimits#MAX_BYTES_PER_FILE}. A source's own limit may be lower, never higher. A larger file is
 * refused as LV-INT-004 before it is read.
 */
public record FileSizeLimit(long bytes) {

    /** The limit when the installation sets none. */
    public static final FileSizeLimit DEFAULT = new FileSizeLimit(CaseLimits.DEFAULT_BYTES_PER_FILE);

    private static final long MB = 1024L * 1024L;

    public FileSizeLimit {
        if (bytes < 1 || bytes > CaseLimits.MAX_BYTES_PER_FILE) {
            throw new IllegalArgumentException("The file size limit must be between 1 byte and "
                    + shown(CaseLimits.MAX_BYTES_PER_FILE));
        }
    }

    /** The limit for a source with its own setting: the lower of the two. */
    public long forSource(long sourceBytes) {
        return Math.min(bytes, sourceBytes);
    }

    /** Whether a file of this many bytes is above the limit. */
    public boolean refuses(long fileBytes) {
        return fileBytes > bytes;
    }

    /** The limit as a person reads it: "250 MB", "2 GB", or the bytes when not a whole number of MB. */
    public String shown() {
        return shown(bytes);
    }

    private static String shown(long bytes) {
        if (bytes % (1024 * MB) == 0) return bytes / (1024 * MB) + " GB";
        if (bytes % MB == 0) return bytes / MB + " MB";
        return bytes + " bytes";
    }
}
