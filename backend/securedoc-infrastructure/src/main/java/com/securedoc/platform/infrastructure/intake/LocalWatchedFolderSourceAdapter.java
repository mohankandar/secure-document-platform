package com.securedoc.platform.infrastructure.intake;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import com.securedoc.platform.application.intake.command.UploadContent;
import com.securedoc.platform.application.intake.model.IntakeRejectionCode;
import com.securedoc.platform.application.intake.watched.*;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReaderPort;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileReading;
import com.securedoc.platform.application.intake.watched.trigger.TriggerFileRule;
import com.securedoc.platform.application.port.out.WatchedFolderSourcePort;
import org.springframework.stereotype.Component;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Component
public class LocalWatchedFolderSourceAdapter implements WatchedFolderSourcePort {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(LocalWatchedFolderSourceAdapter.class);
    static final String CLAIM_FILE = ".lexavault-claim.json";

    private final WatchedFolderProperties properties;
    private final ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();

    public LocalWatchedFolderSourceAdapter(WatchedFolderProperties properties) { this.properties = properties; }

    @Override
    public List<WatchedFolderCandidate> discover() {
        if (!enabled()) return List.of();
        Path root = requireAccessibleRoot();
        try {
            try (var stream = Files.list(root)) {
                return stream.filter(Files::isDirectory)
                        .filter(p -> !isReserved(p.getFileName().toString()))
                        .sorted()
                        .map(this::readCandidate)
                        .toList();
            }
        } catch (IOException e) {
            throw new IllegalStateException("Unable to scan watched-folder intake root", e);
        }
    }

