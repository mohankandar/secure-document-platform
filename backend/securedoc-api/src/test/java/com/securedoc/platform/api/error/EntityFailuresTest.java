package com.securedoc.platform.api.error;

import com.documentplatform.errors.FailureLog;
import com.documentplatform.errors.PlatformError;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0271 (owner 01:02): Support › Status shows an entity only its own failures. */
class EntityFailuresTest {

    @Test
    void anEntitySeesOnlyItsOwnFailuresAndAFailureWithoutAnEntityIsShownToNone() {
        EntityFailures failures = new EntityFailures();
        TenantId a = TenantId.generate();
        TenantId b = TenantId.generate();

        String first = failures.record(new LvPlatformCode(LvErrorCode.SYS_002), a);
        String other = failures.record(new LvPlatformCode(LvErrorCode.SYS_002), b);
        String none = failures.record(new LvPlatformCode(LvErrorCode.SYS_002), null);
        String second = failures.record(new LvPlatformCode(LvErrorCode.SYS_002), a);

        List<String> recent = FailureLog.recent(FailureLog.KEEP).stream().map(PlatformError::reference).toList();
        assertTrue(recent.containsAll(List.of(first, other, none, second)), "every failure is still in the failure log");

        List<String> seenByA = failures.recent(a, 20).stream().map(PlatformError::reference).toList();
        assertEquals(2, seenByA.size());
        assertTrue(seenByA.containsAll(List.of(first, second)));
        assertEquals(List.of(other), failures.recent(b, 20).stream().map(PlatformError::reference).toList());
        assertTrue(failures.recent(TenantId.generate(), 20).isEmpty(), "an entity with no failures sees none");
        assertEquals(1, failures.recent(a, 1).size(), "at most the limit");

        // Design chat 01:12: a failure with no entity is shown to our support only, never another entity's failure.
        List<String> seenBySupport = failures.recent(a, true, 20).stream().map(PlatformError::reference).toList();
        assertTrue(seenBySupport.containsAll(List.of(first, second, none)));
        assertTrue(!seenBySupport.contains(other), "never another entity's failure, even for our support");
        assertTrue(!seenByA.contains(none), "an entity's IT admin never sees a failure with no entity");
    }

    @Test
    void itRemembersNoMoreEntitiesThanTheFailureLogKeeps() {
        EntityFailures failures = new EntityFailures();
        TenantId a = TenantId.generate();
        String oldest = failures.record(new LvPlatformCode(LvErrorCode.SYS_002), a);
        for (int i = 0; i < FailureLog.KEEP; i++) {
            failures.record(new LvPlatformCode(LvErrorCode.SYS_002), TenantId.generate());
        }
        assertTrue(failures.recent(a, 20).stream().noneMatch(e -> e.reference().equals(oldest)));
    }
}
