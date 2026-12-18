package com.securedoc.platform.application.vision;

import com.securedoc.platform.application.exception.NotFoundException;
import com.securedoc.platform.application.port.out.ArtifactRepository;
import com.securedoc.platform.application.port.out.PageImagePort;
import com.securedoc.platform.application.port.out.StoragePort;
import com.securedoc.platform.application.port.out.VisionModelPort;
import com.securedoc.platform.domain.artifact.Artifact;
import com.securedoc.platform.domain.artifact.ArtifactType;
import com.securedoc.platform.domain.business.VisionSettings;
import com.securedoc.platform.domain.document.Document;
import com.securedoc.platform.domain.error.LvErrorCode;
import com.securedoc.platform.domain.vision.VisionPageResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * Task 0064: reads one routed page with the vision model. The page image and the model's answer live in memory only.
 * A page that cannot be read is a result (it goes to a person); only a missing or unreadable original is a failure.
 */
public final class VisionPageReader {
    private static final Logger log = LoggerFactory.getLogger(VisionPageReader.class);

    private final ArtifactRepository artifacts;
    private final StoragePort storage;
    private final PageImagePort images;
    private final VisionModelPort model;

    /**
     * Task 0092: the model often takes the numbers of a check's line for one another. Where the line's shape is found, its
     * two numbers stand for what the model said at those places; everything else the model said stays.
     */
    private VisionPageResult withCheckLines(VisionPageResult result,
                                            com.securedoc.platform.domain.artifact.ArtifactStorageReference original,
                                            java.util.Set<VisionPageResult.Kind> asked) throws IOException {
        java.util.List<PageImagePort.CheckLine> lines;
        try (InputStream content = storage.retrieve(original)) {
            lines = images.checkLines(content, result.page());
        }
        return lines.isEmpty() ? result : withCheckLines(result, lines).onlyOf(asked);
    }

    static VisionPageResult withCheckLines(VisionPageResult result, java.util.List<PageImagePort.CheckLine> lines) {
        java.util.List<VisionPageResult.Item> items = new java.util.ArrayList<>();
        for (VisionPageResult.Item item : result.items()) {
            boolean bank = item.kind() == VisionPageResult.Kind.BANK_ACCOUNT || item.kind() == VisionPageResult.Kind.ROUTING_NUMBER;
            if (!bank || lines.stream().noneMatch(l -> inside(item.box(), l.routing()) || inside(item.box(), l.account()))) items.add(item);
        }
        for (PageImagePort.CheckLine line : lines) {
            items.add(new VisionPageResult.Item(VisionPageResult.Kind.ROUTING_NUMBER, line.routing(), true));
            items.add(new VisionPageResult.Item(VisionPageResult.Kind.BANK_ACCOUNT, line.account(), true));
        }
        return result.withItems(items); // task 0190: keeps a page read in part as it is
    }

    /**
     * Task 0164 (owner D8): the model read the image turned upright; its boxes are put back on the page as it is.
     */
    public static VisionPageResult onPage(VisionPageResult result, PageImagePort.PageImage image) {
        if (!result.read() || image.turn() == null || !image.turn().turned()) return result;
        java.util.List<VisionPageResult.Item> items = new java.util.ArrayList<>(result.items().size());
        for (VisionPageResult.Item item : result.items()) {
            items.add(item.withBox(image.onPage(item.box())));
        }
        // Task 0249: the looped items are put back on the page too, so the final check meets them at their covers.
        java.util.List<VisionPageResult.Item> looped = new java.util.ArrayList<>(result.looped().size());
        for (VisionPageResult.Item item : result.looped()) {
            looped.add(item.withBox(image.onPage(item.box())));
        }
        return result.withItems(items).withLooped(looped); // task 0190: keeps a page read in part as it is
    }

    /** Nearly all of the first lies in the second, so dropping the first uncovers nothing. */
    private static boolean inside(com.securedoc.platform.domain.finding.FindingLocation.BoundingBox item, com.securedoc.platform.domain.finding.FindingLocation.BoundingBox place) {
        double w = Math.min(item.left() + item.width(), place.left() + place.width()) - Math.max(item.left(), place.left());
        double h = Math.min(item.top() + item.height(), place.top() + place.height()) - Math.max(item.top(), place.top());
        return w > 0 && h > 0 && w >= 0.85 * item.width() && h >= 0.5 * item.height();
    }

    public VisionPageReader(ArtifactRepository artifacts, StoragePort storage, PageImagePort images,
                            VisionModelPort model) {
        this.artifacts = Objects.requireNonNull(artifacts);
        this.storage = Objects.requireNonNull(storage);
        this.images = Objects.requireNonNull(images);
        this.model = Objects.requireNonNull(model);
    }

    /** The page read for the {@code asked} kinds only ({@link VisionModelPort#read}); a check line's too. */
    public VisionPageResult read(Document document, VisionSettings settings, java.util.Set<VisionPageResult.Kind> asked,
                                 int page) {
        if (!settings.enabled()) return VisionPageResult.notRead(page, null, "VISION_OFF");
        Artifact original = artifacts.findByDocumentIdAndTenantId(document.id(), document.tenantId()).stream()
                .filter(a -> a.artifactType() == ArtifactType.ORIGINAL && a.isAvailable())
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Original artifact for document",
                        document.id().toString(), LvErrorCode.PRC_007));
        long started = System.nanoTime();
        InputStream content = storage.retrieve(original.storageReference());
        VisionPageResult result;
        try (content) {
            PageImagePort.PageImage image = images.render(content, page, VisionModelPort.IMAGE_LONG_SIDE);
            result = onPage(model.read(image, page, asked), image);
            if (result.read()) result = withCheckLines(result, original.storageReference(), asked);
        } catch (IOException | RuntimeException notRendered) {
            if (Thread.currentThread().isInterrupted()) {
                // The server is stopping: nothing is known about the page, so nothing is recorded about it.
                throw new IllegalStateException("Vision page reading was interrupted");
            }
            log.warn("VISION_PAGE_NOT_RENDERED document={} page={} type={}", document.id(), page,
                    notRendered.getClass().getSimpleName());
            result = VisionPageResult.notRead(page, LvErrorCode.PRC_006.code(), "PAGE_NOT_PREPARED");
        }
        // Page number, counts and codes only.
        log.info("VISION_PAGE_{} document={} page={} items={} incomplete={} reasonCode={} code={} durationMs={}",
                result.read() ? "READ" : "NOT_READ", document.id(), page, result.items().size(), result.incomplete(),
                result.reason(), result.code(), (System.nanoTime() - started) / 1_000_000L);
        return result;
    }
}
