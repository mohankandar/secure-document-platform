package com.securedoc.platform.infrastructure.delivery;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * A file written to a folder destination is read back from the disk and its SHA-256 compared with the checksum of the
 * redacted copy it was written from, before it is published under its final name. A copy without a SHA-256 is not
 * compared (the single-document path of the first release only); every case delivery carries one.
 */
public final class WrittenFileChecksum {

    private static final int BLOCK = 64 * 1024;

    private WrittenFileChecksum() {
    }

    /**
     * True when there is nothing to compare, or the file on disk has exactly the expected SHA-256. A checksum of another
     * algorithm can't be compared here and fails, as the document-store delivery refuses it.
     */
    public static boolean matches(Path written, String algorithm, String expected) throws IOException {
        if (expected == null || expected.isBlank()) return true;
        if (algorithm != null && !"SHA-256".equalsIgnoreCase(algorithm)) return false;
        return sha256(written).equals(expected.trim().toLowerCase(Locale.ROOT));
    }

    /** The file's SHA-256 in lower-case hex; a link is not followed. */
    public static String sha256(Path file) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Not a regular file");
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] block = new byte[BLOCK];
            for (int n; (n = in.read(block)) > 0; ) digest.update(block, 0, n);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
