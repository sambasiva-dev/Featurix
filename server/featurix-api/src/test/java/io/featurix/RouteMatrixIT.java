package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.yaml.snakeyaml.Yaml;

/**
 * X-02 and X-03: every route the OpenAPI document lists, plus routes it does not list, is checked with no token, a
 * {@code READER} token and an {@code ADMIN} token, so an accidental {@code permitAll} or a missing rule shows up here.
 */
class RouteMatrixIT extends AbstractSecurityIT {

    private static final String OPENAPI = "docs/api/featurix.openapi.yaml";
    private static final String HEALTH = "/actuator/health";
    private static final Set<String> HTTP_METHODS = Set.of("get", "put", "post", "delete", "patch", "head", "options");
    private static final Set<String> BODY_METHODS = Set.of("post", "put", "patch");
    private static final Pattern PARAMETER = Pattern.compile("\\{[^}]+}");

    /** One request of the matrix; {@code listed} is false for rows that are not operations of the OpenAPI file. */
    private record Row(HttpMethod method, String template, String path, boolean listed) {

        /** Writes on roles, users, environments, workflows and feature flags: a token with no grant is refused. */
        boolean roleWrite() {
            if (!listed || !(template.startsWith("/api/v1/roles") || template.startsWith("/api/v1/users")
                    || template.startsWith("/api/v1/environments") || template.startsWith("/api/v1/workflows")
                    || template.startsWith("/api/v1/features") || template.startsWith("/api/v1/workspaces"))) {
                return false;
            }
            return method == HttpMethod.POST || method == HttpMethod.PUT || method == HttpMethod.DELETE;
        }

        boolean api() {
            return path.startsWith("/api/v1/");
        }

        String body() {
            return method == HttpMethod.POST || method == HttpMethod.PUT || method == HttpMethod.PATCH ? "{}" : null;
        }

        @Override
        public String toString() {
            return method + " " + path;
        }
    }

    private static Path openApiFile() {
        Path dir = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (Path candidate = dir; candidate != null; candidate = candidate.getParent()) {
            Path file = candidate.resolve(OPENAPI);
            if (Files.isRegularFile(file)) {
                return file;
            }
        }
        throw new IllegalStateException(OPENAPI + " not found above " + dir);
    }

    /** Operations counted from the raw text, independently of the YAML parser. */
    private static int countOperationsInText(Path file) throws IOException {
        Pattern operation = Pattern.compile("^ {4}(get|put|post|delete|patch|head|options):\\s*$");
        boolean inPaths = false;
        int count = 0;
        for (String line : Files.readAllLines(file)) {
            if (line.equals("paths:")) {
                inPaths = true;
            } else if (!line.isEmpty() && !line.startsWith(" ") && !line.startsWith("#")) {
                inPaths = false;
            }
            if (inPaths && operation.matcher(line).matches()) {
                count++;
            }
        }
        return count;
    }

    @SuppressWarnings("unchecked")
    private static List<Row> listedRows(Path file) throws IOException {
        Map<String, Object> document;
        try (Reader reader = Files.newBufferedReader(file)) {
            document = new Yaml().load(reader);
        }
        Map<String, Object> paths = (Map<String, Object>) document.get("paths");
        List<Row> rows = new ArrayList<>();
        for (Map.Entry<String, Object> item : paths.entrySet()) {
            for (Map.Entry<String, Object> entry : ((Map<String, Object>) item.getValue()).entrySet()) {
                if (HTTP_METHODS.contains(entry.getKey())) {
                    rows.add(new Row(HttpMethod.valueOf(entry.getKey().toUpperCase()), item.getKey(),
                            concrete(item.getKey()), true));
                }
            }
        }
        return rows;
    }

