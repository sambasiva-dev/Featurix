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

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mapping;

    private record Route(HttpMethod method, String pattern) {
        String path() {
            return pattern.replaceAll("\\{[^}]+}", randomId());
        }

        boolean administratorOnly() {
            return ADMINISTRATOR_ONLY.stream().anyMatch(prefix -> pattern.equals(prefix) || pattern.startsWith(prefix + "/"));
        }

        boolean flag() {
            return pattern.equals(FLAGS) || pattern.startsWith(FLAGS + "/");
        }

        boolean workspace() {
            return pattern.equals(WORKSPACES) || pattern.startsWith(WORKSPACES + "/");
        }
    }

    private List<Route> writeRoutes() {
        List<Route> routes = new ArrayList<>();
        for (RequestMappingInfo info : mapping.getHandlerMethods().keySet()) {
            for (HttpMethod method : WRITES) {
                if (info.getMethodsCondition().getMethods().stream().anyMatch(m -> m.name().equals(method.name()))) {
                    info.getPatternsCondition().getPatterns()
                            .forEach(pattern -> routes.add(new Route(method, pattern.getPatternString())));
                }
            }
        }
        return routes;
    }

    @Test
    @DisplayName("UAC-D-11 every write route is classified and every guarded one refuses a caller with no grant")
    void everyWriteRouteIsClassified() {
        List<Route> routes = writeRoutes();
        List<String> failures = new ArrayList<>();
        int guarded = 0;
        for (Route route : routes) {
            if (route.workspace()) {
                continue;
            }
            if (!route.administratorOnly() && !route.flag()) {
                failures.add("unclassified write route: " + route.method() + " " + route.pattern());
                continue;
            }
            String path = route.path();
            Reply noToken = send(route.method(), path, null, "{}");
            Reply denied = send(route.method(), path, bearer(nouser()), "{}");
            if (noToken.status() != 401) {
                failures.add(route + " without a token answered " + noToken.status());
            }
            if (denied.status() != 403) {
                failures.add(route + " for a caller with no grant answered " + denied.status());
            }
            guarded++;
        }
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
        assertTrue(guarded >= 15, "guarded routes seen: " + guarded);
        assertEquals(guarded, routes.stream().filter(r -> !r.workspace()).count());
    }
}
