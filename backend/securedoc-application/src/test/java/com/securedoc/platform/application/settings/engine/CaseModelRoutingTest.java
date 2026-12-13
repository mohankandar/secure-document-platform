package com.securedoc.platform.application.settings.engine;

import com.securedoc.platform.application.port.out.SensitiveContentAnalysisPort;
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.domain.vision.VisionPageResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Task 0351 step 4: one connector per AI model, the case's choice deciding; the install's model as before. */
class CaseModelRoutingTest {

    /** A text connector that records which model it is and answers with nothing. */
    private static SensitiveContentAnalysisPort text(String model, List<String> asked) {
        return request -> {
            asked.add(model);
            return null;
        };
    }

    @Test
    void eachRequestGoesToItsCasesModelAndOtherModelsAreMadeOnce() {
        List<String> asked = new ArrayList<>();
        Map<String, Integer> made = new ConcurrentHashMap<>();
        SensitiveContentAnalysisPort routed = CaseModelRouting.text(text("install-m", asked), "install-m", m -> {
            made.merge(m, 1, Integer::sum);
            return text(m, asked);
        });
        routed.analyze(List.of());
        CaseModelScope.using(new CaseModelScope.Models("install-m", ""), () -> routed.analyze(List.of()));
        CaseModelScope.using(new CaseModelScope.Models("", ""), () -> routed.analyze(List.of()));
        CaseModelScope.using(new CaseModelScope.Models("other-m", ""), () -> routed.analyze(List.of()));
        CaseModelScope.using(new CaseModelScope.Models(" other-m ", ""), () -> routed.analyze(List.of()));
        routed.analyze(List.of());
        assertEquals(List.of("install-m", "install-m", "install-m", "other-m", "other-m", "install-m"), asked,
                "outside a job, the install's model or none chosen: the install's connector");
        assertEquals(Map.of("other-m", 1), made, "the other model's connector is made once and kept");
    }

    @Test
    void thePictureModelFollowsItsOwnChoice() {
        List<String> read = new ArrayList<>();
        VisionModelPort install = (image, page) -> { read.add("pic-a"); return null; };
        VisionModelPort routed = CaseModelRouting.picture(install, "pic-a", m -> (image, page) -> {
            read.add(m);
            return (VisionPageResult) null;
        });
        CaseModelScope.using(new CaseModelScope.Models("text-other", "pic-b"), () -> routed.read(null, 1));
        CaseModelScope.using(new CaseModelScope.Models("text-other", ""), () -> routed.read(null, 1));
        assertEquals(List.of("pic-b", "pic-a"), read);
    }

    @Test
    void theScopeIsPutBackAfterTheJobEvenWhenItFails() {
        assertSame(CaseModelScope.Models.INSTALL, CaseModelScope.current());
        try {
            CaseModelScope.using(new CaseModelScope.Models("x", "y"), () -> {
                assertEquals("x", CaseModelScope.current().text());
                CaseModelScope.using(new CaseModelScope.Models("z", ""), () -> {
                    assertEquals("z", CaseModelScope.current().text());
                    return null;
                });
                assertEquals("y", CaseModelScope.current().picture(), "the outer scope back after the inner one");
                throw new IllegalStateException("the job failed");
            });
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("failed"));
        }
        assertSame(CaseModelScope.Models.INSTALL, CaseModelScope.current());
    }
}
