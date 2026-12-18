package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.identity.TenantId;

import java.time.Duration;
import java.util.Map;

/**
 * Task 0097: removes what a killed server left of a delivery to a folder: the case's own folder delivery (there only when
 * deliveries go to a folder), and a split's in-progress file in its folder destination.
 */
public interface DeliveryLeftoverPort {

    /**
     * Removes at most {@code limit} unfinished deliveries in which nothing was written for {@code quiet} and whose
     * delivery is no longer running (the case's own delivery through the erase log). Anything not certain is kept.
     *
     * @return how many, per entity
     */
    Map<TenantId, Integer> removeLeftovers(Duration quiet, int limit);
}
