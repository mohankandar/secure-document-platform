package com.securedoc.platform.api.protection;

import com.documentplatform.crypto.CustomerId;
import com.documentplatform.crypto.KeyService;
import com.documentplatform.crypto.envelope.StreamCipher;
import com.documentplatform.crypto.testkit.InMemoryKeyService;
import com.documentplatform.fields.jdbc.PostgresFieldStore;
import com.documentplatform.fields.jdbc.PostgresValueStore;
import com.securedoc.platform.api.config.CaseFieldConfig;
import com.securedoc.platform.application.service.AuditService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RewrapKeysCommandTest {
    private static final CustomerId CUSTOMER = CustomerId.of(UUID.randomUUID());
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @Test
    void withoutAKeyServiceNothingIsWrappedAndTheCommandRefuses() {
        AuditService audit = mock(AuditService.class);
        assertEquals(2, command(null, mock(JdbcTemplate.class), audit).rewrap(print(out), print(err)));
        assertTrue(text(err).startsWith("REFUSED:"), text(err));
        verifyNoInteractions(audit);
    }

    @Test
    void nothingOldIsDoneAndNamesTheVersionTheMinimumMayBeRaisedTo() {
        InMemoryKeyService keys = new InMemoryKeyService();
        keys.createKeys(CUSTOMER);
        keys.rotate(CUSTOMER);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(UUID.class))).thenReturn(List.of());
        assertEquals(0, command(keys, jdbc, mock(AuditService.class)).rewrap(print(out), print(err)));
        assertTrue(text(out).startsWith("DONE: files rewrapped=0"), text(out));
        assertTrue(text(out).contains("OLDEST_KEY_VERSION_IN_USE=2 NEWEST_KEY_VERSION=2"), text(out));
    }

    @Test
    void aStoredFileStillOnAnOlderVersionIsNotDoneAndSaysHowFarTheMinimumMayGo() {
        InMemoryKeyService keys = new InMemoryKeyService();
        keys.createKeys(CUSTOMER);
        keys.rotate(CUSTOMER);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(UUID.class))).thenReturn(List.of());
        when(jdbc.queryForObject(anyString(), eq(Integer.class))).thenReturn(1);
        assertEquals(1, command(keys, jdbc, mock(AuditService.class)).rewrap(print(out), print(err)));
        assertTrue(text(err).startsWith("NOT_ALL_REWRAPPED:"), text(err));
        assertTrue(text(err).contains("OLDEST_KEY_VERSION_IN_USE=1 NEWEST_KEY_VERSION=2"), text(err));
    }

    @Test
    void aKeyServiceThatRefusesStopsTheRunWithExitOneAndOnlyItsCode() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(UUID.class))).thenReturn(List.of(UUID.randomUUID()));
        assertEquals(1, command(new InMemoryKeyService(), jdbc, mock(AuditService.class)).rewrap(print(out), print(err)));
        assertTrue(text(err).startsWith("STOPPED: CRYPTO_"), text(err));
        assertTrue(text(err).contains("run the command again"), text(err));
    }

    @Test
    void aDatabaseFailureEndsTheRunWithExitOneAndOnlyItsKind() {
        InMemoryKeyService keys = new InMemoryKeyService();
        keys.createKeys(CUSTOMER);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq(UUID.class)))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("db host and details"));
        assertEquals(1, command(keys, jdbc, mock(AuditService.class)).rewrap(print(out), print(err)));
        assertTrue(text(err).startsWith("FAILED: DataAccessResourceFailureException, files rewrapped=0"), text(err));
        assertTrue(!text(err).contains("db host"), "never the failure's own message");
    }

    @SuppressWarnings("unchecked")
    private static RewrapKeysCommand command(KeyService keys, JdbcTemplate jdbc, AuditService audit) {
        ObjectProvider<KeyService> keyProvider = mock(ObjectProvider.class);
        ObjectProvider<StreamCipher> cipherProvider = mock(ObjectProvider.class);
        ObjectProvider<CustomerId> customerProvider = mock(ObjectProvider.class);
        ObjectProvider<CaseFieldConfig.Parts> partsProvider = mock(ObjectProvider.class);
        when(keyProvider.getIfUnique()).thenReturn(keys);
        when(cipherProvider.getIfUnique()).thenReturn(keys == null ? null : new StreamCipher(keys));
        when(customerProvider.getIfUnique()).thenReturn(CUSTOMER);
        when(partsProvider.getIfUnique()).thenReturn(new CaseFieldConfig.Parts(null, mock(PostgresFieldStore.class),
                mock(PostgresValueStore.class), CUSTOMER, keys, null));
        return new RewrapKeysCommand(keyProvider, cipherProvider, customerProvider, partsProvider, jdbc, audit,
                mock(ConfigurableApplicationContext.class));
    }

    private static PrintStream print(ByteArrayOutputStream bytes) {
        return new PrintStream(bytes, true, StandardCharsets.UTF_8);
    }

    private static String text(ByteArrayOutputStream bytes) {
        return bytes.toString(StandardCharsets.UTF_8);
    }
}
