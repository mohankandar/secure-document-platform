package com.securedoc.install;

import com.documentplatform.crypto.CryptoError;
import com.documentplatform.crypto.CustomerId;
import com.documentplatform.crypto.KeyService;
import com.documentplatform.crypto.envelope.EnvelopeInfo;
import com.documentplatform.crypto.envelope.StreamCipher;
import com.documentplatform.crypto.testkit.InMemoryKeyService;
import com.securedoc.platform.api.protection.StoredFileRewrap;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Stored files' data keys wrapped again with the newest key version, as the app's own database user, file bytes untouched. */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class StoredFileRewrapPostgresTest {
    private static final String RUNTIME_USER = "lv_rw_" + UUID.randomUUID().toString().substring(0, 8);
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static ThrowawayDatabase db;
    private static JdbcTemplate app;

    @BeforeAll
    static void create() throws SQLException {
        db = ThrowawayDatabase.create("rewrap");
        db.onServer("create role " + RUNTIME_USER + " login password '" + PASSWORD + "'");
        PrintStream quiet = new PrintStream(OutputStream.nullOutputStream());
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply", "--runtime-user", RUNTIME_USER},
                db.env(SchemaStep.ENV_PREFIX)));
        app = new JdbcTemplate(new DriverManagerDataSource(db.url, RUNTIME_USER, PASSWORD));
    }

    @AfterAll
    static void drop() throws SQLException {
        if (db != null) {
            db.close();
            db.onServer("drop role if exists " + RUNTIME_USER);
        }
    }

    @org.junit.jupiter.api.BeforeEach
    void noStoredFilesOfAnotherTest() {
        app.update("delete from stored_files");
    }

    @Test
    void oldKeysAreRewrappedOnceAndARecordChangedMeanwhileIsLeftAsItIs() throws Exception {
        InMemoryKeyService keys = new InMemoryKeyService();
        CustomerId customer = CustomerId.of(UUID.randomUUID());
        keys.createKeys(customer);
        StreamCipher cipher = new StreamCipher(keys);
        TenantId tenant = tenant();
        byte[] plain = "synthetic stored file".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        EnvelopeInfo old = cipher.encrypt(customer, new ByteArrayInputStream(plain), file);
        String rewrapped = stored(tenant, old);
        String changed = stored(tenant, cipher.encrypt(customer, new ByteArrayInputStream(plain), new ByteArrayOutputStream()));
        keys.rotate(customer);
        AtomicReference<String> changeFirst = new AtomicReference<>(wrappedKey(changed));
        KeyService appChangesOneMeanwhile = (KeyService) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {KeyService.class}, (proxy, method, args) -> {
                    if (method.getName().equals("rewrap") && args[1].equals(changeFirst.get())) {
                        app.update("update stored_files set wrapped_key = 'saved-again-by-the-app' where storage_key = ?",
                                changed);
                    }
                    try {
                        return method.invoke(keys, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });

        StoredFileRewrap.Result first = new StoredFileRewrap(app, appChangesOneMeanwhile, new StreamCipher(appChangesOneMeanwhile)).run();

        assertNull(first.stoppedBy());
        assertEquals(new StoredFileRewrap.Counts(1, 1, 0), first.perEntity().get(tenant));
        assertEquals(2, app.queryForObject("select key_version from stored_files where storage_key = ?", Integer.class, rewrapped));
        assertEquals("saved-again-by-the-app", wrappedKey(changed), "the app's change stays");
        EnvelopeInfo now = old.withWrappedKey(wrappedKey(rewrapped), 2);
        ByteArrayOutputStream opened = new ByteArrayOutputStream();
        cipher.decrypt(customer, now, new ByteArrayInputStream(file.toByteArray()), opened);
        assertArrayEquals(plain, opened.toByteArray(), "the same file bytes open with the new wrapped key");

        app.update("update stored_files set key_version = 2 where storage_key = ?", changed); // as the app's save would
        StoredFileRewrap.Result again = new StoredFileRewrap(app, keys, cipher).run();
        assertEquals(0, again.total().rewrapped(), "a second run finds nothing old");
    }

    @Test
    void aKeyVersionSwitchedOffIsCountedAndAKeyServiceThatIsDownStopsTheRun() throws Exception {
        InMemoryKeyService keys = new InMemoryKeyService();
        CustomerId customer = CustomerId.of(UUID.randomUUID());
        keys.createKeys(customer);
        StreamCipher cipher = new StreamCipher(keys);
        TenantId tenant = tenant();
        stored(tenant, cipher.encrypt(customer, new ByteArrayInputStream(new byte[] {1}), new ByteArrayOutputStream()));
        keys.rotate(customer);
        keys.setLowestUsable(customer, 2);

        StoredFileRewrap.Result off = new StoredFileRewrap(app, keys, cipher).run();
        assertNull(off.stoppedBy());
        assertEquals(new StoredFileRewrap.Counts(0, 0, 1), off.perEntity().get(tenant));

        keys.setLowestUsable(customer, 1);
        keys.down(true);
        StoredFileRewrap.Result down = new StoredFileRewrap(app, keys, cipher).run();
        assertEquals(CryptoError.CRYPTO_KEY_SERVICE_UNREACHABLE, down.stoppedBy());
        assertEquals(0, down.total().rewrapped());
    }

    private static TenantId tenant() {
        TenantId tenant = TenantId.generate();
        app.update("insert into tenants (id, name, slug, status, created_at, updated_at) values (?, 'Rewrap test', ?, 'ACTIVE',"
                + " now(), now())", tenant.value(), "t-" + tenant.value());
        return tenant;
    }

    private static String stored(TenantId tenant, EnvelopeInfo envelope) {
        String key = tenant + "/" + UUID.randomUUID() + "/" + UUID.randomUUID() + "/ORIGINAL/" + UUID.randomUUID();
        app.update("""
                insert into stored_files (storage_provider, storage_key, tenant_id, protection, crypto_format, crypto_version,
                        key_service, customer_id, wrapped_key, key_version, encrypted_bytes, ciphertext_sha256, created_at)
                values ('local', ?, ?, 'ENCRYPTED', ?, ?, ?, ?, ?, ?, ?, ?, ?)""", key, tenant.value(), envelope.format(),
                envelope.formatVersion(), envelope.keyService(), envelope.customer().value(), envelope.wrappedKey(),
                envelope.keyVersion(), envelope.encryptedBytes(), envelope.ciphertextSha256(), Timestamp.from(Instant.now()));
        return key;
    }

    private static String wrappedKey(String key) {
        return app.queryForObject("select wrapped_key from stored_files where storage_key = ?", String.class, key);
    }
}
