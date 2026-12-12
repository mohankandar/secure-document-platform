package com.securedoc.platform.api.config;

import com.securedoc.platform.api.notifications.AppSecretResolver;
import com.securedoc.platform.application.integration.ClientCertificateService;
import com.securedoc.platform.application.port.out.IntegrationConnectionRepository;
import com.securedoc.platform.application.port.out.SecretReferenceRule;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.infrastructure.certificates.ConnectionCertificates;
import com.securedoc.platform.infrastructure.certificates.JdbcClientCertificateStore;
import com.securedoc.platform.infrastructure.delivery.DestinationProfiles;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.time.Clock;

/**
 * Task 0309: connections' client certificates (mutual TLS) on platform-core's credential model, kept in LexaVault's
 * tables (changelog 117). Keystores IT placed in the secret folder ({@code securedoc.secrets.directory}) only; nothing
 * here writes a secret. The document store's engine, the polling adapter and split delivery present them.
 */
@Configuration
public class ClientCertificateConfig {

    @Bean
    ConnectionCertificates connectionCertificates(DataSource dataSource, DestinationProfiles profiles,
                                                  AppSecretResolver secrets, SecretReferenceRule rule,
                                                  @Value("${securedoc.secrets.directory:}") String secretFolder) {
        return new ConnectionCertificates(new JdbcClientCertificateStore(dataSource), profiles.secretResolver(secrets),
                rule, secretFolder, Clock.systemUTC());
    }

    /** Task 0309b part 2: the sender certificates receiving connections accept; also the sign-in check's store. */
    @Bean
    com.securedoc.platform.application.port.out.SenderCertificateStore senderCertificateStore(DataSource dataSource) {
        return new com.securedoc.platform.infrastructure.certificates.JdbcSenderCertificateStore(dataSource);
    }

    @Bean
    com.securedoc.platform.application.integration.SenderCertificateService senderCertificateService(
            IntegrationConnectionRepository connections,
            com.securedoc.platform.application.port.out.SenderCertificateStore store, AuditService audit) {
        return new com.securedoc.platform.application.integration.SenderCertificateService(connections, store, audit,
                Clock.systemUTC());
    }

    @Bean
    ClientCertificateService clientCertificateService(IntegrationConnectionRepository connections,
                                                      ConnectionCertificates certificates, AuditService audit) {
        return new ClientCertificateService(connections, certificates, audit);
    }
}
