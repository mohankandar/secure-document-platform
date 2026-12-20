package com.securedoc.platform.api.protection;

import com.documentplatform.crypto.CryptoException;
import com.documentplatform.crypto.CustomerId;
import com.documentplatform.crypto.KeyService;
import com.documentplatform.crypto.envelope.RecordCipher;
import com.documentplatform.fields.FieldScope;
import com.documentplatform.fields.values.FieldValues;
import com.documentplatform.fields.values.FieldValuesError;
import com.documentplatform.fields.values.FieldValuesException;
import com.documentplatform.fields.values.RecordRef;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * After the customer's wrapping key is rotated, the data key of each case-field record with sensitive values is wrapped
 * again with the newest version. The sealed values are sealed under that data key, so they are not touched. The rewrap
 * itself is platform-core's ({@link FieldValues#rewrap}), which saves the record through its own store; LexaVault only
 * picks the records whose key is older, in batches by record id.
 *
 * <p>Resumable like {@link StoredFileRewrap}: only what is still old is taken. A record the app saved or erased while
 * the run read it is counted as changed meanwhile and left as the app wrote it. A record that can never be rewrapped is
 * counted and passed; a key service that can't be reached or refuses LexaVault stops the run.
 */
public class CaseFieldRewrap {
    private final JdbcTemplate jdbc;
    private final KeyService keys;
    private final CustomerId customer;
    private final FieldValues values;
    private final RecordCipher cipher;

    public CaseFieldRewrap(JdbcTemplate jdbc, KeyService keys, CustomerId customer, FieldValues values) {
        this.jdbc = Objects.requireNonNull(jdbc);
        this.keys = Objects.requireNonNull(keys);
        this.customer = Objects.requireNonNull(customer);
        this.values = Objects.requireNonNull(values);
        this.cipher = new RecordCipher(keys);
    }

    private record Row(UUID id, UUID entity, String product, String type, String recordId, String envelope) {
    }

    public StoredFileRewrap.Result run() {
        Map<TenantId, StoredFileRewrap.Counts> counts = new LinkedHashMap<>();
        try {
            int newest = keys.wrappingKey(customer).latest();
            UUID after = new UUID(0, 0);
            while (true) {
                List<Row> batch = withEnvelope(after);
                for (Row row : batch) {
                    if (cipher.keyVersion(row.envelope()) >= newest) continue;
                    counts.merge(TenantId.of(row.entity()), rewrap(row), StoredFileRewrap.Counts::plus);
                }
                if (batch.size() < StoredFileRewrap.BATCH) break;
                after = batch.get(batch.size() - 1).id();
            }
        } catch (CryptoException stopped) {
            return new StoredFileRewrap.Result(counts, stopped.code(), null);
        } catch (RuntimeException failed) {
            return new StoredFileRewrap.Result(counts, null, failed.getClass().getSimpleName());
        }
        return new StoredFileRewrap.Result(counts, null, null);
    }

    /** The oldest key version a case-field record still uses, or empty when none has sensitive values. */
    public OptionalInt oldestInUse() {
        OptionalInt oldest = OptionalInt.empty();
        UUID after = new UUID(0, 0);
        while (true) {
            List<Row> batch = withEnvelope(after);
            for (Row row : batch) {
                int version = cipher.keyVersion(row.envelope());
                if (oldest.isEmpty() || version < oldest.getAsInt()) oldest = OptionalInt.of(version);
            }
            if (batch.size() < StoredFileRewrap.BATCH) return oldest;
            after = batch.get(batch.size() - 1).id();
        }
    }

    private List<Row> withEnvelope(UUID after) {
        return jdbc.query("""
                select record_uuid, entity_uuid, product_code, record_type, record_id, envelope
                  from fld_record
                 where customer_id = ? and envelope is not null and record_uuid > ?
                 order by record_uuid limit ?""",
                (rs, n) -> new Row(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getString(6)),
                customer.value(), after, StoredFileRewrap.BATCH);
    }

    private StoredFileRewrap.Counts rewrap(Row row) {
        try {
            boolean done = values.rewrap(RecordRef.of(FieldScope.of(row.entity(), row.product()), row.type(), row.recordId()));
            // Not done: the record was rewrapped or changed by the app meanwhile, with the newest key.
            return done ? new StoredFileRewrap.Counts(1, 0, 0) : new StoredFileRewrap.Counts(0, 1, 0);
        } catch (FieldValuesException changed) {
            // The app saved or erased the record between the read and the save; its own write stands.
            if (changed.code() == FieldValuesError.VALUES_CHANGED_MEANWHILE
                    || changed.code() == FieldValuesError.VALUES_RECORD_UNKNOWN) {
                return new StoredFileRewrap.Counts(0, 1, 0);
            }
            throw changed;
        } catch (CryptoException refused) {
            if (StoredFileRewrap.thisRecordOnly(refused)) return new StoredFileRewrap.Counts(0, 0, 1);
            throw refused;
        }
    }
}
