package com.securedoc.platform.application.detection.clerk;

import com.securedoc.platform.application.detection.ownlabel.ValuePlace;
import com.securedoc.platform.application.detection.suspects.SuspectList.Source;
import com.securedoc.platform.application.detection.suspects.SuspectList.Suspect;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Task 0336: the suspect list as the clerk is shown it (PoC 0329c's format). Made-up values only. */
class ClerkQuestionTest {

    @Test
    @DisplayName("One line a suspect: the asked ones marked *, places on the 0-1000 scale")
    void suspectList() {
        List<Suspect> list = List.of(
                new Suspect(1, new ValuePlace(0, 9, 0.1, 0.2, 0.15, 0.02, true), "1111-2222", Source.RUN, null),
                new Suspect(2, new ValuePlace(20, 31, 0.5, 0.3, 0.2, 0.025, true), "412-55-7531", Source.RUN, null));
        assertEquals(" 1 [100,200,250,220] 1111-2222\n*2 [500,300,700,325] 412-55-7531",
                ClerkQuestion.suspectList(list, Set.of(2)));
        assertEquals("(none)", ClerkQuestion.suspectList(List.of(), Set.of()));
        assertEquals("2, 7, 12", ClerkQuestion.ids(Set.of(12, 2, 7)));
    }
}
