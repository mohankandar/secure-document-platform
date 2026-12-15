package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.pipeline.PageBatchFiles;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.FindingLocation.BoundingBox;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * W10 (ssn-named-kind-quote; C's look 14 Dec 16:15, design chat 16:41): where detection let an SSN-shaped business
 * number go, carried to the final check as data. Per release only its page, its box on Find's reading, its kind and the
 * detector that held it: never the value, its digits or a hash of them (a hash of 9 digits can be reversed by trying
 * every value). The final check takes the digits from the original's page at that box.
 */
public final class ReleasedValues {
    private ReleasedValues() {
    }

    /** One release: a value detection held for want of its own label and the text AI proved a business number. */
    public record Release(int page, EntityType kind, BoundingBox box, String detector) {
        public Release {
            if (page < 1) throw new IllegalArgumentException("page");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(box, "box");
            detector = detector == null ? "" : detector;
        }
    }

    private static final int FORMAT = 0x4C565231;

    public static void write(DataOutputStream out, List<Release> releases) throws IOException {
        out.writeInt(FORMAT);
        out.writeInt(releases.size());
        for (Release r : releases) {
            out.writeInt(r.page());
            PageBatchFiles.writeText(out, r.kind().name());
            out.writeDouble(r.box().left());
            out.writeDouble(r.box().top());
            out.writeDouble(r.box().width());
            out.writeDouble(r.box().height());
            PageBatchFiles.writeText(out, r.detector());
        }
    }

    public static List<Release> read(DataInputStream in) throws IOException {
        if (in.readInt() != FORMAT) throw new IOException("Unknown released values format");
        int count = in.readInt();
        if (count < 0 || count > 100_000) throw new IOException("Invalid count");
        List<Release> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int page = in.readInt();
            EntityType kind = EntityType.valueOf(PageBatchFiles.readText(in));
            BoundingBox box = BoundingBox.of(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble());
            out.add(new Release(page, kind, box, PageBatchFiles.readText(in)));
        }
        return List.copyOf(out);
    }
}
