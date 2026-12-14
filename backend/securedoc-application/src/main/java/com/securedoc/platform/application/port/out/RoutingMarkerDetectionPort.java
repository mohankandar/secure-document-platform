package com.securedoc.platform.application.port.out;

import com.securedoc.platform.domain.routing.RoutingRule;

import java.io.InputStream;
import java.util.List;

/** Deterministic marker scan against fixed V1 page regions only. */
public interface RoutingMarkerDetectionPort {
    RoutingMarkerDetectionResult detect(InputStream pdf, List<RoutingRule> rules);

    /**
     * Task 0326: the number of pages in a PDF, so routing can tell whether a document's original lines up page for page
     * with its redacted master. A detector that cannot count says so by throwing; routing then scans the master.
     */
    default int pageCount(InputStream pdf) {
        throw new UnsupportedOperationException("This detector does not count pages");
    }
}
