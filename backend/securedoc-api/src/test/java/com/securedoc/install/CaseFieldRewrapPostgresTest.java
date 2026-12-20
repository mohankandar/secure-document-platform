package com.securedoc.install;

import com.documentplatform.crypto.CustomerId;
import com.documentplatform.crypto.envelope.RecordCipher;
import com.documentplatform.crypto.testkit.InMemoryKeyService;
import com.documentplatform.fields.FieldDefinitions;
import com.documentplatform.fields.FieldScope;
import com.documentplatform.fields.FieldSpec;
import com.documentplatform.fields.FieldType;
import com.documentplatform.fields.FieldValue;
import com.documentplatform.fields.jdbc.PostgresFieldStore;
import com.documentplatform.fields.jdbc.PostgresValueStore;
import com.documentplatform.fields.values.FieldValues;
import com.documentplatform.fields.values.RecordRef;
import com.securedoc.platform.api.protection.CaseFieldRewrap;
import com.securedoc.platform.api.protection.StoredFileRewrap;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.OutputStream;
import java.io.PrintStream;
import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Case-field records' data keys wrapped again with the newest key version, through platform-core's own rewrap. */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class CaseFieldRewrapPostgresTest {
    private static final String RUNTIME_USER = "lv_rf_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static ThrowawayDatabase db;
    private static DriverManagerDataSource app;

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("rewrapfields");
        db.onServer("create role " + RUNTIME_USER + " login password '" + PASSWORD + "'");
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX)));
        app = new DriverManagerDataSource(db.url, RUNTIME_USER, PASSWORD);
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
        }
    }

    @Test
    void aSensitiveRecordsKeyIsRewrappedOnceAndItsValueStillOpens() {
        InMemoryKeyService keys = new InMemoryKeyService();
        CustomerId customer = CustomerId.of(UUID.randomUUID());
        keys.createKeys(customer);
        JdbcTemplate jdbc = new JdbcTemplate(app);
        TenantId tenant = TenantId.generate();
        jdbc.update("insert into tenants (id, name, slug, status, created_at, updated_at) values (?, 'Rewrap fields', ?,"
                + " 'ACTIVE', now(), now())", tenant.value(), "t-" + tenant.value());
        PostgresFieldStore fieldStore = new PostgresFieldStore(app);
        PostgresValueStore valueStore = new PostgresValueStore(app);
        FieldScope scope = FieldScope.of(tenant.value(), "LEXAVAULT");
        FieldDefinitions definitions = new FieldDefinitions(fieldStore, valueStore);
        definitions.create(scope, FieldSpec.builder("contract_number", "Contract", FieldType.TEXT).required(true)
                .primary(true).build(), "test");
        definitions.create(scope, FieldSpec.builder("borrower_name", "Borrower name", FieldType.TEXT).sensitive(true)
                .build(), "test");
        FieldValues values = new FieldValues(customer, fieldStore, valueStore, keys, Clock.systemUTC());
        RecordRef record = RecordRef.of(scope, "business-record", UUID.randomUUID().toString());
        values.claim(record, Map.of("contract_number", List.of(FieldValue.text("C-1")),
                "borrower_name", List.of(FieldValue.text("Synthetic Name"))));
        keys.rotate(customer);

        CaseFieldRewrap rewrap = new CaseFieldRewrap(jdbc, keys, customer, values);
        assertEquals(1, rewrap.oldestInUse().getAsInt());
        StoredFileRewrap.Result first = rewrap.run();

        assertNull(first.stoppedBy());
        assertEquals(new StoredFileRewrap.Counts(1, 0, 0), first.perEntity().get(tenant));
        String envelope = jdbc.queryForObject("select envelope from fld_record where record_id = ?", String.class,
                record.recordId());
        assertEquals(2, new RecordCipher(keys).keyVersion(envelope));
        assertEquals(2, rewrap.oldestInUse().getAsInt());
        assertEquals(FieldValue.text("Synthetic Name"), values.readSensitive(record).values("borrower_name").get(0).display(),
                "the value opens with the new key");
        assertEquals(0, rewrap.run().total().rewrapped(), "a second run finds nothing old");
    }
}
