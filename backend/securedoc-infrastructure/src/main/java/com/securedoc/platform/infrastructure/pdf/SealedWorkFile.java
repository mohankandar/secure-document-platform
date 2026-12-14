package com.securedoc.platform.infrastructure.pdf;

import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Task 0144 (REGISTER LV-002): a working copy in the {@link WorkFolder} that is written encrypted with a key that exists
 * only in this object's memory (AES-256 in CTR mode, a new key and counter start per file). It can be read back any
 * number of times while the object lives; after a crash the file on disk can't be read by anyone and the next sweep
 * removes it. For steps that need a plain file (PDFBox, Tesseract) see {@link PdfBoxTempFileSupport}.
 */
public final class SealedWorkFile implements AutoCloseable {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String COMPONENT = "SEALED_WORK_FILE";

    private final Path path;
    private final byte[] key;
    private final byte[] iv;
    private volatile boolean closed;

    private SealedWorkFile(Path path, byte[] key, byte[] iv) {
        this.path = path;
        this.key = key;
        this.iv = iv;
    }

    /** A new, empty sealed file in the work folder. */
    public static SealedWorkFile create(String prefix) throws IOException {
        return create(null, prefix);
    }

    /** As {@link #create(String)}, in {@code folder} (null: the work folder). */
    public static SealedWorkFile create(Path folder, String prefix) throws IOException {
        byte[] key = new byte[32];
        byte[] iv = new byte[16];
        RANDOM.nextBytes(key);
        RANDOM.nextBytes(iv);
        Path path = folder == null ? WorkFolder.newFile(prefix, ".sealed")
                : Files.createTempFile(Files.createDirectories(folder), prefix, ".sealed");
        return new SealedWorkFile(path, key, iv);
    }

    /** Writes the file (replacing what it held); the caller closes the stream. */
    public OutputStream openOutput() throws IOException {
        ensureOpen();
        return new CipherOutputStream(Files.newOutputStream(path), cipher(Cipher.ENCRYPT_MODE));
    }

    /** Copies {@code in} into the file and returns the number of plain bytes written. */
    public long write(InputStream in) throws IOException {
        try (OutputStream out = openOutput()) {
            return in.transferTo(out);
        }
    }

    public InputStream openInput() throws IOException {
        ensureOpen();
        return new CipherInputStream(Files.newInputStream(path), cipher(Cipher.DECRYPT_MODE));
    }

    /** Test seam: where the encrypted bytes are. */
    public Path path() {
        return path;
    }

    /** Deletes the file and forgets the key. Never throws; a failed delete is logged and left to the sweep. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        Arrays.fill(key, (byte) 0);
        TempFileCleanup.deleteQuietly(path, COMPONENT);
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("The working copy is closed");
    }

    private Cipher cipher(int mode) {
        try {
            Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
            cipher.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
            return cipher;
        } catch (GeneralSecurityException e) {
            throw new UncheckedIOException(new IOException("AES is not available", e));
        }
    }
}
