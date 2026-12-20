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
import com.documentplatform.fields.values.StoredRecord;
import com.documentplatform.fields.values.ValueStore;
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
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
        FieldScope scope = entityWithFields(jdbc, tenant);
        PostgresFieldStore fieldStore = new PostgresFieldStore(app);
        PostgresValueStore valueStore = new PostgresValueStore(app);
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

    /**
     * A record the app saves while the run is rewrapping it keeps the app's write: it is counted as changed meanwhile, the
     * run goes on to the next record, and the audit counts still come out.
     */
    @Test
    void aRecordTheAppSavesMeanwhileIsCountedAndTheRunGoesOn() {
        InMemoryKeyService keys = new InMemoryKeyService();
        CustomerId customer = CustomerId.of(UUID.randomUUID());
        keys.createKeys(customer);
        JdbcTemplate jdbc = new JdbcTemplate(app);
        TenantId tenant = TenantId.generate();
        FieldScope scope = entityWithFields(jdbc, tenant);
        PostgresFieldStore fieldStore = new PostgresFieldStore(app);
        PostgresValueStore valueStore = new PostgresValueStore(app);
        FieldValues appValues = new FieldValues(customer, fieldStore, valueStore, keys, Clock.systemUTC());
        RecordRef first = RecordRef.of(scope, "business-record", UUID.randomUUID().toString());
        RecordRef second = RecordRef.of(scope, "business-record", UUID.randomUUID().toString());
        appValues.claim(first, Map.of("contract_number", List.of(FieldValue.text("C-1")),
                "borrower_name", List.of(FieldValue.text("Synthetic One"))));
        appValues.claim(second, Map.of("contract_number", List.of(FieldValue.text("C-2")),
                "borrower_name", List.of(FieldValue.text("Synthetic Two"))));
        keys.rotate(customer);

        AtomicBoolean appWrote = new AtomicBoolean();
        ValueStore appSavesFirst = (ValueStore) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {ValueStore.class}, (proxy, method, args) -> {
                    if (method.getName().equals("replace") && appWrote.compareAndSet(false, true)) {
                        appValues.update(((StoredRecord) args[0]).ref(),
                                Map.of("borrower_name", List.of(FieldValue.text("Synthetic Changed"))));
                    }
                    try {
                        return method.invoke(valueStore, args);
                    } catch (InvocationTargetException thrown) {
                        throw thrown.getCause();
                    }
                });
        CaseFieldRewrap rewrap = new CaseFieldRewrap(jdbc, keys, customer,
                new FieldValues(customer, fieldStore, appSavesFirst, keys, Clock.systemUTC()));

        StoredFileRewrap.Result result = rewrap.run();

        assertNull(result.stoppedBy());
        assertNull(result.failedWith());
        assertEquals(new StoredFileRewrap.Counts(1, 1, 0), result.perEntity().get(tenant));
        assertEquals(1, rewrap.oldestInUse().getAsInt(), "the app's save keeps the record's data key, still on the old version");
        assertEquals(new StoredFileRewrap.Counts(1, 0, 0), rewrap.run().perEntity().get(tenant), "the next run takes it");
        assertEquals(2, rewrap.oldestInUse().getAsInt());
    }

    /** Any other failure ends the run, and what was already rewrapped is still counted, so it is recorded. */
    @Test
    void anUnexpectedFailureKeepsTheCountsOfWhatWasDone() {
        InMemoryKeyService keys = new InMemoryKeyService();
        CustomerId customer = CustomerId.of(UUID.randomUUID());
        keys.createKeys(customer);
        JdbcTemplate jdbc = new JdbcTemplate(app);
        TenantId tenant = TenantId.generate();
        FieldScope scope = entityWithFields(jdbc, tenant);
        PostgresFieldStore fieldStore = new PostgresFieldStore(app);
        PostgresValueStore valueStore = new PostgresValueStore(app);
        FieldValues appValues = new FieldValues(customer, fieldStore, valueStore, keys, Clock.systemUTC());
        for (int i = 1; i <= 2; i++) {
            appValues.claim(RecordRef.of(scope, "business-record", UUID.randomUUID().toString()),
                    Map.of("contract_number", List.of(FieldValue.text("C-" + i)),
                            "borrower_name", List.of(FieldValue.text("Synthetic " + i))));
        }
        keys.rotate(customer);

        java.util.concurrent.atomic.AtomicInteger saves = new java.util.concurrent.atomic.AtomicInteger();
        ValueStore failsOnTheSecondSave = (ValueStore) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {ValueStore.class}, (proxy, method, args) -> {
                    if (method.getName().equals("replace") && saves.incrementAndGet() == 2) {
                        throw new IllegalStateException("synthetic failure");
                    }
                    try {
                        return method.invoke(valueStore, args);
                    } catch (InvocationTargetException thrown) {
                        throw thrown.getCause();
                    }
                });
        StoredFileRewrap.Result result = new CaseFieldRewrap(jdbc, keys, customer,
                new FieldValues(customer, fieldStore, failsOnTheSecondSave, keys, Clock.systemUTC())).run();

        assertNotNull(result.failedWith(), "the kind of failure");
        assertEquals(new StoredFileRewrap.Counts(1, 0, 0), result.perEntity().get(tenant));
    }

    private static FieldScope entityWithFields(JdbcTemplate jdbc, TenantId tenant) {
        jdbc.update("insert into tenants (id, name, slug, status, created_at, updated_at) values (?, 'Rewrap fields', ?,"
                + " 'ACTIVE', now(), now())", tenant.value(), "t-" + tenant.value());
        FieldScope scope = FieldScope.of(tenant.value(), "LEXAVAULT");
        FieldDefinitions definitions = new FieldDefinitions(new PostgresFieldStore(app), new PostgresValueStore(app));
        definitions.create(scope, FieldSpec.builder("contract_number", "Contract", FieldType.TEXT).required(true)
                .primary(true).build(), "test");
        definitions.create(scope, FieldSpec.builder("borrower_name", "Borrower name", FieldType.TEXT).sensitive(true)
                .build(), "test");
        return scope;
    }
}
