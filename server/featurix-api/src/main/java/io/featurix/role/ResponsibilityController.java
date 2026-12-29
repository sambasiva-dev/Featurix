package io.featurix.role;

import io.featurix.core.role.Responsibility;
import io.featurix.role.model.ResponsibilityResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

/**
 * Serves the fixed, read-only list of responsibilities under {@code /api/v1/responsibilities}. The list is the
 * constants of {@link Responsibility}: there is no service and no storage, and no write method is mapped, so any write
 * is answered with 405 by the framework.
 */
@RestController
@RequestMapping("/api/v1/responsibilities")
public class ResponsibilityController {

    /**
     * Lists the eight responsibilities in ascending order of name ignoring case, each with the names it implies.
     *
     * @return responsibility responses
     */
    @GetMapping
    public Flux<ResponsibilityResponse> list() {
        return Flux.fromArray(Responsibility.values())
                .map(responsibility -> new ResponsibilityResponse(responsibility.wireName(),
                        responsibility.implies().stream().map(Responsibility::wireName).toList()));
    }
}
