package com.securedoc.platform.api.monitoring;

import com.documentplatform.monitoring.DependencyCheck;
import com.documentplatform.monitoring.spring.AppVersions;
import com.securedoc.platform.api.config.AiRuntimeProperties;
import com.securedoc.platform.api.config.AiServerPoolConfiguration;
import com.securedoc.platform.ai.analysis.OpenAiCompatibleSensitiveContentAnalysisAdapter;
import com.securedoc.platform.api.intake.IntakeGateConfig;
import com.securedoc.platform.application.port.out.ProcessingStorageConfigurationRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.type.AnnotatedTypeMetadata;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Task 0057: LexaVault's own checks beside platform-monitoring's (database, login system, licence): the model server and the
 * document storage, and LexaVault's version in the diagnostic bundle.
 */
@Configuration
public class MonitoringConfig {

    /**
     * No model server is checked with the heuristic provider (development only), or when no AI link is set (task 0139:
     * the AI is then "not configured" and the pages that need it go to a person).
     */
    static final class UsesModelServer implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var env = context.getEnvironment();
            if (AiRuntimeProperties.HEURISTIC.equalsIgnoreCase(env.getProperty("securedoc.ai.provider", "").trim())) {
                return false;
            }
            boolean pool = Boolean.parseBoolean(env.getProperty("securedoc.ai.pool-enabled", "false").trim());
            String link = env.getProperty(pool ? "securedoc.ai.pool-node-urls" : "securedoc.ai.base-url", "");
            return !link.isBlank() && !env.getProperty("securedoc.ai.model", "").isBlank();
        }
    }

    @Bean
    @Conditional(UsesModelServer.class)
    DependencyCheck modelServerCheck(AiRuntimeProperties ai,
                                     @Value("${securedoc.monitoring.model-server-required:false}") boolean required) {
        return new ModelServerCheck(servers(ai), required);
    }

    /** Task 0139: the text model's servers, each asked for its models with {@code GET /v1/models}. */
    public static List<ModelServerCheck.Server> servers(AiRuntimeProperties ai) {
        List<ModelServerCheck.Server> out = new ArrayList<>();
        if (ai.isPoolEnabled()) {
            AiServerPoolConfiguration.parse(ai.getPoolNodeUrls()).forEach(node ->
                    out.add(server(node.baseUrl(), ai.getModel(), ai.getApiKey())));
        } else {
            out.add(server(ai.getBaseUrl(), ai.getModel(), ai.getApiKey()));
        }
        return out;
    }

    /** One AI server: where its models are listed ({@code {link}/v1/models}) and the model it must offer. */
    public static ModelServerCheck.Server server(String link, String model, String apiKey) {
        return new ModelServerCheck.Server(URI.create(
                OpenAiCompatibleSensitiveContentAnalysisAdapter.serverRoot(link == null ? "" : link) + "/v1/models"),
                model, apiKey == null ? "" : apiKey);
    }

    /** Task 0263: the reading service is checked when it is the platform's reading and has an address. */
    static final class UsesReadingService implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var env = context.getEnvironment();
            return "PYTHON".equalsIgnoreCase(env.getProperty("securedoc.reading.engine", "").trim())
                    && !env.getProperty("securedoc.reading.python.url", "").isBlank();
        }
    }

    @Bean
    @Conditional(UsesReadingService.class)
    DependencyCheck readingServiceCheck(@Value("${securedoc.reading.python.url}") String url) {
        return new ReadingServiceCheck(url);
    }

    /**
     * Task 0330 (a): the vision model (the clerk's eye) is checked when a vision model is set and has a link (its own,
     * else the AI link), as the vision adapter is built ({@code ApplicationServiceConfig.visionLink}). Never with the
     * heuristic provider. Never required at start: without it the pages that need vision go to a person.
     */
    static final class UsesVisionModel implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var env = context.getEnvironment();
            if (AiRuntimeProperties.HEURISTIC.equalsIgnoreCase(env.getProperty("securedoc.ai.provider", "").trim())) {
                return false;
            }
            return !env.getProperty("securedoc.ai.vision.model", "").isBlank() && !visionLink(env).isBlank();
        }
    }

    private static String visionLink(org.springframework.core.env.Environment env) {
        String own = env.getProperty("securedoc.ai.vision.base-url", "").trim();
        return own.isEmpty() ? env.getProperty("securedoc.ai.base-url", "").trim() : own;
    }

    @Bean
    @Conditional(UsesVisionModel.class)
    DependencyCheck visionModelCheck(AiRuntimeProperties ai,
                                     @Value("${securedoc.ai.vision.base-url:}") String visionUrl,
                                     @Value("${securedoc.ai.vision.model}") String visionModel) {
        String link = visionUrl == null || visionUrl.isBlank() ? ai.getBaseUrl() : visionUrl.trim();
        return new ModelServerCheck(ModelServerCheck.VISION_NAME, List.of(server(link, visionModel.trim(),
                ai.getApiKey())), false);
    }

    /**
     * Task 0330 (a): the page layout reader is checked when the context layer is on and takes its table cells from the
     * reading service's docling layout (its own address, else the reading service's), as
     * {@code ApplicationServiceConfig.pageRegions} builds it. Never required at start: without it the context layer
     * reads the pages' lines.
     */
    static final class UsesPageLayout implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var env = context.getEnvironment();
            return Boolean.parseBoolean(env.getProperty("securedoc.detection.context-layer.enabled", "false").trim())
                    && "docling".equalsIgnoreCase(env.getProperty("securedoc.detection.context-layer.regions", "").trim())
                    && !layoutUrl(env).isBlank();
        }
    }

    private static String layoutUrl(org.springframework.core.env.Environment env) {
        String own = env.getProperty("securedoc.detection.context-layer.regions-url", "").trim();
        return own.isEmpty() ? env.getProperty("securedoc.reading.python.url", "").trim() : own;
    }

    @Bean
    @Conditional(UsesPageLayout.class)
    DependencyCheck pageLayoutCheck(org.springframework.core.env.Environment env) {
        return ReadingServiceCheck.layout(layoutUrl(env));
    }

    @Bean
    DependencyCheck processingStorageCheck(ProcessingStorageConfigurationRepository repository,
                                           @Value("${securedoc.monitoring.storage-required:true}") boolean required) {
        return new ProcessingStorageCheck(() -> IntakeGateConfig.folders(repository), required);
    }

    @Bean
    AppVersions lexaVaultVersions(@Value("${securedoc.product-telemetry.application-version:unknown}") String version) {
        return () -> Map.of("lexavault", version);
    }
}
