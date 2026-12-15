package com.securedoc.platform.application.lifecycle.hold;

import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.TenantId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * LexaVault's Platform Operations hold deliveries while a possible leak is investigated, for every case, one entity's
 * cases, or the cases that started with one engine value. A covered case is not delivered (it waits at Pending final
 * approval, see {@code PackageLifecycleService#requiresFinalApproval}); its approver can't release it; its split
 * exports wait at IT. Lifting a hold releases, once, each case it no longer covers ({@link #onLift}).
 *
 * <p>Fail closed: when the holds can't be read, every case counts as held; when a case's engine value can't be read,
 * an ENGINE hold covers it.
 */
public final class DeliveryHoldService {

    /** A case's engine value at its start (the case profile); empty when it can't be told. */
    @FunctionalInterface
    public interface CaseEngine {
        Optional<String> value(TenantId tenantId, PackageId packageId, String engineKey);
    }

    private static final Logger log = LoggerFactory.getLogger(DeliveryHoldService.class);

    private final DeliveryHoldStore store;
    private final CaseEngine caseEngine;
    private final AuditService audit;
    private final Clock clock;
    private volatile Consumer<CorrelationId> afterLift = c -> { };
    private volatile Predicate<TenantId> entityExists = entity -> true;

    /** @param caseEngine null where cases carry no engine profile: an ENGINE hold then covers every case */
    public DeliveryHoldService(DeliveryHoldStore store, CaseEngine caseEngine, AuditService audit, Clock clock) {
        this.store = Objects.requireNonNull(store);
        this.caseEngine = caseEngine;
        this.audit = Objects.requireNonNull(audit);
        this.clock = Objects.requireNonNull(clock);
    }

    /** What runs after a hold is lifted: the release of the cases it no longer covers (set once at start). */
    public DeliveryHoldService onLift(Consumer<CorrelationId> release) {
        this.afterLift = Objects.requireNonNull(release);
        return this;
    }

    /**
     * How an ENTITY hold's entity is checked (set once at start). A hold on an id no entity has would hold nothing
     * while the operator believes the entity is held, so such a hold is refused.
     */
    public DeliveryHoldService entityCheck(Predicate<TenantId> exists) {
        this.entityExists = Objects.requireNonNull(exists);
        return this;
    }

    public List<DeliveryHold> active() {
        return store.active();
    }

    /** True when a hold in force covers this case. */
    public boolean covers(TenantId tenantId, PackageId packageId) {
        List<DeliveryHold> holds;
        try {
            holds = store.active();
        } catch (RuntimeException unreadable) {
            log.warn("DELIVERY_HOLDS_NOT_READ package={} reason={}: held", packageId, unreadable.getClass().getSimpleName());
            return true;
        }
        for (DeliveryHold hold : holds) {
            if (covers(hold, tenantId, packageId)) return true;
        }
        return false;
    }

    private boolean covers(DeliveryHold hold, TenantId tenantId, PackageId packageId) {
        return switch (hold.scope()) {
            case ALL -> true;
            case ENTITY -> hold.tenantId().equals(tenantId);
            case ENGINE -> {
                if (caseEngine == null) yield true;
                try {
                    yield caseEngine.value(tenantId, packageId, hold.engineKey())
                            .map(hold.engineValue()::equals).orElse(true);
                } catch (RuntimeException unreadable) {
                    log.warn("DELIVERY_HOLD_ENGINE_NOT_READ package={} reason={}: held", packageId,
                            unreadable.getClass().getSimpleName());
                    yield true;
                }
            }
        };
    }

    /** Sets a hold; audited {@code DELIVERY_HOLD_SET} in the acting person's entity. */
    public DeliveryHold set(DeliveryHold.Scope scope, TenantId entity, String engineKey, String engineValue,
                            UUID investigation, TenantId actorTenant, ActorId actor, String actorName,
                            CorrelationId correlationId) {
        if (scope == DeliveryHold.Scope.ENTITY && entity != null && !entityExists.test(entity)) {
            throw new IllegalArgumentException("No entity has this id, so a hold on it would hold nothing: check the entity id");
        }
        DeliveryHold hold = new DeliveryHold(UUID.randomUUID(), scope, entity, engineKey, engineValue, investigation,
                clock.instant(), actorName == null ? actor.toString() : actorName);
        store.add(hold);
        audit.recordSuccess(actorTenant, actor, AuditAction.DELIVERY_HOLD_SET, "DeliveryHold", hold.id().toString(),
                correlationId, "Deliveries held: " + hold.describe());
        log.warn("DELIVERY_HOLD_SET {}", hold.describe());
        return hold;
    }

    /** Lifts a hold and releases the cases no hold covers any more. False when no hold in force has this id. */
    public boolean lift(UUID id, TenantId actorTenant, ActorId actor, String actorName, CorrelationId correlationId) {
        DeliveryHold hold = store.active().stream().filter(h -> h.id().equals(id)).findFirst().orElse(null);
        if (hold == null || !store.lift(id, clock.instant(), actorName == null ? actor.toString() : actorName)) {
            return false;
        }
        audit.recordSuccess(actorTenant, actor, AuditAction.DELIVERY_HOLD_LIFTED, "DeliveryHold", id.toString(),
                correlationId, "Deliveries hold lifted: " + hold.describe());
        log.warn("DELIVERY_HOLD_LIFTED {}", hold.describe());
        afterLift.accept(correlationId);
        return true;
    }
}
