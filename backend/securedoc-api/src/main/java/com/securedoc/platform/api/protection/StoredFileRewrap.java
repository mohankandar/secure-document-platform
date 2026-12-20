package com.securedoc.platform.api.protection;

import com.documentplatform.crypto.CryptoError;
import com.documentplatform.crypto.CryptoException;
import com.documentplatform.crypto.CustomerId;
import com.documentplatform.crypto.KeyService;
import com.documentplatform.crypto.envelope.EnvelopeInfo;
import com.documentplatform.crypto.envelope.StreamCipher;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/**
 * After the customer's wrapping key is rotated, each stored file's data key is wrapped again with the newest version, so
 * that the older versions can be switched off. Only the wrapped key and its version change; the file's bytes are never
 * read or written.
 *
 * <p>Safe while the app runs: each record is changed only if its wrapped key is still the one read, so a record the app
 * changed meanwhile is left as it is and counted. Resumable: a record is taken only while its key version is below the
 * newest, so a run that stopped is simply run again. Read in batches by key. Counts only; never a key or a file name.
 *
 * <p>A record that can never be rewrapped (its key version switched off, its wrapped key not valid, another customer or
 * key service) is counted and passed. A key service that can't be reached or refuses LexaVault stops the run: every
 * other record would fail the same way.
 */
public class StoredFileRewrap {
    static final int BATCH = 500;
    private static final Set<CryptoError> THIS_RECORD_ONLY = EnumSet.of(CryptoError.CRYPTO_KEY_DISABLED,
            CryptoError.CRYPTO_CIPHERTEXT_INVALID, CryptoError.CRYPTO_WRONG_CUSTOMER,
            CryptoError.CRYPTO_KEY_SERVICE_MISMATCH, CryptoError.CRYPTO_FORMAT_UNKNOWN);

    private final JdbcTemplate jdbc;
    private final KeyService keys;
    private final StreamCipher cipher;

    public StoredFileRewrap(JdbcTemplate jdbc, KeyService keys, StreamCipher cipher) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.keys = Objects.requireNonNull(keys);
        this.cipher = Objects.requireNonNull(cipher);
    }

    /** Per entity: records rewrapped, changed meanwhile (left as they are), not rewrapped (counted and passed). */
    public record Counts(int rewrapped, int changedMeanwhile, int notRewrapped) {
        static final Counts NONE = new Counts(0, 0, 0);

        Counts plus(Counts other) {
            return new Counts(rewrapped + other.rewrapped, changedMeanwhile + other.changedMeanwhile,
                    notRewrapped + other.notRewrapped);
        }
    }

    /**
     * The counts so far; whether the key service stopped the run before every record was taken; and, when anything else
     * ended it, the kind of failure (never its message: it can hold database or key service details). The counts are
     * kept in both cases, so what was done is still recorded.
     */
    public record Result(Map<TenantId, Counts> perEntity, CryptoError stoppedBy, String failedWith) {
        public Counts total() {
            return perEntity.values().stream().reduce(Counts.NONE, Counts::plus);
        }
    }

    private record Row(String provider, String key, UUID tenant, EnvelopeInfo envelope) {
    }

    public Result run() {
        Map<TenantId, Counts> counts = new LinkedHashMap<>();
        try {
            for (UUID customerId : jdbc.queryForList("select distinct customer_id from stored_files"
                    + " where protection = 'ENCRYPTED' order by customer_id", UUID.class)) {
                CustomerId customer = CustomerId.of(customerId);
                int newest = keys.wrappingKey(customer).latest();
                String afterProvider = "";
                String afterKey = "";
                while (true) {
                    List<Row> batch = older(customerId, newest, afterProvider, afterKey);
                    for (Row row : batch) {
                        counts.merge(TenantId.of(row.tenant()), rewrap(customer, row), Counts::plus);
                    }
                    if (batch.size() < BATCH) break;
                    afterProvider = batch.get(batch.size() - 1).provider();
                    afterKey = batch.get(batch.size() - 1).key();
                }
            }
        } catch (CryptoException stopped) {
            return new Result(counts, stopped.code(), null);
        } catch (RuntimeException failed) {
            return new Result(counts, null, failed.getClass().getSimpleName());
        }
        return new Result(counts, null, null);
    }

    /** A refusal about this record only (it is counted and passed); any other stops the run. */
    static boolean thisRecordOnly(CryptoException refused) {
        return THIS_RECORD_ONLY.contains(refused.code());
    }

    /** The oldest key version a stored file still uses, or empty when no stored file is encrypted. */
    public OptionalInt oldestInUse() {
        Integer oldest = jdbc.queryForObject("select min(key_version) from stored_files where protection = 'ENCRYPTED'",
                Integer.class);
        return oldest == null ? OptionalInt.empty() : OptionalInt.of(oldest);
    }

    private List<Row> older(UUID customer, int newest, String afterProvider, String afterKey) {
        return jdbc.query("""
                select storage_provider, storage_key, tenant_id, crypto_format, crypto_version, key_service, wrapped_key,
                       key_version, encrypted_bytes, ciphertext_sha256
                  from stored_files
                 where protection = 'ENCRYPTED' and customer_id = ? and key_version < ?
                   and (storage_provider, storage_key) > (?, ?)
                 order by storage_provider, storage_key limit ?""",
                (rs, n) -> new Row(rs.getString(1), rs.getString(2), rs.getObject(3, UUID.class),
                        new EnvelopeInfo(rs.getString(4), rs.getInt(5), rs.getString(6), CustomerId.of(customer),
                                rs.getString(7), rs.getInt(8), rs.getLong(9), rs.getString(10))),
                customer, newest, afterProvider, afterKey, BATCH);
    }

    private Counts rewrap(CustomerId customer, Row row) {
        EnvelopeInfo next;
        try {
            next = cipher.rewrap(customer, row.envelope());
        } catch (CryptoException refused) {
            if (thisRecordOnly(refused)) return new Counts(0, 0, 1);
            throw refused;
        }
        int changed = jdbc.update("""
                update stored_files set wrapped_key = ?, key_version = ?
                 where storage_provider = ? and storage_key = ? and wrapped_key = ?""",
                next.wrappedKey(), next.keyVersion(), row.provider(), row.key(), row.envelope().wrappedKey());
        return changed == 1 ? new Counts(1, 0, 0) : new Counts(0, 1, 0);
    }
}
