package com.securedoc.install;

import com.documentplatform.setup.SetupCommand;
import com.securedoc.platform.api.SecureDocumentPlatformApplication;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hardening (task 0051): entity separation on every endpoint, in the running app on PostgreSQL. Entity B has a case with
 * a document that went through the pipeline. A person of entity A with every entity role calls every API endpoint the
 * app has (read from the app's own request mappings, so a new endpoint is never forgotten), with every id of entity B's
 * rows put in its path. No answer holds anything of B's cases, and B's rows are the same afterwards. Synthetic values.
 */
@EnabledIfEnvironmentVariable(named = ThrowawayDatabase.URL_VARIABLE, matches = "jdbc:postgresql:.*")
class EntitySeparationAppPostgresTest {
    private static final UUID A = UUID.fromString("30216241-b724-5a3a-aef3-3034fd546d17");
    private static final Path DEMO = DemoStepTest.REPO.resolve("install/demo");
    private static final UUID PERSON_A = UUID.randomUUID();
    private static final UUID PERSON_B = UUID.randomUUID();
    private static final String ENTITY_ROLES = "DOCUMENT_PROCESSOR,DOCUMENT_SUPERVISOR,BUSINESS_ADMIN,REPORT_VIEWER,TENANT_IT_ADMIN";
    /** What only entity B's case holds: its contract number, the file's name and a word in its text. */
    private static final String B_CONTRACT = "990000051051";
    private static final String B_FILE = "entity-b-only-0051.pdf";
    private static final String B_WORD = "ZEBRAQUARTZ0051";
    private static final String LOGGING_SYSTEM = "org.springframework.boot.logging.LoggingSystem";

    @TempDir static Path work;
    private static ThrowawayDatabase db;
    private static JdbcTemplate jdbc;
    private static ConfigurableApplicationContext app;
    private static int port;
    private static UUID b;
    private static String loggingBefore;

    @BeforeAll
    static void start() throws Exception {
        loggingBefore = System.getProperty(LOGGING_SYSTEM);
        System.setProperty(LOGGING_SYSTEM, "none");
        db = ThrowawayDatabase.create("separation");
        jdbc = new JdbcTemplate(new DriverManagerDataSource(db.url, db.user, db.password));
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
        assertEquals(0, new SchemaStep(quiet, quiet).run(new String[] {"apply"}, db.env(SchemaStep.ENV_PREFIX)));
        assertEquals(0, new SetupCommand(db.env("PLATFORM_SETUP"), Clock.systemUTC(), TestBuild.development()).run(List.of("apply",
                "--licence", DEMO.resolve("licence-demo.json").toString(), "--signin", DEMO.resolve("signin-demo.json").toString(),
                "--product", "LEXAVAULT", "--product-roles", DEMO.resolve("product-roles-development.json").toString(),
                "--config-out", work.resolve("platform-tenant.properties").toString(),
                "--run-log", work.resolve("platform-setup-runs.log").toString(), "--no-customer-keys"), quiet, quiet));
        assertEquals(0, new DemoStep(quiet, quiet, Clock.systemUTC(), TestBuild::development).run(new String[] {"apply"},
                db.env(DemoStep.ENV_PREFIX)));
        app = new SpringApplicationBuilder(SecureDocumentPlatformApplication.class, FreshDatabaseStartPostgresTest.DevelopmentBuild.class)
                .profiles("local").run("--spring.datasource.url=" + db.url, "--spring.datasource.username=" + db.user,
                        "--spring.datasource.password=" + db.password, "--server.port=0", "--securedoc.ai.provider=heuristic",
                        "--securedoc.watched-folder.enabled=false", "--securedoc.watched-folder.scheduling-enabled=false",
                        "--securedoc.ai.ollama-preload-enabled=false",
                        "--platform.erase-log.location=" + work.resolve("erase-log"),
                        "--securedoc.delivery.local.output-path=" + Files.createDirectories(work.resolve("export")),
                        "--securedoc.storage.local.root-path=" + Files.createDirectories(work.resolve("storage")));
        port = ((WebServerApplicationContext) app).getWebServer().getPort();

        // Entity B: activated, its case field, and one case with a document, worked by the pipeline.
        assertEquals(200, call(A, PERSON_A, "BUSINESS_ADMIN", "POST", "/api/v1/admin/entities/ENT-DEMO-0002/activate",
                "{\"name\":\"Second\"}").statusCode());
        b = jdbc.queryForObject("select id from tenants where slug = 'ent-demo-0002'", UUID.class);
        HttpResponse<String> fields = call(b, PERSON_B, "BUSINESS_ADMIN", "PUT", "/api/v1/business-admin/identifiers",
                "{\"identifiers\":[{\"label\":\"Contract Number\",\"required\":true,\"primary\":true,\"searchable\":true,"
                        + "\"extractable\":true,\"displayable\":true,\"validationType\":\"TEXT\",\"exactLength\":12}]}");
        assertEquals(200, fields.statusCode(), fields.body());
        String key = jdbc.queryForObject("select field_key from fld_field_definition where entity_uuid = ? and active", String.class, b);
        HttpResponse<String> created = call(b, PERSON_B, "DOCUMENT_PROCESSOR", "POST", "/api/v1/packages",
                "{\"packageType\":\"MANUAL_UPLOAD\",\"metadata\":{},\"businessIdentifiers\":{\"" + key + "\":\"" + B_CONTRACT + "\"}}");
        assertEquals(201, created.statusCode(), created.body());
        UUID caseB = jdbc.queryForObject("select id from document_packages where tenant_id = ?", UUID.class, b);
        HttpResponse<String> upload = upload(b, PERSON_B, "/api/v1/packages/" + caseB + "/documents", B_FILE, pdf());
        assertTrue(upload.statusCode() < 300, upload.body());
        HttpResponse<String> submitted = call(b, PERSON_B, "DOCUMENT_PROCESSOR", "POST", "/api/v1/packages/" + caseB + "/submit", null);
        assertTrue(submitted.statusCode() < 300, submitted.body());
        long end = System.nanoTime() + Duration.ofSeconds(180).toNanos();
        while (Set.of("CREATED", "SUBMITTED", "PROCESSING").contains(statusOf(caseB)) && System.nanoTime() < end) Thread.sleep(500);
    }

    @AfterAll
    static void stop() throws Exception {
        if (app != null) app.close();
        if (loggingBefore == null) System.clearProperty(LOGGING_SYSTEM);
        else System.setProperty(LOGGING_SYSTEM, loggingBefore);
        if (db != null) db.close();
    }

    @Test
    void noEndpointGivesOrChangesAnythingOfAnotherEntitysCases() throws Exception {
        Map<String, List<UUID>> idsOfB = idsOfEntity(b);
        assertTrue(idsOfB.containsKey("document_packages") && idsOfB.containsKey("documents"), idsOfB.keySet().toString());
        Set<String> markers = new LinkedHashSet<>(List.of(B_CONTRACT, B_FILE, B_WORD));
        for (String table : List.of("document_packages", "documents")) idsOfB.get(table).forEach(id -> markers.add(id.toString()));

        Map<String, String> before = snapshot(b);
        List<String> auditBefore = audits(b);
        Thread.sleep(3000);
        // Rows the app's own rounds change by themselves are not compared.
        Set<String> moving = changed(before, snapshot(b));

        List<String> leaks = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        int calls = 0;
        RequestMappingHandlerMapping mappings = app.getBean("requestMappingHandlerMapping", RequestMappingHandlerMapping.class);
        for (Map.Entry<RequestMappingInfo, HandlerMethod> mapping : new TreeMap<>(byName(mappings.getHandlerMethods())).values()) {
            RequestMappingInfo info = mapping.getKey();
            if (info.getPathPatternsCondition() == null) continue;
            // Admin > Entities manages the customer's entity slots, other entities' too where the person's groups hold the
            // Business Admin role there (EntitySlotService; with sign-in by the slot's own grants). This run has no
            // verified sign-in, where every slot of the demo customer is the Business Admin's by design: left out here.
            if (mapping.getValue().getBeanType().getSimpleName().equals("EntitySlotController")) continue;
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                if (!pattern.startsWith("/api/")) continue;
                for (String path : paths(pattern, idsOfB)) {
                    for (RequestMethod method : methods.isEmpty() ? Set.of(RequestMethod.GET) : methods) {
                        if (method == RequestMethod.OPTIONS || method == RequestMethod.HEAD || method == RequestMethod.TRACE) continue;
                        String name = method + " " + pattern;
                        HttpResponse<byte[]> answer = raw(A, PERSON_A, ENTITY_ROLES, method.name(), path,
                                method == RequestMethod.GET || method == RequestMethod.DELETE ? null : "{}");
                        calls++;
                        String seen = new String(answer.body(), StandardCharsets.ISO_8859_1) + " " + answer.headers().map();
                        for (String marker : markers) {
                            if (seen.contains(marker)) leaks.add(name + " (HTTP " + answer.statusCode() + ") shows " + label(marker));
                        }
                        if (answer.statusCode() >= 500) failures.add(name + " HTTP " + answer.statusCode());
                    }
                }
            }
        }
        System.out.println("ENTITY_SEPARATION calls=" + calls + " serverErrors=" + failures.size() + " " + failures);
        assertTrue(calls > 200, "endpoints called: " + calls);
        assertTrue(leaks.isEmpty(), "another entity's case data: " + leaks);

        // Nothing was started, held or counted for B's cases under another entity.
        assertEquals(0, jdbc.queryForObject("select count(*) from package_processing_leases l join document_packages p on p.id = l.package_id"
                + " where p.tenant_id = ? and l.tenant_id <> p.tenant_id", Integer.class, b), "a lease of B's case under another entity");
        Map<String, String> after = snapshot(b);
        Set<String> touched = changed(before, after);
        touched.removeAll(moving);
        List<String> auditAfter = new ArrayList<>(audits(b));
        auditBefore.forEach(auditAfter::remove);
        assertTrue(touched.isEmpty(), "another entity's rows changed: " + touched + "; new audit records of B: " + auditAfter);
    }

    /** Every path to call for a pattern: each path variable filled with an id of B's rows that fits its name. */
    private static List<String> paths(String pattern, Map<String, List<UUID>> idsOfB) {
        Matcher variables = Pattern.compile("\\{([^}/]+)}").matcher(pattern);
        List<String> names = new ArrayList<>();
        while (variables.find()) names.add(variables.group(1));
        if (names.isEmpty()) return List.of(pattern);
        List<String> paths = new ArrayList<>();
        for (String filler : fillers(names.getFirst(), idsOfB)) {
            String path = pattern;
            for (String name : names) {
                String value = name.equals(names.getFirst()) ? filler : fillers(name, idsOfB).getFirst();
                path = path.replace("{" + name + "}", value).replace("{" + name.replaceAll(":.*", "") + "}", value);
            }
            paths.add(path.replaceAll("\\{[^}]+}", fillers("id", idsOfB).getFirst()));
        }
        return paths;
    }

    /** The ids of B's rows whose table fits the variable's name, else B's case; then the case and B's slot and id. */
    private static List<String> fillers(String variable, Map<String, List<UUID>> idsOfB) {
        String word = variable.replaceAll(":.*", "").replaceAll("(?i)ids?$", "").replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
        Set<String> values = new LinkedHashSet<>();
        if (!word.isBlank()) {
            idsOfB.forEach((table, ids) -> {
                if (table.contains(word) || (word.equals("package") || word.equals("case")) && table.equals("document_packages")) {
                    ids.stream().limit(3).forEach(id -> values.add(id.toString()));
                }
            });
        }
        idsOfB.get("document_packages").forEach(id -> values.add(id.toString()));
        if (word.contains("slot") || word.contains("entity") || word.contains("tenant")) {
            values.add("ENT-DEMO-0002");
            values.add(b.toString());
        }
        return new ArrayList<>(values);
    }

    /** Every table with a tenant_id and a uuid id: the ids of the entity's rows. */
    private static Map<String, List<UUID>> idsOfEntity(UUID entity) {
        Map<String, List<UUID>> ids = new TreeMap<>();
        for (String table : tablesWith("tenant_id")) {
            if (!columnType(table, "id").equals("uuid") || !columnType(table, "tenant_id").equals("uuid")) continue;
            List<UUID> found = jdbc.queryForList("select id from " + table + " where tenant_id = ? order by id limit 20", UUID.class, entity);
            if (!found.isEmpty()) ids.put(table, found);
        }
        return ids;
    }

    /** Each table's rows of the entity, as one fingerprint per table. */
    private static Map<String, String> snapshot(UUID entity) {
        Map<String, String> fingerprints = new TreeMap<>();
        for (String table : tablesWith("tenant_id")) {
            if (!columnType(table, "tenant_id").equals("uuid")) continue;
            fingerprints.put(table, jdbc.queryForObject("select count(*) || ':' || coalesce(md5(string_agg(t::text, '|' order by t::text)), '')"
                    + " from " + table + " t where tenant_id = ?", String.class, entity));
        }
        return fingerprints;
    }

    private static List<String> audits(UUID entity) {
        return jdbc.queryForList("select action || ' ' || outcome || coalesce(' ' || resource_type, '') || coalesce(' actor=' || actor_id::text, '')"
                + " from audit_records where tenant_id = ? order by 1", String.class, entity);
    }

    private static Set<String> changed(Map<String, String> before, Map<String, String> after) {
        Set<String> changed = new LinkedHashSet<>();
        before.forEach((table, print) -> { if (!print.equals(after.get(table))) changed.add(table); });
        return changed;
    }

    private static List<String> tablesWith(String column) {
        return jdbc.queryForList("select c.table_name from information_schema.columns c join information_schema.tables t"
                + " on t.table_schema = c.table_schema and t.table_name = c.table_name where c.table_schema = 'public'"
                + " and c.column_name = ? and t.table_type = 'BASE TABLE' order by 1", String.class, column);
    }

    private static String columnType(String table, String column) {
        List<String> type = jdbc.queryForList("select data_type from information_schema.columns where table_schema = 'public'"
                + " and table_name = ? and column_name = ?", String.class, table, column);
        return type.isEmpty() ? "" : type.getFirst();
    }

    private static Map<String, Map.Entry<RequestMappingInfo, HandlerMethod>> byName(Map<RequestMappingInfo, HandlerMethod> methods) {
        Map<String, Map.Entry<RequestMappingInfo, HandlerMethod>> named = new TreeMap<>();
        methods.entrySet().forEach(e -> named.put(e.getValue().getBeanType().getSimpleName() + "." + e.getValue().getMethod().getName()
                + " " + e.getKey(), e));
        return named;
    }

    private static String label(String marker) {
        return marker.equals(B_CONTRACT) ? "its contract number" : marker.equals(B_FILE) ? "its file name"
                : marker.equals(B_WORD) ? "its document text" : "a case or document id";
    }

    private static String statusOf(UUID caseId) {
        return jdbc.queryForObject("select status from document_packages where id = ?", String.class, caseId);
    }

    private static byte[] pdf() throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream text = new PDPageContentStream(document, page)) {
                text.beginText();
                text.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                text.newLineAtOffset(72, 700);
                text.showText("Contract " + B_CONTRACT + " " + B_WORD + " borrower SSN 412-55-7531");
                text.endText();
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    private static HttpResponse<String> call(UUID entity, UUID actor, String roles, String method, String path, String body) {
        HttpResponse<byte[]> answer = raw(entity, actor, roles, method, path, body);
        return new HttpResponse<>() {
            public int statusCode() { return answer.statusCode(); }
            public HttpRequest request() { return answer.request(); }
            public java.util.Optional<HttpResponse<String>> previousResponse() { return java.util.Optional.empty(); }
            public java.net.http.HttpHeaders headers() { return answer.headers(); }
            public String body() { return new String(answer.body(), StandardCharsets.UTF_8); }
            public java.util.Optional<javax.net.ssl.SSLSession> sslSession() { return java.util.Optional.empty(); }
            public URI uri() { return answer.uri(); }
            public HttpClient.Version version() { return answer.version(); }
        };
    }

    private static HttpResponse<byte[]> raw(UUID entity, UUID actor, String roles, String method, String path, String body) {
        try {
            return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .timeout(Duration.ofSeconds(60))
                    .header("X-Tenant-Id", entity.toString()).header("X-Actor-Id", actor.toString()).header("X-Actor-Roles", roles)
                    .header("Content-Type", "application/json")
                    .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                    .build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (Exception e) {
            throw new IllegalStateException(method + " " + path, e);
        }
    }

    private static HttpResponse<String> upload(UUID entity, UUID actor, String path, String fileName, byte[] content) throws Exception {
        String boundary = "----lv0051" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + fileName
                + "\"\r\nContent-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("X-Tenant-Id", entity.toString()).header("X-Actor-Id", actor.toString()).header("X-Actor-Roles", "DOCUMENT_PROCESSOR")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(), HttpResponse.BodyHandlers.ofString());
    }
}
