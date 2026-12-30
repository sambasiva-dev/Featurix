package io.featurix;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.web.reactive.result.method.RequestMappingInfo;
import org.springframework.web.reactive.result.method.annotation.RequestMappingHandlerMapping;

/**
 * UAC-D-11: every write route the application maps is classified, so a new route cannot ship unguarded. A route that
 * is not administrator-only, a flag route or a workspace route fails the test until it is classified here.
 */
class RouteCoverageIT extends AbstractAccessIT {

    private static final Set<HttpMethod> WRITES = Set.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE,
            HttpMethod.PATCH);
    private static final List<String> ADMINISTRATOR_ONLY = List.of("/api/v1/roles", "/api/v1/users",
            "/api/v1/environments", "/api/v1/workflows");
    private static final String FLAGS = "/api/v1/features";
    private static final String WORKSPACES = "/api/v1/workspaces";
    private static final java.util.regex.Pattern TEAM_PATH =
            java.util.regex.Pattern.compile("/api/v1/workspaces/\\{[^}]+}/team(/.*)?");

    /** How a route is guarded; {@code NONE} means unclassified. */
    enum RouteClass {
        ADMINISTRATOR_ONLY, FLAG, WORKSPACE_WRITE, WORKSPACE_EDIT, NONE
    }

    /** Classifies one write route by method and mapped pattern. */
    static RouteClass classify(HttpMethod method, String pattern) {
        if (ADMINISTRATOR_ONLY.stream().anyMatch(prefix -> pattern.equals(prefix) || pattern.startsWith(prefix + "/"))) {
            return RouteClass.ADMINISTRATOR_ONLY;
        }
        if (pattern.equals(FLAGS) || pattern.startsWith(FLAGS + "/")) {
            return RouteClass.FLAG;
        }
        if (TEAM_PATH.matcher(pattern).matches()) {
            return RouteClass.WORKSPACE_EDIT;
        }
        if (pattern.equals(WORKSPACES)) {
            return RouteClass.WORKSPACE_WRITE;
        }
        if (pattern.startsWith(WORKSPACES + "/")) {
            return method == HttpMethod.PUT ? RouteClass.WORKSPACE_EDIT : RouteClass.WORKSPACE_WRITE;
        }
        return RouteClass.NONE;
    }

    /** Tells whether a mapped read is guarded: the user registry and the team of a workspace. */
    static boolean guardedRead(String pattern) {
        return pattern.equals("/api/v1/users") || pattern.startsWith("/api/v1/users/")
                || TEAM_PATH.matcher(pattern).matches();
    }

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mapping;

    private record Route(HttpMethod method, String pattern) {
        String path() {
            return pattern.replaceAll("\\{[^}]+}", randomId());
        }
    }

    private List<Route> routes(Set<HttpMethod> methods) {
        List<Route> routes = new ArrayList<>();
        for (RequestMappingInfo info : mapping.getHandlerMethods().keySet()) {
            for (HttpMethod method : methods) {
                if (info.getMethodsCondition().getMethods().stream().anyMatch(m -> m.name().equals(method.name()))) {
                    info.getPatternsCondition().getPatterns()
                            .forEach(pattern -> routes.add(new Route(method, pattern.getPatternString())));
                }
            }
        }
        return routes;
    }

    @Test
    @DisplayName("WST-D-26 and 27 route classification")
    void classification() {
        assertEquals(RouteClass.WORKSPACE_EDIT, classify(HttpMethod.POST, "/api/v1/workspaces/{id}/team/anything"));
        assertEquals(RouteClass.WORKSPACE_WRITE, classify(HttpMethod.DELETE, "/api/v1/workspaces/{id}"));
        assertEquals(RouteClass.WORKSPACE_EDIT, classify(HttpMethod.PUT, "/api/v1/workspaces/{id}"));
        assertEquals(RouteClass.WORKSPACE_WRITE, classify(HttpMethod.POST, "/api/v1/workspaces"));
        assertEquals(RouteClass.FLAG, classify(HttpMethod.PUT, "/api/v1/features/{id}"));
        assertEquals(RouteClass.NONE, classify(HttpMethod.POST, "/api/v1/other"));
    }

    @Test
    @DisplayName("UAC-D-11 and WST-D-26 every write route is classified; every guarded route refuses a caller with no grant")
    void everyWriteRouteIsClassified() {
        List<Route> routes = routes(WRITES);
        List<String> failures = new ArrayList<>();
        int guarded = 0;
        for (Route route : routes) {
            if (classify(route.method(), route.pattern()) == RouteClass.NONE) {
                failures.add("unclassified write route: " + route.method() + " " + route.pattern());
                continue;
            }
            String path = route.path();
            Reply noToken = send(route.method(), path, null, "{}");
            Reply denied = send(route.method(), path, bearer(nouser()), "{}");
            Reply control = send(route.method(), path, bearer(bootstrap()), "{}");
            if (noToken.status() != 401) {
                failures.add(route + " without a token answered " + noToken.status());
            }
            if (denied.status() != 403) {
                failures.add(route + " for a caller with no grant answered " + denied.status());
            }
            if (control.status() == 401 || control.status() == 403 || control.status() >= 500) {
                failures.add(route + " for bootstrap answered " + control.status());
            }
            guarded++;
        }
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
        assertTrue(guarded >= 20, "guarded routes seen: " + guarded);
        assertEquals(guarded, routes.size());
    }

    @Test
    @DisplayName("WST-D-26 guarded reads: 401 with no token, 403 for nouser, bootstrap passes")
    void guardedReads() {
        List<String> failures = new ArrayList<>();
        int seen = 0;
        for (Route route : routes(Set.of(HttpMethod.GET))) {
            if (!guardedRead(route.pattern())) {
                continue;
            }
            seen++;
            String path = route.path();
            if (send(HttpMethod.GET, path, null, null).status() != 401) {
                failures.add(route + " without a token");
            }
            if (send(HttpMethod.GET, path, bearer(nouser()), null).status() != 403) {
                failures.add(route + " for nouser");
            }
            int control = send(HttpMethod.GET, path, bearer(bootstrap()), null).status();
            if (control == 401 || control == 403 || control >= 500) {
                failures.add(route + " for bootstrap answered " + control);
            }
        }
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
        assertTrue(seen >= 3, "guarded reads seen: " + seen);
    }
}
