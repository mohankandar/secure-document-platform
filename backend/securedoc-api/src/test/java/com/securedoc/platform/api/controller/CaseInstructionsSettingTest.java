package com.securedoc.platform.api.controller;

import com.securedoc.platform.api.context.RequestContextResolver;
import com.securedoc.platform.application.context.AuthenticatedPrincipal;
import com.securedoc.platform.application.intake.CaseInstructionsService;
import com.securedoc.platform.application.port.out.TenantRedactionPolicyRepository;
import com.securedoc.platform.domain.document.FileSizeLimit;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.TenantId;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The intake screen reads the installation's per-file limit, so it checks the size the server refuses above. */
class CaseInstructionsSettingTest {

    private final HttpServletRequest request = mock(HttpServletRequest.class);

    private CaseInstructionsController controller(StaticListableBeanFactory beans) {
        RequestContextResolver context = mock(RequestContextResolver.class);
        when(context.resolvePrincipal(request)).thenReturn(AuthenticatedPrincipal.of(ActorId.generate(),
                TenantId.generate(), "person", Set.of()));
        TenantRedactionPolicyRepository policies = mock(TenantRedactionPolicyRepository.class);
        when(policies.findByTenantId(org.mockito.ArgumentMatchers.any())).thenReturn(Optional.empty());
        return new CaseInstructionsController(mock(CaseInstructionsService.class), policies, context,
                beans.getBeanProvider(FileSizeLimit.class));
    }

    @Test
    void theSettingCarriesTheInstallationsFileSizeLimit() {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("fileSizeLimit", new FileSizeLimit(2L * 1024 * 1024 * 1024));
        assertEquals(new CaseInstructionsController.Setting(false, CaseInstructionsService.MAX_CHARACTERS,
                2L * 1024 * 1024 * 1024), controller(beans).setting(request));
    }

    @Test
    void withNoLimitConfiguredTheDefaultIsSaid() {
        assertEquals(FileSizeLimit.DEFAULT.bytes(),
                controller(new StaticListableBeanFactory()).setting(request).maxFileBytes());
    }
}