    @Override
    public Optional<WatchedFolderCandidate> claim(String sourceReference, WatchedFolderScanLease lease, Instant claimedAt) {
        if (!enabled()) return Optional.empty();
        Objects.requireNonNull(claimedAt, "claimedAt");
        Path verifiedRoot = requireAccessibleRoot();
        Path source = resolveIncomingSource(sourceReference);
        if (!Files.isDirectory(source)) return Optional.empty();
        Path processingRoot = verifiedRoot.resolve(properties.getProcessingDirectory()).normalize();
        Path claimed = processingRoot.resolve(sourceReference).normalize();
        try {
            ensureDirectChildDirectory(processingRoot);
            if (Files.exists(claimed)) return Optional.empty();
            try {
                Files.move(source, claimed, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                // Same-filesystem rename remains the required production deployment model. This fallback keeps
                // LOCAL/dev filesystems usable while still relying on the destination-exists race as the claim.
                Files.move(source, claimed);
            } catch (NoSuchFileException | FileAlreadyExistsException lostRace) {
                return Optional.empty();
            }
            writeClaim(claimed, lease, claimedAt);
            return Optional.of(readCandidate(claimed));
        } catch (IOException e) {
            throw new IllegalStateException("Unable to claim watched-folder intake candidate", e);
        }
    }

    @Override
    public int recoverStaleClaims(WatchedFolderScanLease lease, Duration staleAfter, Instant currentTime) {
        if (!enabled() || lease.fencingToken() <= 0) return 0;
        Objects.requireNonNull(currentTime, "currentTime");
        Path verifiedRoot = requireAccessibleRoot();
        Path processingRoot = verifiedRoot.resolve(properties.getProcessingDirectory()).normalize();
        if (!Files.isDirectory(processingRoot)) return 0;
        long staleMillis = Math.max(1000L, staleAfter == null ? 300000L : staleAfter.toMillis());
        long now = currentTime.toEpochMilli();
        int recovered = 0;
        try (var stream = Files.list(processingRoot)) {
            for (Path claimed : stream.filter(Files::isDirectory).sorted().toList()) {
                Optional<ClaimMarker> marker = readClaim(claimed);
                if (marker.isEmpty()) {
                    // A crash or write failure can occur in the tiny window after the atomic directory move
                    // and before the claim marker is durable. Recover only after the stale timeout.
                    long modifiedAt = Files.getLastModifiedTime(claimed).toMillis();
                    if (!isStale(now, modifiedAt, staleMillis)) continue;
                } else {
                    ClaimMarker current = marker.get();
                    if (current.fencingToken() >= lease.fencingToken()) continue;
                    if (!isStale(now, current.claimedAtEpochMs(), staleMillis)) continue;
                }
                Path target = verifiedRoot.resolve(claimed.getFileName().toString()).normalize();
                if (Files.exists(target)) continue;
                try {
                    Files.move(claimed, target, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(claimed, target);
                } catch (NoSuchFileException | FileAlreadyExistsException lostRace) {
                    continue;
                }
                recovered++;
            }
            return recovered;
        } catch (IOException e) {
            throw new IllegalStateException("Unable to recover stale watched-folder claims", e);
        }
    }

    @Override
    public void applyDisposition(String sourceReference, IntakeDisposition disposition, WatchedFolderScanLease lease) {
        applyDispositionReporting(sourceReference, disposition, lease);
    }

    /** Task 0227: as before, saying where the folder went (only {@code MOVED} takes it out of the incoming root). */
    @Override
    public FolderDisposition applyDispositionReporting(String sourceReference, IntakeDisposition disposition,
                                                       WatchedFolderScanLease lease) {
        if (!enabled()) return FolderDisposition.NOT_APPLIED;
        Path verifiedRoot = requireAccessibleRoot();
        Path source = resolveClaimedSource(sourceReference);
        if (!Files.exists(source)) return FolderDisposition.NOT_APPLIED;

        Optional<ClaimMarker> marker = readClaim(source);
        if (source.startsWith(processingRoot())) {
            if (marker.isEmpty()) {
                // Fail closed for a claimed location with missing/corrupt fencing metadata. Stale recovery
                // will return it to incoming after the configured timeout.
                return FolderDisposition.NOT_APPLIED;
            }
            if (!marker.get().matches(lease)) {
                // Fencing: a stale node must never move a candidate that has been reclaimed by a newer owner.
                return FolderDisposition.NOT_APPLIED;
            }
        }

        try {
            Files.deleteIfExists(source.resolve(CLAIM_FILE));
        } catch (IOException e) {
            throw new IllegalStateException("Unable to finalize watched-folder claim metadata", e);
        }

        boolean archive = disposition == IntakeDisposition.ACCEPTED || disposition == IntakeDisposition.DUPLICATE;
        String behavior = archive ? properties.getAcceptedBehavior() : properties.getRejectedBehavior();
        if (behavior == null || behavior.equalsIgnoreCase("LEAVE")) {
            try {
                restoreToIncoming(source, sourceReference);
            } catch (IOException e) {
                throw new IllegalStateException("Unable to restore watched-folder source after LEAVE disposition", e);
            }
            return FolderDisposition.LEFT;
        }

        Path destinationRoot = verifiedRoot.resolve(archive ? properties.getArchiveDirectory() : properties.getProblemDirectory()).normalize();
        try {
            ensureDirectChildDirectory(destinationRoot);
            Path destination = uniqueDestination(destinationRoot, source.getFileName().toString());
            String normalized = behavior.trim().toUpperCase(Locale.ROOT);
            if (normalized.startsWith("MOVE_")) {
                Files.move(source, destination);
                return FolderDisposition.MOVED;
            }
            if (normalized.startsWith("COPY_")) {
                copyRecursively(source, destination);
                restoreToIncoming(source, sourceReference);
                return FolderDisposition.COPIED;
            }
            return FolderDisposition.NOT_APPLIED;
        } catch (IOException e) {
            throw new IllegalStateException("Unable to apply watched-folder disposition", e);
        }
    }

    @Override
    public void release(String sourceReference, WatchedFolderScanLease lease) {
        if (!enabled()) return;
        Path source = resolveClaimedSource(sourceReference);
        if (!Files.exists(source) || !source.startsWith(processingRoot())) return;
        Optional<ClaimMarker> marker = readClaim(source);
        // Fencing, as for a disposition: only the claim's own owner gives it back.
        if (marker.isEmpty() || !marker.get().matches(lease)) return;
        try {
            Files.deleteIfExists(source.resolve(CLAIM_FILE));
            restoreToIncoming(source, sourceReference);
        } catch (IOException e) {
            throw new IllegalStateException("Unable to release a watched-folder claim", e);
        }
    }

    private WatchedFolderCandidate readCandidate(Path folder) {
        // Task 0293: each drop records the mapping version it was read with (null: the installed default).
        return readDrop(folder).withTriggerMappingVersion(mappingVersion);
    }

    private WatchedFolderCandidate readDrop(Path folder) {
        String sourceReference = folder.getFileName().toString();
        // Hardening (task 0051): a drop is a plain folder of plain files. A link (or a Windows junction) in its place,
        // as its manifest or among its files is never followed: the whole drop is refused.
        if (!isPlain(folder, true)) return rejected(sourceReference, IntakeRejectionCode.UNSUPPORTED_FILE);
        Path trigger;
        try {
            trigger = triggerIn(folder);
        } catch (TwoTriggers two) {
            log.warn("WATCHED_FOLDER_DROP_UNREADABLE drop={} reasonCode={} at=pattern",
                    WatchedFolderDropReference.of(sourceReference), IntakeRejectionCode.MALFORMED_TRIGGER);
            return rejected(sourceReference, IntakeRejectionCode.MALFORMED_TRIGGER);
        } catch (IOException unreadable) {
            return rejected(sourceReference, IntakeRejectionCode.SOURCE_IO_ERROR);
        }
        if (isLinkOrOther(trigger)) return rejected(sourceReference, IntakeRejectionCode.UNSUPPORTED_FILE);
        // Task 0304: a lock-while-writing folder with a marker rule needs no trigger file: no lock left is the signal.
        boolean triggerNeeded = !(rule != null && rule.format() == TriggerFileRule.Format.MARKER
                && rule.readiness().mode() == TriggerFileRule.ReadinessMode.LOCK_WHILE_WRITING);
        boolean triggerThere = Files.isRegularFile(trigger);
        if (triggerNeeded && !triggerThere) {
            return new WatchedFolderCandidate(sourceReference, false, false, null, Map.of(), Map.of(), List.of());
        }
        String waiting;
        try {
            waiting = notReady(folder, sourceReference);
        } catch (IOException unreadable) {
            return rejected(sourceReference, IntakeRejectionCode.SOURCE_IO_ERROR);
        }
        if (waiting != null) {
            // Task 0304: still WAITING_FOR_TRIGGER (LV-INT-030); the reason is in this line only (names, never values).
            log.debug("WATCHED_FOLDER_DROP_WAITING drop={} waiting={}", WatchedFolderDropReference.of(sourceReference), waiting);
            return new WatchedFolderCandidate(sourceReference, false, false, null, Map.of(), Map.of(), List.of());
        }
        if (rule != null && rule.format() != TriggerFileRule.Format.LEXAVAULT_JSON) {
            return readMapped(folder, sourceReference, triggerThere ? trigger : null);
        }
        String triggerName = trigger.getFileName().toString();
        try {
            Map<String,Object> manifest = objectMapper.readValue(Files.readAllBytes(trigger), new TypeReference<>(){});
            Map<String,String> identifiers = caseFields(manifest.get("businessIdentifiers"));
            Map<String,String> metadata = stringMap(manifest.get("metadata"));
            Object sentPriority = manifest.get("priority");
            com.securedoc.platform.domain.pipeline.PipelinePriority priority;
            try {
                priority = com.securedoc.platform.application.intake.CasePriorityService.read(
                        sentPriority == null ? null : sentPriority.toString());
            } catch (com.securedoc.platform.application.exception.ValidationException notAPriority) {
                return rejected(sourceReference, IntakeRejectionCode.MALFORMED_TRIGGER);
            }
            // Task 0104: an entry is a file name, or {"name", "documentId", "replaces"} naming the sender's id for the file
            // and the document it replaces (both optional).
            Map<String, String[]> fileIds = new java.util.HashMap<>();
            List<String> requestedFiles = fileEntries(manifest.get("files"), fileIds);
            List<Path> pdfs;
            if (requestedFiles.isEmpty()) {
                try (var stream = Files.list(folder)) {
                    List<Path> entries = stream.toList();
                    if (entries.stream().anyMatch(LocalWatchedFolderSourceAdapter::isLinkOrOther)) {
                        return rejected(sourceReference, IntakeRejectionCode.UNSUPPORTED_FILE);
                    }
                    pdfs = entries.stream().filter(entry -> isPlain(entry, false))
                            .filter(p -> !p.getFileName().toString().equals(triggerName))
                            .filter(p -> !p.getFileName().toString().equals(CLAIM_FILE))
                            .filter(p -> !readinessFile(p.getFileName().toString()))
                            .sorted().toList();
                }
            } else {
                pdfs = new ArrayList<>();
                for (String name : requestedFiles) {
                    Path p = safeChild(folder, name);
                    if (isLinkOrOther(p) || outside(folder, p)) return rejected(sourceReference, IntakeRejectionCode.UNSUPPORTED_FILE);
                    if (!isPlain(p, false)) return rejected(sourceReference, IntakeRejectionCode.MISSING_FILE);
                    pdfs.add(p);
                }
            }
            if (pdfs.isEmpty()) return rejected(sourceReference, IntakeRejectionCode.NO_DOCUMENTS);
            for (Path p : pdfs) {
                if (!p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                    return rejected(sourceReference, IntakeRejectionCode.UNSUPPORTED_FILE);
                }
            }
            List<WatchedFolderDocument> documents = pdfs.stream()
                    .map(p -> {
                        String[] ids = fileIds.getOrDefault(p.getFileName().toString(), new String[2]);
                        return new WatchedFolderDocument(p.getFileName().toString(), "application/pdf",
                                new PathUploadContent(p), ids[0], ids[1]);
                    })
                    .toList();
            return new WatchedFolderCandidate(sourceReference, true, true, null, identifiers, metadata, documents, priority);
        } catch (Exception e) {
            // Task 0023 C2/#61: keep the real reason; log the drop reference, the code and the type, never the
            // message (it names the folder, a file or an absolute path).
            IntakeRejectionCode code = readFailureCode(e);
            log.warn("WATCHED_FOLDER_DROP_UNREADABLE drop={} reasonCode={} exceptionType={}",
                    WatchedFolderDropReference.of(sourceReference), code, e.getClass().getSimpleName());
            return rejected(sourceReference, code);
        }
    }

    /** Task 0304: a lock left this long is reported once (a sender that died while copying); the drop keeps waiting. */
    static final Duration LOCK_TOO_LONG = Duration.ofHours(24);
    /** Drop and lock already reported as left too long (bounded: cleared when large). */
    private static final Set<String> REPORTED_LOCKS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Task 0304: a completion marker or a lock by the folder's readiness pattern (never a document). */
    private boolean readinessFile(String name) {
        return rule != null && rule.readinessMatches(name);
    }

    /**
     * Task 0304: why a drop whose trigger file is there is not ready yet, or null when it is: {@code marker} (the
     * completion marker is not there), {@code lock} (a lock is left) or {@code settling} (something in the drop
     * changed within the settle time). From names, sizes and times only; no content is read.
     */
    private String notReady(Path folder, String sourceReference) throws IOException {
        if (rule == null) return null;
        TriggerFileRule.Readiness readiness = rule.readiness();
        List<Path> entries;
        try (var stream = Files.list(folder)) {
            entries = stream.filter(p -> !p.getFileName().toString().startsWith(CLAIM_FILE)).toList();
        }
        switch (readiness.mode()) {
            case MANIFEST_AND_MARKER -> {
                if (entries.stream().noneMatch(p -> readinessFile(p.getFileName().toString()))) return "marker";
            }
            case LOCK_WHILE_WRITING -> {
                for (Path p : entries) {
                    if (!readinessFile(p.getFileName().toString())) continue;
                    Instant written = Files.getLastModifiedTime(p, LinkOption.NOFOLLOW_LINKS).toInstant();
                    if (Duration.between(written, Instant.now()).compareTo(LOCK_TOO_LONG) > 0) {
                        if (REPORTED_LOCKS.size() > 10_000) REPORTED_LOCKS.clear();
                        if (REPORTED_LOCKS.add(sourceReference + "|" + p.getFileName() + "|" + written.toEpochMilli())) {
                            log.warn("WATCHED_FOLDER_DROP_WAITING drop={} reasonCode=WAITING_FOR_TRIGGER waiting=lock-too-long",
                                    WatchedFolderDropReference.of(sourceReference));
                        }
                    }
                    return "lock";
                }
            }
            default -> { }
        }
        if (readiness.settleSeconds() > 0) {
            // A name added or removed changes the folder's own time; a file still being written, its own.
            Instant latest = Files.getLastModifiedTime(folder, LinkOption.NOFOLLOW_LINKS).toInstant();
            for (Path p : entries) {
                Instant t = Files.getLastModifiedTime(p, LinkOption.NOFOLLOW_LINKS).toInstant();
                if (t.isAfter(latest)) latest = t;
            }
            if (Duration.between(latest, Instant.now()).getSeconds() < readiness.settleSeconds()) return "settling";
        }
        return null;
    }

    /** Task 0293: more than one file in the drop matches the folder's trigger pattern. */
    private static final class TwoTriggers extends Exception {
        TwoTriggers() { super(null, null, false, false); }
    }

    /**
     * Task 0293: the drop's trigger file. Without a rule, the installed name. With one, the one file matching its
     * pattern (none: a path that does not exist, so the drop waits; two or more: refused).
     */
    private Path triggerIn(Path folder) throws IOException, TwoTriggers {
        if (rule == null) return folder.resolve(properties.getTriggerFileName());
        if (rule.pattern().indexOf('*') < 0) return folder.resolve(rule.pattern());
        List<Path> matching;
        try (var stream = Files.list(folder)) {
            matching = stream.filter(p -> !p.getFileName().toString().equals(CLAIM_FILE))
                    .filter(p -> !p.getFileName().toString().equals(CLAIM_FILE + ".tmp"))
                    .filter(p -> rule.matches(p.getFileName().toString()))
                    .filter(p -> !readinessFile(p.getFileName().toString()))
                    .filter(p -> !isPlain(p, true))
                    .sorted().toList();
        }
        if (matching.size() > 1) throw new TwoTriggers();
        return matching.isEmpty() ? folder.resolve(".lexavault-no-trigger") : matching.get(0);
    }

    /**
     * Task 0293: a customer's own JSON or XML trigger file, or a marker, read through the folder's rule. The rules
     * after reading are today's: listed files must be there, there must be a PDF, every file a PDF. New: when the
     * file lists the drop's files, a PDF it does not name refuses the drop (owner 8 Dec).
     */
    private WatchedFolderCandidate readMapped(Path folder, String sourceReference, Path trigger) {
        try {
            if (trigger != null && Files.size(trigger) > TriggerFileReaderPort.MAX_BYTES) {
                return refusedMapped(sourceReference, IntakeRejectionCode.MALFORMED_TRIGGER, "file");
            }
            byte[] content = rule.format() == TriggerFileRule.Format.MARKER || trigger == null
                    ? new byte[0] : Files.readAllBytes(trigger);
            TriggerFileReading reading = reader.read(rule, content);
            if (reading.isRefused()) return refusedMapped(sourceReference, reading.refusal(), reading.refusedAt());
            String triggerName = trigger == null ? null : trigger.getFileName().toString();
            List<Path> others;
            try (var stream = Files.list(folder)) {
                List<Path> entries = stream.toList();
                if (entries.stream().anyMatch(LocalWatchedFolderSourceAdapter::isLinkOrOther)) {
                    return rejected(sourceReference, IntakeRejectionCode.UNSUPPORTED_FILE);
                }
                others = entries.stream().filter(entry -> isPlain(entry, false))
                        .filter(p -> !p.getFileName().toString().equals(triggerName))
                        .filter(p -> !p.getFileName().toString().equals(CLAIM_FILE))
                        // Task 0304: a completion marker or a lock is never a document.
                        .filter(p -> !readinessFile(p.getFileName().toString()))
                        .sorted().toList();
            }
            Map<String, String[]> fileIds = new HashMap<>();
            List<Path> pdfs;
            if (reading.files() == null) {
                pdfs = others;
            } else {
                pdfs = new ArrayList<>();
                for (TriggerFileReading.ListedFile listed : reading.files()) {
                    Path p = safeChild(folder, listed.name());
                    if (isLinkOrOther(p) || outside(folder, p)) return rejected(sourceReference, IntakeRejectionCode.UNSUPPORTED_FILE);
                    if (!isPlain(p, false)) return rejected(sourceReference, IntakeRejectionCode.MISSING_FILE);
                    if (!pdfs.contains(p)) pdfs.add(p);
                    fileIds.put(p.getFileName().toString(), new String[] {listed.documentId(), listed.replaces()});
                }
                for (Path other : others) {
                    if (other.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf") && !pdfs.contains(other)) {
                        return refusedMapped(sourceReference, IntakeRejectionCode.UNLISTED_FILE, "files");
                    }
                }
            }
            if (pdfs.isEmpty()) return rejected(sourceReference, IntakeRejectionCode.NO_DOCUMENTS);
            for (Path p : pdfs) {
                if (!p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                    return rejected(sourceReference, IntakeRejectionCode.UNSUPPORTED_FILE);
                }
            }
            List<WatchedFolderDocument> documents = pdfs.stream()
                    .map(p -> {
                        String[] ids = fileIds.getOrDefault(p.getFileName().toString(), new String[2]);
                        return new WatchedFolderDocument(p.getFileName().toString(), "application/pdf",
                                new PathUploadContent(p), ids[0], ids[1]);
                    })
                    .toList();
            return new WatchedFolderCandidate(sourceReference, true, true, null, reading.identifiers(), Map.of(),
                    documents, reading.priority(), reading.level(), null);
        } catch (Exception e) {
            IntakeRejectionCode code = readFailureCode(e);
            log.warn("WATCHED_FOLDER_DROP_UNREADABLE drop={} reasonCode={} exceptionType={}",
                    WatchedFolderDropReference.of(sourceReference), code, e.getClass().getSimpleName());
            return rejected(sourceReference, code);
        }
    }

    /** Logged with the drop reference, the code and the setting or field key: never a value. */
    private WatchedFolderCandidate refusedMapped(String sourceReference, IntakeRejectionCode code, String at) {
        log.warn("WATCHED_FOLDER_DROP_UNREADABLE drop={} reasonCode={} at={}",
                WatchedFolderDropReference.of(sourceReference), code, at);
        return rejected(sourceReference, code);
    }

    /** A trigger that is not valid JSON, or a listed file that escapes the drop, is malformed; any other I/O fault is I/O. */
    static IntakeRejectionCode readFailureCode(Exception failure) {
        if (failure instanceof tools.jackson.core.JacksonException
                || failure instanceof IllegalArgumentException
                || failure instanceof InvalidPathException) {
            return IntakeRejectionCode.MALFORMED_TRIGGER;
        }
        if (failure instanceof IOException || failure instanceof UncheckedIOException) {
            return IntakeRejectionCode.SOURCE_IO_ERROR;
        }
        return IntakeRejectionCode.MALFORMED_TRIGGER;
    }

    private void writeClaim(Path folder, WatchedFolderScanLease lease, Instant claimedAt) throws IOException {
        Path marker = folder.resolve(CLAIM_FILE);
        Path temp = folder.resolve(CLAIM_FILE + ".tmp");
        ClaimMarker data = new ClaimMarker(lease.ownerId(), lease.fencingToken(), claimedAt.toEpochMilli());
        Files.write(temp, objectMapper.writeValueAsBytes(data));
        try {
            Files.move(temp, marker, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temp, marker, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private Optional<ClaimMarker> readClaim(Path folder) {
        Path marker = folder.resolve(CLAIM_FILE);
        if (!Files.isRegularFile(marker)) return Optional.empty();
        try {
            return Optional.of(objectMapper.readValue(Files.readAllBytes(marker), ClaimMarker.class));
        } catch (IOException | tools.jackson.core.JacksonException invalid) {
            return Optional.empty();
        }
    }

    private void restoreToIncoming(Path source, String sourceReference) throws IOException {
        Path incoming = requireAccessibleRoot().resolve(sourceReference).normalize();
        if (source.equals(incoming)) return;
        if (Files.exists(incoming)) throw new FileAlreadyExistsException(incoming.toString());
        try {
            Files.move(source, incoming, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(source, incoming);
        }
    }

    private boolean isStale(long authoritativeNow, long claimedAt, long staleMillis) {
        if (claimedAt > authoritativeNow) {
            // R6 markers used a JVM wall clock. A future timestamp on an older fencing generation
            // must not strand the claim forever. Treat impossible future times as stale once the
            // current owner is evaluating an older generation. R7 markers use DB time.
            return true;
        }
        return authoritativeNow - claimedAt >= staleMillis;
    }

    private Path requireAccessibleRoot() {
        Path root = root();
        if (!Files.isDirectory(root) || !Files.isReadable(root)) {
            throw new IllegalStateException("Watched-folder shared root is unavailable");
        }
        return root;
    }

    private void ensureDirectChildDirectory(Path child) throws IOException {
        Path parent = child.getParent();
        if (parent == null || !Files.isDirectory(parent)) {
            throw new NoSuchFileException(child.toString());
        }
        if (Files.exists(child)) {
            if (!Files.isDirectory(child)) throw new NotDirectoryException(child.toString());
            return;
        }
        try {
            Files.createDirectory(child);
        } catch (FileAlreadyExistsException concurrentCreate) {
            if (!Files.isDirectory(child)) throw concurrentCreate;
        }
    }

    private WatchedFolderCandidate rejected(String sourceReference, IntakeRejectionCode code) {
        return new WatchedFolderCandidate(sourceReference, true, false, code, Map.of(), Map.of(), List.of());
    }

    /** Task 0061: a field's value is a text, an address or a list of them. */
    private Map<String,String> caseFields(Object value) {
        if (!(value instanceof Map<?,?> map)) return Map.of();
        Map<String,String> result = new LinkedHashMap<>();
        map.forEach((k,v) -> {
            String text = v == null ? null : com.securedoc.platform.infrastructure.casefields.CaseFieldJson.text(
                    objectMapper.valueToTree(v));
            if (k != null && text != null) result.put(k.toString(), text);
        });
        return result;
    }

    private Map<String,String> stringMap(Object value) {
        if (!(value instanceof Map<?,?> map)) return Map.of();
        Map<String,String> result = new LinkedHashMap<>();
        map.forEach((k,v) -> { if (k != null && v != null) result.put(k.toString(), v.toString()); });
        return result;
    }

    /**
     * Task 0104: the manifest's {@code files}: names, or objects with {@code name} and the optional {@code documentId}
     * and {@code replaces}. An object without a name is malformed.
     */
    private List<String> fileEntries(Object value, Map<String, String[]> ids) {
        if (!(value instanceof Collection<?> c)) return List.of();
        List<String> names = new ArrayList<>();
        for (Object entry : c) {
            if (entry == null) continue;
            if (entry instanceof Map<?, ?> m) {
                Object name = m.get("name");
                if (name == null || name.toString().isBlank()) throw new IllegalArgumentException("A listed file has no name");
                names.add(name.toString());
                ids.put(Paths.get(name.toString()).getFileName().toString(), new String[] {
                        m.get("documentId") == null ? null : m.get("documentId").toString(),
                        m.get("replaces") == null ? null : m.get("replaces").toString()});
            } else if (!entry.toString().isBlank()) {
                names.add(entry.toString());
            }
        }
        return names;
    }

    /** A plain folder or file: not a link, a junction or anything else, and not followed to find out. */
    private static boolean isPlain(Path path, boolean folder) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return folder ? attributes.isDirectory() : attributes.isRegularFile();
        } catch (IOException missing) {
            return false;
        }
    }

    /** A listed file in a sub-folder that is a link: where it really is lies outside the drop. */
    private static boolean outside(Path folder, Path file) {
        try {
            return Files.exists(file, LinkOption.NOFOLLOW_LINKS) && !file.toRealPath().startsWith(folder.toRealPath());
        } catch (IOException unreadable) {
            return true;
        }
    }

    private static boolean isLinkOrOther(Path path) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return attributes.isSymbolicLink() || attributes.isOther();
        } catch (IOException missing) {
            return false;
        }
    }

    private Path safeChild(Path folder, String name) {
        Path p = folder.resolve(name).normalize();
        if (!p.startsWith(folder.normalize())) throw new IllegalArgumentException("Invalid manifest file path");
        return p;
    }

    private Path root() { return rootOverride != null ? rootOverride : Paths.get(properties.getRootPath()).toAbsolutePath().normalize(); }
    private Path processingRoot() { return root().resolve(properties.getProcessingDirectory()).normalize(); }

    private Path resolveIncomingSource(String ref) {
        validateSourceReference(ref);
        Path p = root().resolve(ref).normalize();
        if (!p.startsWith(root())) throw new IllegalArgumentException("Invalid watched source reference");
        return p;
    }

    private Path resolveClaimedSource(String ref) {
        validateSourceReference(ref);
        Path processing = processingRoot().resolve(ref).normalize();
        if (processing.startsWith(processingRoot()) && Files.exists(processing)) return processing;
        return resolveIncomingSource(ref);
    }

    private void validateSourceReference(String ref) {
        if (ref == null || ref.isBlank() || ref.contains("/") || ref.contains("\\")) {
            throw new IllegalArgumentException("Invalid watched source reference");
        }
    }

    private boolean isReserved(String name) {
        return name.equals(properties.getProcessingDirectory())
                || name.equals(properties.getArchiveDirectory())
                || name.equals(properties.getProblemDirectory());
    }

    private Path uniqueDestination(Path root, String name) {
        Path target = root.resolve(name);
        if (!Files.exists(target)) return target;
        return root.resolve(name + "-" + System.currentTimeMillis());
    }

    private void copyRecursively(Path source, Path destination) throws IOException {
        if (!isPlain(source, true)) return;
        try (var paths = Files.walk(source)) {
            for (Path p : paths.toList()) {
                Path relative = source.relativize(p);
                Path dest = destination.resolve(relative);
                // Hardening (task 0051): a link or junction in a drop is never followed into the copy (it is left out).
                if (isPlain(p, true)) Files.createDirectories(dest);
                else if (isPlain(p, false)) {
                    Files.createDirectories(dest.getParent());
                    Files.copy(p, dest, LinkOption.NOFOLLOW_LINKS);
                }
            }
        }
    }

    public static final class ClaimMarker {
        private String ownerId;
        private long fencingToken;
        private long claimedAtEpochMs;

        public ClaimMarker() {}
        public ClaimMarker(String ownerId, long fencingToken, long claimedAtEpochMs) {
            this.ownerId = ownerId;
            this.fencingToken = fencingToken;
            this.claimedAtEpochMs = claimedAtEpochMs;
        }
        public String ownerId() { return ownerId; }
        public long fencingToken() { return fencingToken; }
        public long claimedAtEpochMs() { return claimedAtEpochMs; }
        public String getOwnerId() { return ownerId; }
        public long getFencingToken() { return fencingToken; }
        public long getClaimedAtEpochMs() { return claimedAtEpochMs; }
        public void setOwnerId(String ownerId) { this.ownerId = ownerId; }
        public void setFencingToken(long fencingToken) { this.fencingToken = fencingToken; }
        public void setClaimedAtEpochMs(long claimedAtEpochMs) { this.claimedAtEpochMs = claimedAtEpochMs; }
        boolean matches(WatchedFolderScanLease lease) {
            return Objects.equals(ownerId, lease.ownerId()) && fencingToken == lease.fencingToken();
        }
    }

    private static final class PathUploadContent implements UploadContent {
        private final Path path;
        PathUploadContent(Path path){this.path=path;}
        @Override public InputStream openStream(){
            try { return Files.newInputStream(path); }
            catch(IOException e){ throw new UncheckedIOException(e); }
        }
        @Override public long contentLength(){
            try { return Files.size(path); }
            catch(IOException e){ throw new UncheckedIOException(e); }
        }
    }

    /** Task 0274: an entity's own folder (null: the installed folder from the settings). */
    private Path rootOverride;

    /** Task 0274: the same engine on an entity's own folder: trigger name, sub-folders and drop handling as installed. */
    public static LocalWatchedFolderSourceAdapter forRoot(WatchedFolderProperties properties, Path root) {
        LocalWatchedFolderSourceAdapter adapter = new LocalWatchedFolderSourceAdapter(properties);
        adapter.rootOverride = root.toAbsolutePath().normalize();
        return adapter;
    }

    /** Task 0293: the folder's trigger file rule and its version (null rule: the installed default). */
    private TriggerFileRule rule;
    private Integer mappingVersion;
    private TriggerFileReaderPort reader;

    /** Task 0293: an entity's folder read with its own trigger file rule (null: as installed). */
    public static LocalWatchedFolderSourceAdapter forRoot(WatchedFolderProperties properties, Path root,
                                                          TriggerFileRule rule, Integer mappingVersion,
                                                          TriggerFileReaderPort reader) {
        LocalWatchedFolderSourceAdapter adapter = forRoot(properties, root);
        if (rule != null && rule.format() != TriggerFileRule.Format.LEXAVAULT_JSON && reader == null) {
            throw new IllegalArgumentException("A mapped trigger file needs a reader");
        }
        adapter.rule = rule;
        adapter.mappingVersion = rule == null ? null : mappingVersion;
        adapter.reader = reader;
        return adapter;
    }

    /** The installed folder follows its own switch; an entity's folder is read only when the per-entity switch is on. */
    private boolean enabled() {
        return rootOverride != null || properties.isEnabled();
    }
}
