package com.securedoc.platform.infrastructure.pdf;

import org.apache.pdfbox.io.RandomAccess;
import org.apache.pdfbox.io.RandomAccessReadView;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;

/**
 * A working file in the {@link WorkFolder} that PDFBox reads and writes at any position (a staged PDF, a scratch buffer),
 * kept encrypted on disk: AES-256 in CTR mode with a key that exists only in this object's memory, a new key per file.
 * CTR lets any byte be read or written without the bytes before it. A block's counter is the number of times its page
 * was written (high 8 bytes) and the block's number (low 8 bytes), so no two writes ever share a keystream, also when
 * the disk keeps old copies of a page (wear levelling, snapshots). One page of plain bytes is
 * held in memory at a time and is encrypted when it is written back, so a buffer that never outgrows one page never
 * touches the disk. After a crash the file can't be read by anyone, and the work folder's wipe at start removes it.
 *
 * <p>Known limit, accepted for an owner-only working file whose key never leaves memory: CTR has no integrity check
 * (whatever leaves the app is checked again before it is sent).
 *
 * <p>Not safe for use from several threads at once, as PDFBox's own buffers are not.
 */
public final class SealedRandomAccess implements RandomAccess {

    /** One page of plain bytes in memory; a multiple of the AES block (16 bytes). */
    static final int PAGE = 4096;
    private static final int BLOCK = 16;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String COMPONENT = "SEALED_RANDOM_ACCESS";

    private final String prefix;
    private final byte[] key = new byte[32];
    /** How many times each page was written to disk; a page's counters start from its count. */
    private long[] writes = new long[16];
    private final Cipher cipher;
    private final byte[] page = new byte[PAGE];
    private byte[] sealed;
    private Path path;
    private FileChannel channel;
    private long pageIndex = 0;
    private boolean dirty;
    private long length;
    private long position;
    private boolean closed;

    private SealedRandomAccess(String prefix) {
        this.prefix = prefix;
        RANDOM.nextBytes(key);
        try {
            cipher = Cipher.getInstance("AES/CTR/NoPadding");
        } catch (GeneralSecurityException e) {
            throw new UncheckedIOException(new IOException("AES is not available", e));
        }
    }

    /** A new, empty working file; nothing is written to disk until it outgrows one page. */
    public static SealedRandomAccess create(String prefix) {
        return new SealedRandomAccess(prefix);
    }

    /** A working file holding {@code content}, positioned at its start. */
    public static SealedRandomAccess of(InputStream content, String prefix) throws IOException {
        Objects.requireNonNull(content, "content");
        SealedRandomAccess file = create(prefix);
        try {
            byte[] buffer = new byte[PAGE];
            int n;
            while ((n = content.read(buffer)) > 0) file.write(buffer, 0, n);
            file.seek(0);
            return file;
        } catch (IOException | RuntimeException e) {
            file.close();
            throw e;
        }
    }

    @Override
    public int read() throws IOException {
        ensureOpen();
        if (position >= length) return -1;
        pageAt(position);
        int value = page[(int) (position % PAGE)] & 0xff;
        position++;
        return value;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        ensureOpen();
        Objects.checkFromIndexSize(off, len, b.length);
        if (len == 0) return 0;
        if (position >= length) return -1;
        int total = 0;
        while (len > 0 && position < length) {
            pageAt(position);
            int at = (int) (position % PAGE);
            int n = (int) Math.min(Math.min(len, PAGE - at), length - position);
            System.arraycopy(page, at, b, off, n);
            position += n;
            off += n;
            len -= n;
            total += n;
        }
        return total;
    }

    @Override
    public void write(int b) throws IOException {
        ensureOpen();
        pageAt(position);
        page[(int) (position % PAGE)] = (byte) b;
        dirty = true;
        position++;
        length = Math.max(length, position);
    }

    @Override
    public void write(byte[] b) throws IOException {
        write(b, 0, b.length);
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
        ensureOpen();
        Objects.checkFromIndexSize(off, len, b.length);
        while (len > 0) {
            pageAt(position);
            int at = (int) (position % PAGE);
            int n = Math.min(len, PAGE - at);
            System.arraycopy(b, off, page, at, n);
            dirty = true;
            position += n;
            off += n;
            len -= n;
            length = Math.max(length, position);
        }
    }

    @Override
    public void clear() throws IOException {
        ensureOpen();
        if (channel != null) channel.truncate(0);
        Arrays.fill(page, (byte) 0);
        pageIndex = 0;
        dirty = false;
        length = 0;
        position = 0;
    }

