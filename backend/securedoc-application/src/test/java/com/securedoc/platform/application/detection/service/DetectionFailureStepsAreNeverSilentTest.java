package com.securedoc.platform.application.detection.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.securedoc.platform.application.detection.command.DetectSensitiveDataCommand;
import com.securedoc.platform.domain.identity.DocumentId;
import com.securedoc.platform.domain.identity.PackageId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.junit.jupiter.api.Assertions.*;

/**
 * P1-B audit sweep, must 3: after a detection failure, marking the document failed, publishing the event and writing
 * the DOCUMENT_PROCESSING_FAILED audit row are best effort, but a step that fails used to vanish with no line anywhere.
 * Now each failed step is logged for IT (which step, which document, the kind of failure), never with its message.
 */
class DetectionFailureStepsAreNeverSilentTest {

    private Logger logger;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void capture() {
        logger = (Logger) LoggerFactory.getLogger(SensitiveDataDetectionService.class);
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void release() {
        logger.detachAppender(logs);
    }

    @Test
    void anAuditRowThatCannotBeWrittenIsLoggedForItWithoutItsMessage() {
        DetectSensitiveDataCommand command = new DetectSensitiveDataCommand(
                DocumentId.generate(), PackageId.generate(), TenantId.generate(), CorrelationId.generate());

        SensitiveDataDetectionService.bestEffort("AUDIT_NOT_WRITTEN", command, () -> {
            throw new IllegalStateException("page text 123-45-6789");
        });

        assertEquals(1, logs.list.size());
        ILoggingEvent line = logs.list.get(0);
        assertEquals(Level.ERROR, line.getLevel());
        String text = line.getFormattedMessage();
        assertTrue(text.startsWith("DETECTION_FAILURE_STEP_FAILED step=AUDIT_NOT_WRITTEN"), text);
        assertTrue(text.contains("document=" + command.documentId()), text);
        assertTrue(text.contains("type=IllegalStateException"), text);
        assertFalse(text.contains("123-45-6789"), "the failure's message can hold page text and is never logged");
        assertNull(line.getThrowableProxy(), "nor is the exception with its message");
    }

    @Test
    void aStepThatWorksLogsNothing() {
        DetectSensitiveDataCommand command = new DetectSensitiveDataCommand(
                DocumentId.generate(), PackageId.generate(), TenantId.generate(), CorrelationId.generate());
        boolean[] ran = {false};

        SensitiveDataDetectionService.bestEffort("AUDIT_NOT_WRITTEN", command, () -> ran[0] = true);

        assertTrue(ran[0]);
        assertTrue(logs.list.isEmpty());
    }
}
