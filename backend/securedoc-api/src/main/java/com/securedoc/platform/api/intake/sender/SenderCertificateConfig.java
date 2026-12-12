package com.securedoc.platform.api.intake.sender;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.application.integration.IntegrationConnectionService;
import com.securedoc.platform.application.integration.SenderCertificateCheck;
import com.securedoc.platform.application.integration.SenderCertificates;
import com.securedoc.platform.application.service.AuditService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.List;

/** Task 0309b: the sender certificate check on the two sender paths. */
@Configuration
public class SenderCertificateConfig {

    @Bean
    SenderCertificateReader senderCertificateReader(
            @Value("${securedoc.intake.client-certificate.trusted-proxies:}") List<String> trustedProxies,
            @Value("${securedoc.intake.client-certificate.header:X-Client-Cert}") String header) {
        return new SenderCertificateReader(trustedProxies, header);
    }

    @Bean
    SenderCertificateInterceptor senderCertificateInterceptor(SenderCertificateReader reader,
                                                              ObjectProvider<SenderCertificates> certificates,
                                                              RequestContextResolver contextResolver,
                                                              IntegrationConnectionService connections,
                                                              AuditService auditService) {
        // Task 0309b part 2: the store is SenderCertificateService (ClientCertificateConfig); a connection asks only when
        // its "Require the sender's certificate" switch is on. NONE stays for a context without it (tests).
        return new SenderCertificateInterceptor(reader,
                new SenderCertificateCheck(certificates.getIfAvailable(() -> SenderCertificates.NONE)),
                contextResolver, connections, auditService, Clock.systemUTC());
    }
}
