package com.securedoc.platform.api.config;

import com.securedoc.platform.domain.document.FileSizeLimit;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileSizeLimitConfigTest {

    private static FileSizeLimit limit(MockEnvironment environment) {
        return new FileSizeLimitConfig().fileSizeLimit(environment);
    }

    @Test
    void noSettingIsTheDefault() {
        assertEquals(FileSizeLimit.DEFAULT, limit(new MockEnvironment()));
    }

    @Test
    void itMayBeRaisedTo2GbAndTheUploadSettingFollowsIt() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(FileSizeLimitConfig.SETTING, "2GB")
                .withProperty(FileSizeLimitConfig.UPLOAD_SETTING, "2GB");
        assertEquals(2L * 1024 * 1024 * 1024, limit(environment).bytes());
        assertEquals(2L * 1024 * 1024 * 1024 + FileSizeLimitConfig.OTHER_PARTS_BYTES,
                FileSizeLimitConfig.requestBytes(limit(environment)));
    }

    @Test
    void theAppDoesNotStartWithAValueOutsideTheRangeOrNotASize() {
        for (String value : new String[] {"3GB", "0B", "lots"}) {
            IllegalStateException refused = assertThrows(IllegalStateException.class,
                    () -> limit(new MockEnvironment().withProperty(FileSizeLimitConfig.SETTING, value)), value);
            assertTrue(refused.getMessage().startsWith(FileSizeLimitConfig.SETTING), refused.getMessage());
        }
    }

    @Test
    void theAppDoesNotStartWhenTheUploadSettingSaysOtherwise() {
        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> limit(new MockEnvironment()
                .withProperty(FileSizeLimitConfig.SETTING, "250MB")
                .withProperty(FileSizeLimitConfig.UPLOAD_SETTING, "50MB")));
        assertTrue(refused.getMessage().contains("set only " + FileSizeLimitConfig.SETTING), refused.getMessage());
    }
}
