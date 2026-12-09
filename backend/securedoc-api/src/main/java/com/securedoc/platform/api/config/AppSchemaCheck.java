package com.securedoc.platform.api.config;

import com.securedoc.platform.api.config.AppSchemaCompatibility.ChangeSetKey;
import com.securedoc.platform.api.config.AppSchemaCompatibility.Result;
import com.securedoc.platform.api.config.AppSchemaCompatibility.Verdict;
import liquibase.changelog.ChangeLogParameters;
import liquibase.changelog.ChangeSet;
import liquibase.changelog.DatabaseChangeLog;
import liquibase.integration.spring.SpringLiquibase;
import liquibase.parser.ChangeLogParserFactory;
import liquibase.resource.ClassLoaderResourceAccessor;
import liquibase.resource.ResourceAccessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Task 0276 (design chat 7 Dec 03:52): at start, this release refuses a database whose app tables do not fit it
 * ({@link AppSchemaCompatibility}): older (run the schema step), or newer by a contract step. A newer schema whose extra
 * changesets are all labelled {@code expand} is accepted: that is what lets the release before run during a patch of
 * one server at a time. Fail closed: when the database's history cannot be read, the app does not start.
 *
 * <p>The app's everyday account reads four columns of {@code databasechangelog} (id, author, filename, labels), granted
 * by the schema step's {@code --runtime-user} (task 0276; before it, task 0114 gave that table no right at all).
 *
 * <p>Switch {@code securedoc.schema.app-check} ({@code SECUREDOC_SCHEMA_APP_CHECK}, default on). Off: no check, as before.
 * Task 0284 (rolling patch): switch {@code securedoc.schema.contract-pending} ({@code SECUREDOC_SCHEMA_CONTRACT_PENDING},
 * default on): this release also starts when the only changesets it lacks are labelled {@code contract} (they run after
 * every server runs it). Off: those refuse as {@code APP_SCHEMA_OLDER}, exactly as task 0276.
 * Where the app runs the changelog itself (the local development start), the check runs after it.
 */
@Component
public class AppSchemaCheck implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(AppSchemaCheck.class);
    static final String CHANGELOG = "db/changelog/db.changelog-master.xml";
    static final String HISTORY = "SELECT id, author, filename, labels FROM databasechangelog";

    private final Environment environment;
    private final ObjectProvider<DataSource> dataSource;
    private final ObjectProvider<SpringLiquibase> liquibase;

    public AppSchemaCheck(Environment environment, ObjectProvider<DataSource> dataSource,
                          ObjectProvider<SpringLiquibase> liquibase) {
        this.environment = environment;
        this.dataSource = dataSource;
        this.liquibase = liquibase;
    }

    /** The refusal: its message starts with the code, and carries counts and changeset ids only. */
    public static final class Refused extends IllegalStateException {
        private final String code;

        Refused(String code, String detail) {
            super(code + ": " + detail);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    @Override
    public void afterPropertiesSet() {
        if (!environment.getProperty("securedoc.schema.app-check", Boolean.class, true)) {
            log.info("APP_SCHEMA_CHECK state=off");
            return;
        }
        liquibase.getIfAvailable(); // the local development start runs the changelog first
        DataSource db = dataSource.getIfAvailable();
        if (db == null) {
            log.info("APP_SCHEMA_CHECK state=skipped reasonCode=NO_DATABASE");
            return;
        }
        check(release(), history(db), contractPendingAllowed(environment));
    }

    static boolean contractPendingAllowed(Environment environment) {
        return environment.getProperty("securedoc.schema.contract-pending", Boolean.class, true);
    }

    /** Whether a release would start on a database (the schema step's {@code check-app}); refuses as the start does. */
    public static Result verdict(List<ChangeSetKey> release, List<ChangeSetKey> database, boolean contractPending) {
        Result result = AppSchemaCompatibility.compare(release, database);
        if (result.verdict() == Verdict.OLDER_CONTRACT_PENDING && !contractPending) {
            return new Result(Verdict.OLDER, result.missing(), result.unknown(), result.unknownNotExpand(), result.examples());
        }
        return result;
    }

    static void check(List<ChangeSetKey> release, List<ChangeSetKey> database) {
        check(release, database, true);
    }

    static void check(List<ChangeSetKey> release, List<ChangeSetKey> database, boolean contractPending) {
        Result result = verdict(release, database, contractPending);
        switch (result.verdict()) {
            case MATCH -> log.info("APP_SCHEMA_CHECK state=match changesets={}", release.size());
            case OLDER_CONTRACT_PENDING -> log.warn("APP_SCHEMA_CHECK state=contract-pending changesets={} contractPending={}"
                    + " (run the schema step's contract step once every server runs this release)",
                    release.size(), result.missing());
            case NEWER_EXPAND -> log.warn("APP_SCHEMA_CHECK state=newer-expand changesets={} newerExpand={}",
                    release.size(), result.unknown());
            case OLDER -> throw refuse("APP_SCHEMA_OLDER", result.missing() + " changesets of this release are not in the"
                    + " database (first " + result.examples() + "): run the schema step of this release");
            case NEWER -> throw refuse("APP_SCHEMA_NEWER", result.unknownNotExpand() + " changesets in the database are a"
                    + " newer release's contract step (first " + result.examples() + "): start the newer release");
        }
    }

    private static Refused refuse(String code, String detail) {
        log.error("APP_SCHEMA_CHECK state=refused reasonCode={}", code);
        return new Refused(code, detail);
    }

    /** This jar's changesets that run on PostgreSQL, with their labels. */
    public static List<ChangeSetKey> release() {
        try {
            ResourceAccessor resources = new ClassLoaderResourceAccessor(AppSchemaCheck.class.getClassLoader());
            DatabaseChangeLog changelog = ChangeLogParserFactory.getInstance().getParser(CHANGELOG, resources)
                    .parse(CHANGELOG, new ChangeLogParameters(), resources);
            List<ChangeSetKey> keys = new ArrayList<>();
            for (ChangeSet c : changelog.getChangeSets()) {
                Set<String> dbms = c.getDbmsSet();
                if (dbms != null && !dbms.isEmpty() && !dbms.contains("postgresql") && !dbms.contains("all")) continue;
                keys.add(new ChangeSetKey(c.getId(), c.getAuthor(), c.getFilePath(),
                        c.getLabels() == null ? "" : c.getLabels().toString()));
            }
            if (keys.isEmpty()) throw refuse("APP_SCHEMA_RELEASE_UNREADABLE", "this release's changelog has no changesets");
            return keys;
        } catch (Refused refused) {
            throw refused;
        } catch (Exception e) {
            throw refuse("APP_SCHEMA_RELEASE_UNREADABLE", "this release's changelog: " + e.getClass().getSimpleName());
        }
    }

    public static List<ChangeSetKey> history(DataSource db) {
        try (Connection c = db.getConnection(); PreparedStatement s = c.prepareStatement(HISTORY); ResultSet rs = s.executeQuery()) {
            List<ChangeSetKey> rows = new ArrayList<>();
            while (rs.next()) {
                rows.add(new ChangeSetKey(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)));
            }
            return rows;
        } catch (SQLException e) {
            throw refuse("APP_SCHEMA_UNREADABLE", "the database's changelog history (SQL state " + e.getSQLState()
                    + "): run the schema step with --runtime-user for this database user");
        }
    }
}
