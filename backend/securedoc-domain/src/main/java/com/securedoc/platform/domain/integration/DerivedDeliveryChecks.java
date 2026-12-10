package com.securedoc.platform.domain.integration;

import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Task 0310 (R14): how a routed (split) document's destination is asked, so a document is never delivered twice.
 * Destination data, set by the IT Administrator per connection; no code per destination.
 *
 * @param expectContinue ask the destination before sending the body ({@code Expect: 100-continue}), so it can refuse
 *                       before anything is sent; off by default (not every server supports it)
 * @param presence       how to ask whether a document that may have arrived is there; null when not set up
 */
public record DerivedDeliveryChecks(boolean expectContinue, PresenceCheck presence) {

    /** The key the presence path names the document by. */
    public static final String DOCUMENT_ID = "{sourceDerivedDocumentId}";

    /**
     * @param method  GET or HEAD
     * @param path    under the connection's own endpoint, holding {@value DerivedDeliveryChecks#DOCUMENT_ID} once
     * @param present the statuses that mean "the destination has it"
     * @param absent  the statuses that mean a clear "it is not there"; any other answer is unclear
     */
    public record PresenceCheck(String method, String path, List<Integer> present, List<Integer> absent) {
        private static final Pattern PATH = Pattern.compile("/[A-Za-z0-9._~/{}\\-]{0,499}");

        public PresenceCheck {
            method = method == null || method.isBlank() ? "GET" : method.trim().toUpperCase(Locale.ROOT);
            if (!method.equals("GET") && !method.equals("HEAD")) throw new IllegalArgumentException("The presence check asks with GET or HEAD");
            if (path == null || !PATH.matcher(path).matches() || path.contains("..") || path.contains("//")
                    || path.indexOf(DOCUMENT_ID) < 0 || path.indexOf(DOCUMENT_ID) != path.lastIndexOf(DOCUMENT_ID)
                    || path.replace(DOCUMENT_ID, "").contains("{") || path.replace(DOCUMENT_ID, "").contains("}")) {
                throw new IllegalArgumentException("The presence check's path starts with '/', stays under the destination's address and names "
                        + DOCUMENT_ID + " once");
            }
            present = statuses(present, "present");
            absent = statuses(absent, "absent");
            if (present.isEmpty() || absent.isEmpty()) throw new IllegalArgumentException("The presence check needs a 'present' and an 'absent' status");
            for (Integer s : present) {
                if (absent.contains(s)) throw new IllegalArgumentException("A status can't mean both present and absent");
            }
        }

        private static List<Integer> statuses(List<Integer> given, String what) {
            TreeSet<Integer> out = new TreeSet<>();
            for (Integer s : given == null ? List.<Integer>of() : given) {
                if (s == null || s < 200 || s > 499) throw new IllegalArgumentException("A '" + what + "' status is between 200 and 499");
                out.add(s);
            }
            if (out.size() > 10) throw new IllegalArgumentException("At most 10 '" + what + "' statuses");
            return List.copyOf(out);
        }

        /** The path for this document; the id is a server-made id, never a person's text. */
        public String pathFor(String sourceDerivedDocumentId) {
            if (sourceDerivedDocumentId == null || !sourceDerivedDocumentId.matches("[A-Za-z0-9._-]{1,200}")) {
                throw new IllegalArgumentException("A routed document id is not valid");
            }
            return path.replace(DOCUMENT_ID, sourceDerivedDocumentId);
        }
    }

    /** What the destination said. */
    public enum Presence { PRESENT, ABSENT, UNCLEAR, NOT_SET_UP }
}
