package com.securedoc.platform.api.protection;

import com.documentplatform.crypto.CustomerId;
import com.documentplatform.crypto.KeyService;
import com.documentplatform.crypto.envelope.StreamCipher;
import com.documentplatform.fields.values.FieldValues;
import com.securedoc.platform.api.config.CaseFieldConfig;
import com.securedoc.platform.application.service.AuditService;
import com.securedoc.platform.domain.audit.AuditAction;
import com.securedoc.platform.domain.identity.ActorId;
import com.securedoc.platform.domain.identity.CorrelationId;
import com.securedoc.platform.domain.identity.TenantId;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.PrintStream;
import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/**
 * {@code --rewrap-keys}: after the wrapping key is rotated, wraps every key LexaVault keeps under the customer's
 * wrapping key again with the newest version: each stored file's data key ({@link StoredFileRewrap}) and each case-field
 * record's data key ({@link CaseFieldRewrap}). Writes one audit record per entity with the counts, says the oldest key
 * version still in use (the highest the key service's minimum may be raised to), then ends. The app's own settings are
 * used; the process takes no work. Exit code 0 every key on the newest version, 2 refused, 1 stopped or something still
 * on an older version (run it again: it takes only what is still old). See docs/install/KEY_SERVICE.md, "Rotation".
 */
@Component
public class RewrapKeysCommand implements ApplicationRunner {
    public static final String OPTION = "rewrap-keys";
    private static final ActorId SYSTEM = ActorId.of(new UUID(0, 0));

    private final ObjectProvider<KeyService> keys;
    private final ObjectProvider<StreamCipher> ciphers;
    private final ObjectProvider<CustomerId> customers;
    private final ObjectProvider<CaseFieldConfig.Parts> caseFields;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ConfigurableApplicationContext context;

    public RewrapKeysCommand(ObjectProvider<KeyService> keys, ObjectProvider<StreamCipher> ciphers,
                             ObjectProvider<CustomerId> customers, ObjectProvider<CaseFieldConfig.Parts> caseFields,
                             JdbcTemplate jdbc, AuditService audit, ConfigurableApplicationContext context) {
        this.keys = keys;
        this.ciphers = ciphers;
        this.customers = customers;
        this.caseFields = caseFields;
        this.jdbc = jdbc;
        this.audit = audit;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments arguments) {
        if (!arguments.containsOption(OPTION)) return;
        int exit;
        try {
            exit = rewrap(System.out, System.err);
        } catch (RuntimeException failed) {
            // The cause can hold database or key service details; only its kind is shown.
            System.err.println("FAILED: " + failed.getClass().getSimpleName());
            exit = 1;
        }
        int code = exit;
        System.exit(SpringApplication.exit(context, () -> code));
    }

    int rewrap(PrintStream out, PrintStream err) {
        KeyService keyService = keys.getIfUnique();
        StreamCipher cipher = ciphers.getIfUnique();
        CustomerId customer = customers.getIfUnique();
        CaseFieldConfig.Parts parts = caseFields.getIfUnique();
        if (keyService == null || cipher == null || customer == null || parts == null) {
            err.println("REFUSED: no key service is set up, so nothing is wrapped with the customer's key.");
            return 2;
        }
        StoredFileRewrap files = new StoredFileRewrap(jdbc, keyService, cipher);
        CaseFieldRewrap fields = new CaseFieldRewrap(jdbc, keyService, customer,
                new FieldValues(customer, parts.fields(), parts.values(), keyService, Clock.systemUTC()));
        StoredFileRewrap.Result fileResult = files.run();
        boolean filesEnded = fileResult.stoppedBy() != null || fileResult.failedWith() != null;
        StoredFileRewrap.Result fieldResult = filesEnded
                ? new StoredFileRewrap.Result(java.util.Map.of(), null, null) : fields.run();
        // What was done is recorded however the run ended.
        audit(fileResult, fieldResult);
        String line = "files " + words(fileResult.total()) + "; caseFieldRecords " + words(fieldResult.total());
        String failedWith = fileResult.failedWith() != null ? fileResult.failedWith() : fieldResult.failedWith();
        if (failedWith != null) {
            err.println("FAILED: " + failedWith + ", " + line + ". Run the command again; it takes only what is still old.");
            return 1;
        }
        var stoppedBy = fileResult.stoppedBy() != null ? fileResult.stoppedBy() : fieldResult.stoppedBy();
        if (stoppedBy != null) {
            err.println("STOPPED: " + stoppedBy.name() + ", " + line
                    + ". Make the key service reachable and run the command again; it takes only what is still old.");
            return 1;
        }
        int newest = keyService.wrappingKey(customer).latest();
        OptionalInt oldest = min(files.oldestInUse(), fields.oldestInUse());
        String versions = " OLDEST_KEY_VERSION_IN_USE=" + (oldest.isPresent() ? oldest.getAsInt() : newest)
                + " NEWEST_KEY_VERSION=" + newest;
        if (oldest.isPresent() && oldest.getAsInt() < newest) {
            err.println("NOT_ALL_REWRAPPED: " + line + "." + versions + ". Raise the key service's minimum only up to the"
                    + " oldest version in use; the keys still on older versions can't be rewrapped (their version is"
                    + " switched off or their record is not valid) until IT has looked at them.");
            return 1;
        }
        out.println("DONE: " + line + "." + versions + ". Every key LexaVault keeps is on the newest version; the key"
                + " service's minimum may be raised up to it (KEY_SERVICE.md, Rotation).");
        return 0;
    }

    private void audit(StoredFileRewrap.Result files, StoredFileRewrap.Result fields) {
        CorrelationId correlation = CorrelationId.generate();
        Set<TenantId> entities = new LinkedHashSet<>(files.perEntity().keySet());
        entities.addAll(fields.perEntity().keySet());
        for (TenantId entity : entities) {
            audit.recordSuccess(entity, SYSTEM, AuditAction.KEYS_REWRAPPED, "Tenant", entity.value().toString(), correlation,
                    "Keys wrapped again with the newest key version. Stored files: "
                            + words(files.perEntity().getOrDefault(entity, StoredFileRewrap.Counts.NONE))
                            + ". Case field records: "
                            + words(fields.perEntity().getOrDefault(entity, StoredFileRewrap.Counts.NONE)));
        }
    }

    private static String words(StoredFileRewrap.Counts counts) {
        return "rewrapped=" + counts.rewrapped() + " changedMeanwhile=" + counts.changedMeanwhile() + " notRewrapped="
                + counts.notRewrapped();
    }

    private static OptionalInt min(OptionalInt a, OptionalInt b) {
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        return OptionalInt.of(Math.min(a.getAsInt(), b.getAsInt()));
    }
}
