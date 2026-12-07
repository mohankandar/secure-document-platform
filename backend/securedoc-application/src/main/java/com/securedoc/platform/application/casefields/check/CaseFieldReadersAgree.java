package com.securedoc.platform.application.casefields.check;

import com.securedoc.platform.application.detection.ownlabel.PageWord;
import com.securedoc.platform.application.detection.ownlabel.PageWords;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.TextExtractionPort;
import com.securedoc.platform.application.port.out.TextExtractionPort.PageText;
import com.securedoc.platform.application.reading.ReadingEngine;
import com.securedoc.platform.application.reading.ReadingScope;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.document.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Task 0264 (owner 6 Dec 18:06, F-c; design chat 18:42, option 1): a value the field check read only from a scan may
 * fill in the case ("Use printed value") only when both readers read exactly the same characters at that place. When
 * the field check opens, the page of the document's original is read again by OCR with the Python reading and with the
 * standard reading. They agree when each reading has the value's letters and digits, exactly (nothing folded, the
 * separators between them aside), as one run of words on one row, and the two runs' boxes overlap.
 * <p>Fail closed: a page the Python reading did not read itself (the reading service fell back), a reading that failed,
 * a page without word boxes or a value not found by both is "not agreed". Only answers are kept (per document, page and
 * a hash of the value, in memory); a failed reading is asked again next time. No value or page text is logged.
 */
public final class CaseFieldReadersAgree {
    private static final Logger log = LoggerFactory.getLogger(CaseFieldReadersAgree.class);
    /** A value read as more words than this is not looked for (fail closed). */
    static final int MAX_WORDS = 6;
    static final int KEPT_ANSWERS = 512;

    private final ArtifactRepository artifacts;
    private final StoragePort storage;
    private final TextExtractionPort extraction;
    private final Map<String, Boolean> answers = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > KEPT_ANSWERS;
        }
    };

    public CaseFieldReadersAgree(ArtifactRepository artifacts, StoragePort storage, TextExtractionPort extraction) {
        this.artifacts = Objects.requireNonNull(artifacts);
        this.storage = Objects.requireNonNull(storage);
        this.extraction = Objects.requireNonNull(extraction);
    }

    /** True only when both readers read {@code value}'s characters exactly at one place of {@code page}. */
    public boolean agree(Document document, Integer page, String value) {
        String target = characters(value);
        if (document == null || page == null || page < 1 || target.isEmpty()) return false;
        String key = document.id() + "/" + page + "/" + hash(value);
        synchronized (answers) {
            Boolean known = answers.get(key);
            if (known != null) return known;
        }
        Optional<Boolean> answer = compare(document, page, target);
        answer.ifPresent(a -> {
            synchronized (answers) {
                answers.put(key, a);
            }
        });
        return answer.orElse(false);
    }

    private Optional<Boolean> compare(Document document, int page, String target) {
        Optional<PageText> python = read(document, page, ReadingEngine.PYTHON);
        if (python.isEmpty()) return Optional.empty();
        Optional<PageText> standard = read(document, page, ReadingEngine.STANDARD);
        if (standard.isEmpty()) return Optional.empty();
        List<Box> a = places(python.get(), target);
        List<Box> b = places(standard.get(), target);
        boolean agree = a.stream().anyMatch(x -> b.stream().anyMatch(x::overlaps));
        log.info("CASE_FIELD_CHECK_READERS document={} page={} python={} standard={} agree={}", document.id(), page,
                a.size(), b.size(), agree);
        return Optional.of(agree);
    }

    /** One page of the original read by OCR with {@code engine}; empty when it failed or was read another way. */
    private Optional<PageText> read(Document document, int page, ReadingEngine engine) {
        Optional<Artifact> original = artifacts.findByDocumentIdAndTenantId(document.id(), document.tenantId()).stream()
                .filter(a -> a.artifactType() == ArtifactType.ORIGINAL && a.isAvailable() && a.storageReference() != null)
                .findFirst();
        if (original.isEmpty()) return unread(document, page, engine, "NO_ORIGINAL");
        try (InputStream in = storage.retrieve(original.get().storageReference())) {
            ReadingScope.Tracked<TextExtractionPort.TextExtractionOutput> read = ReadingScope.tracked(engine,
                    () -> extraction.extractByOcr(in, document.mimeType().value(), Set.of(page)));
            if (read.fellBack()) return unread(document, page, engine, "FELL_BACK");
            Optional<PageText> text = read.result().pages().stream().filter(p -> p.pageNumber() == page).findFirst();
            return text.isPresent() ? text : unread(document, page, engine, "NO_PAGE");
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return unread(document, page, engine, e.getClass().getSimpleName());
        }
    }

    private static Optional<PageText> unread(Document document, int page, ReadingEngine engine, String reason) {
        log.info("CASE_FIELD_CHECK_READERS_UNREAD document={} page={} reading={} reason={}", document.id(), page, engine,
                reason);
        return Optional.empty();
    }

    /** A box as fractions of the page. */
    record Box(double left, double top, double right, double bottom) {
        boolean overlaps(Box o) {
            return left < o.right && o.left < right && top < o.bottom && o.top < bottom;
        }
    }

    /**
     * Where {@code target}'s characters stand on the page: runs of up to {@link #MAX_WORDS} words on one row whose letters
     * and digits, joined, are exactly {@code target}. None when the page has no word boxes.
     */
    static List<Box> places(PageText page, String target) {
        PageWords read = PageWords.fromPageText(page);
        List<Box> out = new ArrayList<>();
        if (!read.boxesKnown()) return out;
        List<PageWord> words = read.words();
        for (int i = 0; i < words.size(); i++) {
            PageWord first = words.get(i);
            StringBuilder joined = new StringBuilder();
            double left = first.left(), top = first.top(), right = first.left() + first.width(),
                    bottom = first.top() + first.height();
            for (int j = i; j < words.size() && j < i + MAX_WORDS; j++) {
                PageWord w = words.get(j);
                if (j > i && !sameRow(first, w)) break;
                joined.append(characters(w.text()));
                if (!target.startsWith(joined.toString())) break;
                left = Math.min(left, w.left());
                top = Math.min(top, w.top());
                right = Math.max(right, w.left() + w.width());
                bottom = Math.max(bottom, w.top() + w.height());
                if (joined.length() == target.length()) {
                    out.add(new Box(left, top, right, bottom));
                    break;
                }
            }
        }
        return out;
    }

    private static boolean sameRow(PageWord a, PageWord b) {
        double centre = b.top() + b.height() / 2;
        return centre > a.top() && centre < a.top() + a.height();
    }

    /** The letters and digits of a value, in order, as read: nothing folded. */
    static String characters(String value) {
        if (value == null) return "";
        StringBuilder out = new StringBuilder();
        value.codePoints().filter(Character::isLetterOrDigit).forEach(out::appendCodePoint);
        return out.toString();
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
