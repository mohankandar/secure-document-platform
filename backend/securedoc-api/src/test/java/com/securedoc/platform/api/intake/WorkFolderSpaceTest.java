package com.securedoc.platform.api.intake;

import com.documentplatform.monitoring.CheckState;
import com.documentplatform.monitoring.DependencyCheck;
import com.securedoc.platform.api.config.WorkFolderConfig;
import com.securedoc.platform.application.port.out.ProcessingStorageConfigurationRepository;
import com.securedoc.platform.infrastructure.pdf.WorkFolder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every working copy is written to the work folder, so its disk counts for intake and for IT like the storage's. */
class WorkFolderSpaceTest {

    @TempDir
    Path folder;

    @Test
    void theIntakeGateMeasuresTheWorkFolderToo() {
        List<String> measured = IntakeGateConfig.spaceFolders(noStorageYet());

        assertTrue(measured.contains(WorkFolder.current().toString()), measured.toString());
    }

    @Test
    void supportStatusShowsTheWorkFolderAsAFolderOfItsOwn() throws Exception {
        DependencyCheck check = WorkFolderConfig.workFolderCheck(folder);

        assertEquals("folder-work", check.name());
        assertFalse(check.requiredAtStartup(), "a full work folder is a problem to fix, not a reason not to start");
        assertEquals(CheckState.WORKING, check.check().state());
    }

    private static ProcessingStorageConfigurationRepository noStorageYet() {
        return (ProcessingStorageConfigurationRepository) Proxy.newProxyInstance(
                WorkFolderSpaceTest.class.getClassLoader(), new Class<?>[] {ProcessingStorageConfigurationRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findDeploymentDefault" -> Optional.empty();
                    case "findTenantOverrides" -> List.of();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
