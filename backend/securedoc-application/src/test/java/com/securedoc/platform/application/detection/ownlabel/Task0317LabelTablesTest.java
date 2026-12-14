package com.securedoc.platform.application.detection.ownlabel;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Task 0317: the label tables moved from code to the language pack give the same phrases, each with the same kinds, in
 * the same order. Order counts only between phrases of different length or different kinds (the longest label wins; of
 * equal length the first kind in the enum's order), so within a run of the same length and kinds any order is the same
 * table. Compared with {@code detection/kindlabels-before-0317.txt}, written from the code tables before the move.
 */
class Task0317LabelTablesTest {

    private record Row(String words, String kinds) {
    }

    @Test
    void thePackGivesTheSameLabelTableAsTheCodeDid() throws Exception {
        List<Row> before = before();
        List<Row> now = new ArrayList<>();
        for (KindLabels.Phrase p : KindLabels.ALL) {
            TreeSet<String> kinds = new TreeSet<>();
            p.kinds().forEach(k -> kinds.add(k.name()));
            now.add(new Row(String.join(" ", p.words()), String.join(",", kinds)));
        }
        assertEquals(before.size(), now.size(), "every phrase, once");
        assertEquals(runs(before), runs(now), "same phrases and kinds, in the same runs of length and kinds");
    }

    /** Each run of rows with the same length and kinds, as a sorted set of its phrases, in order. */
    private static List<String> runs(List<Row> rows) {
        List<String> out = new ArrayList<>();
        TreeSet<String> run = new TreeSet<>();
        String runKey = null;
        for (Row r : rows) {
            String key = r.words().split(" ").length + "|" + r.kinds();
            if (!key.equals(runKey)) {
                if (runKey != null) out.add(runKey + " " + run);
                run = new TreeSet<>();
                runKey = key;
            }
            run.add(r.words());
        }
        if (runKey != null) out.add(runKey + " " + run);
        return out;
    }

    private static List<Row> before() throws Exception {
        var in = Task0317LabelTablesTest.class.getResourceAsStream("/detection/kindlabels-before-0317.txt");
        assertNotNull(in);
        List<Row> rows = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line = r.readLine(); line != null; line = r.readLine()) {
                if (line.startsWith("#") || line.isEmpty()) continue;
                String[] parts = line.split("\t", -1);
                rows.add(new Row(parts[0], parts[1]));
            }
        }
        return rows;
    }
}
