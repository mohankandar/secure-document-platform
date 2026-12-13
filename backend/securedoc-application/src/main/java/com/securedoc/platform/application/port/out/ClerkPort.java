package com.securedoc.platform.application.port.out;

import com.securedoc.platform.application.detection.clerk.ClerkRules.Answer;
import com.securedoc.platform.application.detection.suspects.SuspectList.Suspect;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Task 0336 (plan {@code docs/work/0336-clerk-integration-plan.md}): the clerk, a vision model asked about the items the
 * product would send to a person. It is shown the page image and the page's suspect list, the asked ids marked, and
 * answers each asked id with a kind and the printed words that say so. Its answer only chooses which of our proofs to
 * try ({@code ClerkRules}); it never covers or keeps anything by itself. A page it cannot answer for any reason is "not
 * answered", never an exception: the items then stay with a person.
 */
public interface ClerkPort {

    /** The question asked, versioned: the prompt of PoC 0329c/0329d (variant C1). */
    String PROFILE = "clerk-profile-1";

    Reply ask(PageImagePort.PageImage image, int page, List<Suspect> suspects, Set<Integer> asked);

    /** The clerk's answers by suspect id, or not answered with a reason code (never a value). */
    record Reply(boolean answered, Map<Integer, Answer> answers, String reasonCode) {

        public Reply {
            answers = answers == null ? Map.of() : Map.copyOf(answers);
        }

        public static Reply of(Map<Integer, Answer> answers) {
            return new Reply(true, answers, null);
        }

        public static Reply notAnswered(String reasonCode) {
            return new Reply(false, Map.of(), reasonCode);
        }

        @Override
        public String toString() {
            return answered ? "Reply[" + answers.size() + " answers]" : "Reply[not answered " + reasonCode + "]";
        }
    }
}
