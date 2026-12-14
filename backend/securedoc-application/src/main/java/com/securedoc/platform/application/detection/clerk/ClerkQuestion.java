package com.securedoc.platform.application.detection.clerk;

import com.securedoc.platform.application.detection.suspects.SuspectList.Suspect;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Task 0336: the clerk's question and answer as text, apart from any model server (pure). The suspect list is written
 * as PoC 0329c's harness wrote it: one line a suspect, {@code id [x0,y0,x1,y1] characters}, places on the 0-1000 scale
 * of the page, the asked ids marked {@code *}. The answer is read by the adapter ({@code ClerkModelAdapter}).
 */
public final class ClerkQuestion {

    private ClerkQuestion() {
    }

    /** The marked suspect list; "(none)" for a page with no suspect. Places are on the page's 0-1 scale. */
    public static String suspectList(List<Suspect> suspects, Set<Integer> asked) {
        if (suspects.isEmpty()) return "(none)";
        StringBuilder out = new StringBuilder();
        for (Suspect s : suspects) {
            var p = s.place();
            out.append(asked.contains(s.id()) ? '*' : ' ').append(s.id()).append(" [")
                    .append(Math.round(p.left() * 1000)).append(',').append(Math.round(p.top() * 1000)).append(',')
                    .append(Math.round((p.left() + p.width()) * 1000)).append(',')
                    .append(Math.round((p.top() + p.height()) * 1000)).append("] ")
                    .append(s.text().replace('\n', ' ')).append('\n');
        }
        return out.toString().stripTrailing();
    }

    /** The asked ids as the prompt names them: "3, 7, 12". */
    public static String ids(Set<Integer> asked) {
        return new TreeSet<>(asked).stream().map(String::valueOf).collect(Collectors.joining(", "));
    }
}
