package com.securedoc.platform.api.policy;

import com.securedoc.platform.api.config.AiRuntimeProperties;
import com.securedoc.platform.api.config.ApplicationServiceConfig;
import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.resilience.SelectiveRetryExecutor;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task 0052: whether one AI request may cover several pages for a tenant, through the real wiring. Find batches share
 * pages only then. Any provider the tenant may use counts (failover included). No AI server is called. Task 0139: the
 * one connector batches pages as the earlier local adapter did; only the rules alone ("heuristic") never send several.
 */
class AiPagesPerRequestResolutionTest {
    private final TenantId tenant = TenantId.generate();
    private final TenantId other = TenantId.generate();

    @Test
    void theConnectorFollowsItsConfiguredPagesPerRequest() {
        assertFalse(port(p -> p.setPageBatchSize(1)).mayCoverSeveralPages(tenant));
        assertTrue(port(p -> p.setPageBatchSize(4)).mayCoverSeveralPages(tenant));
        // 0 and negative values are used as one page per request.
        assertFalse(port(p -> p.setPageBatchSize(0)).mayCoverSeveralPages(tenant));
    }

    @Test
    void theRulesAloneNeverCoverSeveralPages() {
        assertFalse(port(p -> {
            p.setProvider("heuristic");
            p.setPageBatchSize(4);
        }).mayCoverSeveralPages(tenant));
    }

    @Test
    void aPoolFollowsItsNodes() {
        for (int size : new int[]{1, 4}) {
            boolean several = port(p -> {
                p.setPoolEnabled(true);
                p.setPoolNodeUrls("a=http://127.0.0.1:1,b=http://127.0.0.1:2");
                p.setPageBatchSize(size);
            }).mayCoverSeveralPages(tenant);
            assertTrue(several == (size > 1));
        }
    }

    /** Task 0139: the failover AI uses the same pages per request; with the rules alone first, it alone decides. */
    @Test
    void aFailoverProviderThatSendsSeveralPagesKeepsTheSharedPages() {
        assertTrue(port(p -> {
            p.setProvider("heuristic");
            p.setPageBatchSize(4);
            secondary(p, "openai-compatible");
        }).mayCoverSeveralPages(tenant), "the failover sends several");
        assertFalse(port(p -> {
            p.setProvider("heuristic");
            p.setPageBatchSize(1);
            secondary(p, "openai-compatible");
        }).mayCoverSeveralPages(tenant));
        assertFalse(port(p -> {
            p.setPageBatchSize(1);
            secondary(p, "openai-compatible");
        }).mayCoverSeveralPages(tenant));
        assertTrue(port(p -> {
            p.setPageBatchSize(4);
            secondary(p, "openai-compatible");
        }).mayCoverSeveralPages(tenant), "the primary sends several");
    }

    @Test
    void aTenantsOwnProfileDecidesForThatTenantOnly() {
        SensitiveContentAnalysisPort multi = port(p -> {
            p.setPageBatchSize(1);
            profile(p, 4);
        });
        assertTrue(multi.mayCoverSeveralPages(tenant));
        assertFalse(multi.mayCoverSeveralPages(other));

        SensitiveContentAnalysisPort single = port(p -> {
            p.setPageBatchSize(4);
            profile(p, 1);
        });
        assertFalse(single.mayCoverSeveralPages(tenant));
        assertTrue(single.mayCoverSeveralPages(other));

        SensitiveContentAnalysisPort inherited = port(p -> {
            p.setPageBatchSize(4);
            profile(p, 0);
        });
        assertTrue(inherited.mayCoverSeveralPages(tenant), "a profile without a size uses the platform's");
    }

    @Test
    void aTenantWithNoProviderAndAProviderThatDoesNotSayKeepTheSharedPages() {
        assertTrue(port(p -> {
            p.setPageBatchSize(1);
            p.setRequireTenantProfile(true);
        }).mayCoverSeveralPages(tenant));
        SensitiveContentAnalysisPort unknown = request -> new SensitiveContentAnalysisPort.AnalysisOutput(List.of());
        assertTrue(unknown.mayCoverSeveralPages(tenant));
    }

    private static SensitiveContentAnalysisPort port(Consumer<AiRuntimeProperties> settings) {
        AiRuntimeProperties properties = new AiRuntimeProperties();
        properties.setProvider("openai-compatible");
        properties.setBaseUrl("http://127.0.0.1:1");
        properties.setModel("test-model");
        settings.accept(properties);
        return new ApplicationServiceConfig().sensitiveContentAnalysisPort(properties,
                new SelectiveRetryExecutor(1, Duration.ZERO));
    }

    private static void secondary(AiRuntimeProperties p, String provider) {
        p.setSecondaryEnabled(true);
        p.setSecondaryProvider(provider);
        p.setSecondaryBaseUrl("http://127.0.0.1:2");
        p.setSecondaryModel("test-model");
    }

    private void profile(AiRuntimeProperties p, int pagesPerRequest) {
        AiRuntimeProperties.TenantProfile profile = new AiRuntimeProperties.TenantProfile();
        profile.setProvider("openai-compatible");
        profile.setBaseUrl("http://127.0.0.1:3");
        profile.setModel("test-model");
        profile.setPageBatchSize(pagesPerRequest);
        p.setTenantProfiles(Map.of(tenant.toString(), profile));
    }
}
