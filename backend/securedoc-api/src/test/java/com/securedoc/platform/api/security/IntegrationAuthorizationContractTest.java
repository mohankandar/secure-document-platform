package com.securedoc.platform.api.security;

import com.securedoc.platform.api.integration.IntegrationConnectionController;
import com.securedoc.platform.api.integration.PollingIntegrationController;
import com.securedoc.platform.api.integration.DocumentStoreIntegrationController;
import com.securedoc.platform.api.routing.DerivedIntegrationController;
import com.securedoc.platform.api.routing.RoutingRuleController;
import com.securedoc.platform.api.routing.DerivedDeliveryController;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class IntegrationAuthorizationContractTest {
    @Test
    void everyIntegrationManagementEndpointRequiresTenantIntegrationCapability() {
        for (String methodName : new String[]{"list", "get", "create", "update", "enable", "disable", "testDraft"}) {
            Method method = Arrays.stream(IntegrationConnectionController.class.getDeclaredMethods())
                    .filter(candidate -> candidate.getName().equals(methodName))
                    .findFirst().orElseThrow();
            RequireCapability annotation = method.getAnnotation(RequireCapability.class);
            assertNotNull(annotation, methodName);
            assertTrue(Arrays.asList(annotation.value()).contains(UserCapability.TENANT_INTEGRATION_MANAGE), methodName);
        }
    }

    @Test
    void onlyTenantItAdminReceivesIntegrationManagementCapability() {
        ProductAuthorizationPolicy policy = new ProductAuthorizationPolicy();
        assertTrue(policy.capabilitiesFor(java.util.Set.of("TENANT_IT_ADMIN")).contains(UserCapability.TENANT_INTEGRATION_MANAGE));
        assertFalse(policy.capabilitiesFor(java.util.Set.of("PLATFORM_OPERATIONS_ADMIN")).contains(UserCapability.TENANT_INTEGRATION_MANAGE));
        assertFalse(policy.capabilitiesFor(java.util.Set.of("ADMIN")).contains(UserCapability.TENANT_INTEGRATION_MANAGE));
        assertFalse(policy.capabilitiesFor(java.util.Set.of("BUSINESS_ADMIN")).contains(UserCapability.TENANT_INTEGRATION_MANAGE));
        assertFalse(policy.capabilitiesFor(java.util.Set.of("DOCUMENT_PROCESSOR")).contains(UserCapability.TENANT_INTEGRATION_MANAGE));
    }
    @Test
    void derivedRoutingIsTenantItOwnedNotBusinessOrPlatformOwned() {
        ProductAuthorizationPolicy policy = new ProductAuthorizationPolicy();
        assertTrue(policy.capabilitiesFor(java.util.Set.of("TENANT_IT_ADMIN"))
                .contains(UserCapability.TENANT_INTEGRATION_MANAGE));
        assertFalse(policy.capabilitiesFor(java.util.Set.of("BUSINESS_ADMIN"))
                .contains(UserCapability.TENANT_INTEGRATION_MANAGE));
        assertFalse(policy.capabilitiesFor(java.util.Set.of("PLATFORM_OPERATIONS_ADMIN"))
                .contains(UserCapability.TENANT_INTEGRATION_MANAGE));
    }

    @Test
    void pollingRunNowAndStatusRequireTenantIntegrationCapability() {
        for (String methodName : new String[]{"status", "runNow", "testConnection"}) {
            Method method = Arrays.stream(PollingIntegrationController.class.getDeclaredMethods())
                    .filter(candidate -> candidate.getName().equals(methodName))
                    .findFirst().orElseThrow();
            RequireCapability annotation = method.getAnnotation(RequireCapability.class);
            assertNotNull(annotation, methodName);
            assertTrue(Arrays.asList(annotation.value()).contains(UserCapability.TENANT_INTEGRATION_MANAGE), methodName);
        }
    }

    @Test
    void documentStoreTestConnectionRequiresTenantIntegrationCapability() {
        Method method = Arrays.stream(DocumentStoreIntegrationController.class.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals("testConnection"))
                .findFirst().orElseThrow();
        RequireCapability annotation = method.getAnnotation(RequireCapability.class);
        assertNotNull(annotation);
        assertTrue(Arrays.asList(annotation.value()).contains(UserCapability.TENANT_INTEGRATION_MANAGE));
    }

    @Test
    void derivedRoutingEndpointsKeepBusinessAndTechnicalAdministrationSeparated() {
        Method derivedTest = Arrays.stream(DerivedIntegrationController.class.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals("test")).findFirst().orElseThrow();
        assertTrue(Arrays.asList(derivedTest.getAnnotation(RequireCapability.class).value()).contains(UserCapability.TENANT_INTEGRATION_MANAGE));

        for (String methodName : new String[]{"list", "destinations", "create", "update", "delete"}) {
            Method method = Arrays.stream(RoutingRuleController.class.getDeclaredMethods())
                    .filter(candidate -> candidate.getName().equals(methodName)).findFirst().orElseThrow();
            assertTrue(Arrays.asList(method.getAnnotation(RequireCapability.class).value()).contains(UserCapability.TENANT_INTEGRATION_MANAGE), methodName);
        }

        // Task 0310 (R14): no person sends a routed document; IT closes one that may have arrived.
        assertTrue(Arrays.stream(DerivedDeliveryController.class.getDeclaredMethods()).noneMatch(m -> m.getName().equals("send")));
        Method reconcile = Arrays.stream(DerivedDeliveryController.class.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals("reconcile")).findFirst().orElseThrow();
        assertTrue(Arrays.asList(reconcile.getAnnotation(RequireCapability.class).value()).contains(UserCapability.TECHNICAL_RETRY));
        Method retry = Arrays.stream(DerivedDeliveryController.class.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals("retry")).findFirst().orElseThrow();
        assertTrue(Arrays.asList(retry.getAnnotation(RequireCapability.class).value()).contains(UserCapability.TECHNICAL_RETRY));
    }

}