    @Override
    public long getPosition() throws IOException {
        ensureOpen();
        return position;
    }

    /** As PDFBox's own buffers: a position past the end is the end. */
    @Override
    public void seek(long newPosition) throws IOException {
        ensureOpen();
        if (newPosition < 0) throw new IOException("Invalid position " + newPosition);
        position = Math.min(newPosition, length);
    }

    @Override
    public long length() throws IOException {
        ensureOpen();
        return length;
    }

    @Override
    public boolean isClosed() {
        return closed;
    }

    @Override
    public boolean isEOF() throws IOException {
        ensureOpen();
        return position >= length;
    }

    @Override
    public RandomAccessReadView createView(long startPosition, long streamLength) throws IOException {
        ensureOpen();
        return new RandomAccessReadView(this, startPosition, streamLength);
    }

    /** Deletes the file and forgets the key and the page. Never throws; a failed delete is left to the sweep. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;
        Arrays.fill(key, (byte) 0);
        Arrays.fill(page, (byte) 0);
        if (sealed != null) Arrays.fill(sealed, (byte) 0);
        if (channel != null) {
            try {
                channel.close();
            } catch (IOException ignored) {
                // The delete below is what matters; a file still there is removed by the sweep.
            }
        }
        if (path != null) TempFileCleanup.deleteQuietly(path, COMPONENT);
    }

    /** Test seam: where the encrypted bytes are; null while nothing was written to disk. */
    Path path() {
        return path;
    }

    /** Makes the page holding {@code at} the one in memory, writing the current one back first when it changed. */
    private void pageAt(long at) throws IOException {
        long index = at / PAGE;
        if (index == pageIndex) return;
        writeBack();
        Arrays.fill(page, (byte) 0);
        pageIndex = index;
        long start = index * PAGE;
        int stored = (int) Math.max(0, Math.min(PAGE, length - start));
        if (stored == 0) return;
        ByteBuffer in = ByteBuffer.wrap(sealed(), 0, stored);
        while (in.hasRemaining()) {
            if (channel.read(in, start + in.position()) < 0) throw new IOException("The working file is shorter than written");
        }
        crypt(writes[slot(index)], start, sealed, stored, page);
    }

    private void writeBack() throws IOException {
        if (!dirty) return;
        long start = pageIndex * PAGE;
        int stored = (int) Math.min(PAGE, length - start);
        int slot = slot(pageIndex);
        writes[slot]++;
        crypt(writes[slot], start, page, stored, sealed());
        ByteBuffer out = ByteBuffer.wrap(sealed, 0, stored);
        FileChannel file = channel();
        while (out.hasRemaining()) file.write(out, start + out.position());
        dirty = false;
    }

    private FileChannel channel() throws IOException {
        if (channel == null) {
            path = WorkFolder.newFile(prefix, ".sealed");
            channel = FileChannel.open(path, StandardOpenOption.READ, StandardOpenOption.WRITE);
        }
        return channel;
    }

    private byte[] sealed() {
        if (sealed == null) sealed = new byte[PAGE];
        return sealed;
    }

    /** The place of page {@code index} in {@link #writes}, grown to hold it. */
    private int slot(long index) {
        int slot = Math.toIntExact(index);
        if (slot >= writes.length) writes = Arrays.copyOf(writes, Math.max(slot + 1, writes.length * 2));
        return slot;
    }

    /**
     * CTR from the counter of the block at {@code byteOffset} (a multiple of 16) in its page's {@code write}; encrypting
     * and decrypting are one.
     */
    private void crypt(long write, long byteOffset, byte[] in, int len, byte[] out) throws IOException {
        try {
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new IvParameterSpec(counterAt(write, byteOffset / BLOCK)));
            cipher.doFinal(in, 0, len, out, 0);
        } catch (GeneralSecurityException e) {
            throw new IOException("AES failed", e);
        }
    }

    /**
     * {@code write} in the high 8 bytes and {@code block} in the low 8, big-endian. The JDK's CTR counts on from it by
     * one per block; a page's 256 blocks never carry into the high 8 bytes (that would take 2^64 blocks).
     */
    static byte[] counterAt(long write, long block) {
        return ByteBuffer.allocate(BLOCK).putLong(write).putLong(block).array();
    }

    private void ensureOpen() throws IOException {
        if (closed) throw new IOException("The working file is closed");
    }
}