    /** Replaces every path parameter by a random UUID; the responsibility name is not an id and takes a real one. */
    private static String concrete(String template) {
        Matcher matcher = PARAMETER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group();
            matcher.appendReplacement(out, name.equals("{responsibility}") ? "View-Flag" : randomId());
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static List<Row> matrix() throws IOException {
        Path file = openApiFile();
        List<Row> rows = new ArrayList<>(listedRows(file));
        int counted = countOperationsInText(file);
        // Vacuity guard: the parse must see at least every operation counted from the text, including the five
        // role writes, so an empty or truncated parse cannot pass.
        assertTrue(counted >= 27, "the OpenAPI file lists only " + counted + " operations");
        assertTrue(rows.size() >= counted, "parsed " + rows.size() + " operations, text has " + counted);
        assertTrue(rows.stream().filter(Row::roleWrite).count() >= 5, "the administration writes must be in the matrix");
        assertTrue(rows.stream().anyMatch(row -> row.toString().equals("GET " + HEALTH)), "health must be listed");

        rows.add(new Row(HttpMethod.GET, "/actuator/info", "/actuator/info", false));
        rows.add(new Row(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs", false));
        rows.add(new Row(HttpMethod.GET, "/no/such/route", "/no/such/route", false));
        for (String template : List.of("/api/v1/environments", "/api/v1/roles/{roleId}", "/api/v1/responsibilities")) {
            String path = concrete(template);
            rows.add(new Row(HttpMethod.HEAD, template, path, false));
            rows.add(new Row(HttpMethod.OPTIONS, template, path, false));
        }
        return rows;
    }

    private Reply call(Row row, String token) {
        return send(row.method(), row.path(), token == null ? null : bearer(token), row.body());
    }

    @Test
    @DisplayName("X-02 with no token every route is 401 and only GET /actuator/health is open")
    void x02NoToken() throws IOException {
        List<Row> rows = matrix();
        List<String> failures = new ArrayList<>();
        for (Row row : rows) {
            Reply reply = call(row, null);
            if (row.method() == HttpMethod.GET && row.path().equals(HEALTH)) {
                if (reply.status() != 200) {
                    failures.add(row + " answered " + reply.status());
                }
                continue;
            }
            try {
                if (row.method() == HttpMethod.HEAD) {
                    assertEquals(401, reply.status());
                    assertEquals("Bearer", reply.headers().getFirst("WWW-Authenticate"));
                } else {
                    assertUnauthorizedNoToken(reply, row.path());
                }
            } catch (AssertionError e) {
                failures.add(row + ": " + e.getMessage());
            }
        }
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
    }

    @Test
    @DisplayName("X-02 with READER every administration write is 403 and nothing else is 401 or 403")
    void x02Reader() throws IOException {
        String token = tokens.reader();
        List<String> failures = new ArrayList<>();
        int forbidden = 0;
        for (Row row : matrix()) {
            Reply reply = call(row, token);
            try {
                if (row.roleWrite()) {
                    assertForbidden(reply, row.path());
                    forbidden++;
                } else if (row.listed() && row.method() == HttpMethod.GET
                        && (row.template().startsWith("/api/v1/users") || row.template().endsWith("/team"))) {
                    assertForbidden(reply, row.path());
                } else if (row.listed() || row.method() == HttpMethod.HEAD || row.method() == HttpMethod.OPTIONS) {
                    assertTrue(reply.status() != 401 && reply.status() != 403 && reply.status() < 500,
                            "answered " + reply.status());
                } else {
                    assertEquals(404, reply.status());
                }
            } catch (AssertionError e) {
                failures.add(row + ": " + e.getMessage());
            }
        }
        assertTrue(forbidden >= 5, "every administration write is forbidden to READER");
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
    }

    @Test
    @DisplayName("X-02 with ADMIN no API route is 401 or 403")
    void x02Admin() throws IOException {
        String token = tokens.admin();
        List<String> failures = new ArrayList<>();
        int api = 0;
        for (Row row : matrix()) {
            Reply reply = call(row, token);
            if (row.api() || row.listed()) {
                api++;
                if (reply.status() == 401 || reply.status() == 403 || reply.status() >= 500) {
                    failures.add(row + " answered " + reply.status() + ": " + reply.text());
                }
            } else if (row.method() == HttpMethod.GET && !row.path().equals(HEALTH) && reply.status() != 404) {
                failures.add(row + " answered " + reply.status());
            }
        }
        assertTrue(api >= 27, "only " + api + " API rows ran");
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
    }

    @Test
    @DisplayName("X-03 PATCH /roles/{id} and POST /responsibilities are 401 without a token and 405 with ADMIN")
    void x03UnlistedMethods() {
        String patch = "/api/v1/roles/" + randomId();
        String post = "/api/v1/responsibilities";

        assertUnauthorizedNoToken(send(HttpMethod.PATCH, patch, null, "{}"), patch);
        assertUnauthorizedNoToken(postAs(null, post, "{}"), post);

        assertEquals(405, send(HttpMethod.PATCH, patch, bearer(tokens.admin()), "{}").status());
        assertEquals(405, postAs(tokens.admin(), post, "{}").status());
    }
}
