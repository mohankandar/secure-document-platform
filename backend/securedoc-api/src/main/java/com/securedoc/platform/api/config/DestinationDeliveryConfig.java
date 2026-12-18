package com.securedoc.platform.api.config;

import com.documentplatform.integration.engine.CallEngine;
import com.documentplatform.outbound.Installation;
import com.documentplatform.outbound.Outbound;
import com.securedoc.platform.api.notifications.AppSecretResolver;
import com.securedoc.platform.application.casefields.CaseFieldService;
import com.securedoc.platform.application.pipeline.ExportMode;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.infrastructure.delivery.DestinationProfiles;
import com.securedoc.platform.infrastructure.delivery.LocalDeliveryProperties;
import com.securedoc.platform.infrastructure.delivery.LocalFolderDeliveryAdapter;
import com.securedoc.platform.infrastructure.delivery.MainDestinationDeliveryAdapter;
import com.securedoc.platform.infrastructure.delivery.MainDestinationFolders;
import com.securedoc.platform.infrastructure.delivery.ProfileDestinationDeliveryAdapter;
import com.securedoc.platform.infrastructure.intake.WatchedFolderProperties;
import com.securedoc.platform.infrastructure.storage.LocalStorageProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Task 0087: delivery to a destination through its published profile, on platform-integration. Every call goes through
 * the installation's outbound rules ({@code platform.outbound.*}), every secret through the app's resolver. The
 * configurations are LexaVault's connections, so platform-integration's own tables and background work are not used.
 */
@Configuration
public class DestinationDeliveryConfig {

    @Bean
    DestinationProfiles destinationProfiles(@Value("${securedoc.delivery.profile-folder:}") String folder,
                                            Installation installation, ObjectProvider<CaseFieldService> caseFields) {
        return new DestinationProfiles(folder, installation, AppSecretResolver::entityRef,
                tenant -> caseFields.getObject().active(tenant).stream().map(d -> d.key().value()).collect(Collectors.toSet()));
    }

    /** Not closed with the bean: the outbound client is the app's, and closing the engine would close it for the others. */
    @Bean(destroyMethod = "")
    CallEngine destinationCallEngine(Outbound outbound, DestinationProfiles profiles, AppSecretResolver secrets,
                                     com.securedoc.platform.infrastructure.certificates.ConnectionCertificates certificates) {
        // Task 0309: the connection's current client certificate when it presents one (MTLS, or "also").
        return new CallEngine(outbound, profiles.secretResolver(secrets), certificates.source(), Clock.systemUTC());
    }

    /** R27-C2: built on every install: any entity may have its own document store as its main destination. */
    @Bean
    ProfileDestinationDeliveryAdapter destinationDelivery(IntegrationConnectionRepository connections,
                                                          DestinationProfiles profiles, CallEngine engine,
                                                          @Value("${securedoc.processing.export-mode:}") String exportMode) {
        return new ProfileDestinationDeliveryAdapter(connections, profiles, engine,
                ExportMode.parse(exportMode) == ExportMode.JOB, Clock.systemUTC());
    }

    /** R27-C2: the install's export folder, and the writer of an entity's own folder. */
    @Bean
    LocalFolderDeliveryAdapter localFolderDelivery(LocalDeliveryProperties properties) {
        return new LocalFolderDeliveryAdapter(properties);
    }

    /**
     * R27-C2 (design chat 08:29): where an entity's own folder may be. Never inside, or holding, LexaVault's own folders
     * (the install's export folder, storage, the work folder, the installed watched folder) or another connection's.
     */
    @Bean
    MainDestinationFolders mainDestinationFolders(LocalDeliveryProperties delivery, LocalStorageProperties storage,
                                                  @Value("${securedoc.work-folder.path:}") String workFolder,
                                                  WatchedFolderProperties watchedFolder,
                                                  IntegrationConnectionRepository connections) {
        List<Path> own = new ArrayList<>();
        for (String folder : new String[] {delivery.getOutputPath(), storage.getRootPath(), workFolder,
                watchedFolder.isEnabled() ? watchedFolder.getRootPath() : null}) {
            if (folder != null && !folder.isBlank()) own.add(Path.of(folder.trim()).toAbsolutePath().normalize());
        }
        return new MainDestinationFolders(own, connections);
    }

    /**
     * R27-C2 (owner 17 Dec 21:47): the one main-destination delivery and its connection test. Each entity's own
     * folder or document store, else the install's folder ({@code securedoc.delivery.type=local}); fails closed.
     */
    @Bean
    @Primary
    MainDestinationDeliveryAdapter mainDestinationDelivery(IntegrationConnectionRepository connections,
                                                           LocalFolderDeliveryAdapter folders,
                                                           ProfileDestinationDeliveryAdapter stores,
                                                           MainDestinationFolders folderRule,
                                                           @Value("${securedoc.delivery.type:}") String deliveryType) {
        return new MainDestinationDeliveryAdapter(connections, folders, stores, folderRule,
                "local".equalsIgnoreCase(deliveryType.trim()));
    }
}
