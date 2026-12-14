package com.securedoc.platform.api.identity;

import com.documentplatform.identity.store.EntityStatus;
import com.documentplatform.licensing.LicenceBuild;
import com.securedoc.platform.api.security.DevelopmentBuildOnly;
import com.securedoc.platform.api.security.SecurityMode;
import com.securedoc.platform.api.security.SecurityProperties;
import com.securedoc.platform.domain.identity.TenantId;
import com.securedoc.platform.infrastructure.identity.EntitySlotStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Task 0272 (design chat 2026-12-07 01:03, R11-2): local test mode's entity picker. Lists the active entities of the
 * demo entity's customer, so a tester can work in a second entity without Keycloak or Okta (the picked one is sent as
 * {@code X-Tenant-Id}, which LOCAL mode already reads; the demo entity stays the default).
 * <p>
 * Only in LOCAL mode of a development build: anywhere else the address does not exist (404), so a production build can
 * never offer it (it also refuses to start in LOCAL mode, {@link DevelopmentBuildOnly}). Ids and names only.
 */
@RestController
@RequestMapping("/api/v1/local/entities")
public class LocalEntityController {

    /** One entity to pick: its id (sent as X-Tenant-Id) and its name. */
    public record LocalEntity(String id, String name, boolean demo) {
    }

    private final SecurityProperties security;
    private final ObjectProvider<LicenceBuild> build;
    private final EntitySlotStore slots;
    private final UUID demoEntity;

    public LocalEntityController(SecurityProperties security, ObjectProvider<LicenceBuild> build, EntitySlotStore slots,
                                 @Value("${securedoc.demo.tenant-id}") String demoEntity) {
        this.security = security;
        this.build = build;
        this.slots = slots;
        this.demoEntity = UUID.fromString(demoEntity);
    }

    @GetMapping
    @com.securedoc.platform.api.security.OpenEndpoint("local test mode of a development build only; 404 everywhere else")
    public ResponseEntity<List<LocalEntity>> entities() {
        if (!offered()) return ResponseEntity.notFound().build();
        List<LocalEntity> out = slots.customerOf(TenantId.of(demoEntity))
                .map(customer -> slots.slots(customer).stream()
                        .filter(r -> r.status() == EntityStatus.ACTIVE && r.entityUuid() != null)
                        .map(r -> new LocalEntity(r.entityUuid().toString(), r.displayName(), demoEntity.equals(r.entityUuid())))
                        .toList())
                .orElse(List.of());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(out);
    }

    /** LOCAL mode in a development build: the only place the picker exists. */
    boolean offered() {
        return security.getMode() == SecurityMode.LOCAL && DevelopmentBuildOnly.isDevelopmentBuild(build);
    }
}
