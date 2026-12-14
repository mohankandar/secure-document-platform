package com.securedoc.platform.application.detection.service;

import com.securedoc.platform.application.port.out.IdBarcodePort.Region;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.vo.Confidence;
import com.securedoc.platform.domain.finding.DetectionPath;
import com.securedoc.platform.domain.finding.DetectorSource;
import com.securedoc.platform.domain.finding.EntityType;
import com.securedoc.platform.domain.finding.Finding;
import com.securedoc.platform.domain.finding.FindingLocation;
import com.securedoc.platform.domain.finding.FindingOrigin;
import com.securedoc.platform.domain.finding.FindingPlacement;
import com.securedoc.platform.domain.finding.FindingPlacement.How;
import com.securedoc.platform.domain.finding.FindingPlacement.Method;
import com.securedoc.platform.domain.finding.FindingPlacement.Reader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Task 0375 (audit G1, whole-ID-barcode protection; switch {@code securedoc.detection.id-barcode-cover.enabled}, default
 * off): every two-dimensional barcode on an ID page is covered whole. A barcode on a licence or ID card holds the card's
 * number, the holder's name, date of birth and address; covering the printed values leaves all of them readable in it.
 *
 * <p>An ID page is a page with a finding of an ID kind (licence, national ID or passport number), whatever its status:
 * the same rule as the final check's barcode step (task 0379). The barcode's finding takes that kind, so it follows the
 * entity's settings for the card. Each region placed whole is a cover; a region placed only in part (one edge of a PDF417
 * missing, or past the page's edge) goes to a person with its box; a page that could not be looked at goes to a person
 * whole (fail closed). Barcodes on other pages are not looked for.</p>
 */
final class IdBarcodeFindings {

    private static final Logger log = LoggerFactory.getLogger(IdBarcodeFindings.class);

    /** The ID kinds, in the order a page's kind is taken when it has several (a licence first: its back has the code). */
    static final List<EntityType> ID_KINDS = List.of(EntityType.DRIVERS_LICENSE_NUMBER,
            EntityType.NATIONAL_ID_NUMBER, EntityType.PASSPORT_NUMBER);

    /** The stored names of what found the barcode (design chat's answer to A's 23:14 question decides them). */
    static final DetectionPath PATH = DetectionPath.PAGE_CHECK;
    static final Reader READER = Reader.PAGE_CHECK;
    static final String DETECTOR = "id-barcode";
    /** A region placed only in part, and a page that could not be looked at: the reasons a person sees. */
    static final String NOT_WHOLE = "ID_BARCODE_NOT_WHOLE";
    static final String NOT_CHECKED = "ID_BARCODE_NOT_CHECKED";

    private IdBarcodeFindings() {
    }

    /** The pages with an ID kind finding, each with its kind (licence before national ID before passport). */
    static Map<Integer, EntityType> idPages(List<Finding> findings) {
        Map<Integer, EntityType> pages = new TreeMap<>();
        for (Finding finding : findings) {
            int rank = ID_KINDS.indexOf(finding.entityType());
            if (rank < 0) continue;
            pages.merge(finding.location().pageNumber(), finding.entityType(),
                    (a, b) -> ID_KINDS.indexOf(a) <= ID_KINDS.indexOf(b) ? a : b);
        }
        return pages;
    }

    /**
     * The barcode findings of the document's ID pages. {@code regionsOf} looks at the pages; it throws when it cannot, and
     * then every ID page goes to a person.
     */
    static List<Finding> of(Document document, List<Finding> findings,
                            Function<Set<Integer>, Map<Integer, List<Region>>> regionsOf) {
        Map<Integer, EntityType> pages = idPages(findings);
        List<Finding> out = new ArrayList<>();
        if (pages.isEmpty()) return out;
        Map<Integer, List<Region>> found;
        try {
            found = regionsOf.apply(new TreeSet<>(pages.keySet()));
        } catch (RuntimeException notLooked) {
            if (Thread.currentThread().isInterrupted()) throw notLooked;
            log.warn("ID_BARCODE_NOT_CHECKED document={} pages={} reasonCode={}", document.id(), pages.size(),
                    notLooked.getClass().getSimpleName());
            found = Map.of();
        }
        for (Map.Entry<Integer, EntityType> page : pages.entrySet()) {
            List<Region> regions = found.get(page.getKey());
            if (regions == null) {
                out.add(pageForPerson(document, page.getKey(), page.getValue()));
                continue;
            }
            for (Region region : regions) {
                out.add(cover(document, page.getKey(), page.getValue(), region));
            }
            if (!regions.isEmpty()) {
                log.info("ID_BARCODE_COVERED document={} page={} kind={} regions={} notWhole={}", document.id(),
                        page.getKey(), page.getValue(), regions.size(),
                        regions.stream().filter(r -> !r.whole()).count());
            }
        }
        return out;
    }

    private static Finding cover(Document document, int page, EntityType kind, Region region) {
        Finding finding = Finding.create(document.tenantId(), document.id(), kind,
                FindingLocation.withBounds(page, 0, 0, FindingLocation.BoundingBox.of(region.left(), region.top(),
                        region.width(), region.height())),
                Confidence.full(), DetectorSource.of(DETECTOR, region.format()), FindingOrigin.of(PATH, List.of()));
        finding.applyPlacement(region.whole()
                ? FindingPlacement.automatic(READER, Method.PATTERN, How.READER_WORDS)
                : FindingPlacement.forPerson(READER, Method.CHECK, How.NONE, NOT_WHOLE));
        return finding;
    }

    private static Finding pageForPerson(Document document, int page, EntityType kind) {
        Finding finding = Finding.create(document.tenantId(), document.id(), EntityType.UNREAD_PAGE,
                FindingLocation.unlocated(page), Confidence.of(0.0), DetectorSource.of(DETECTOR, kind.name()),
                FindingOrigin.of(DetectionPath.PAGE_CHECK, List.of()));
        finding.applyPlacement(FindingPlacement.forPerson(Reader.PAGE_CHECK, Method.CHECK, How.PAGE, NOT_CHECKED));
        return finding;
    }
}
