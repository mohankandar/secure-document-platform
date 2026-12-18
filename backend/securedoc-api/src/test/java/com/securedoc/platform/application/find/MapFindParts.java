package com.securedoc.platform.application.find;

import com.securedoc.platform.application.pipeline.PageBatchCommand;
import com.securedoc.platform.application.port.out.FindParts;
import com.securedoc.platform.domain.find.FindResult;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.TenantId;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/** Find's parts in memory, for tests. */
final class MapFindParts implements FindParts {

    private final Map<String, Map<String, List<FindResult.Seen>>> byDocument = new ConcurrentHashMap<>();

    @Override
    public void save(PageBatchCommand batch, List<FindResult.Seen> visible) {
        byDocument.computeIfAbsent(batch.tenantId() + "/" + batch.documentId(), k -> new TreeMap<>())
                .put(batch.batch().from() + "-" + batch.batch().to(), List.copyOf(visible));
    }

    @Override
    public List<FindResult.Seen> all(TenantId tenant, DocumentId document) {
        return byDocument.getOrDefault(tenant + "/" + document, Map.of()).values().stream()
                .flatMap(List::stream).toList();
    }

    @Override
    public void clear(TenantId tenant, DocumentId document) {
        byDocument.remove(tenant + "/" + document);
    }

    int documents() {
        return byDocument.size();
    }
}
