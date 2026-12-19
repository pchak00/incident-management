package com.incidentplatform.api;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.application.EngineerManagement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.Set;

import static com.incidentplatform.Entity.Engineer.IDENTITY_TEXT_MAX_LENGTH;

@RestController
@Profile("local-management")
@RequestMapping("/api/engineers")
class EngineerController {
    private final EngineerManagement engineers;

    EngineerController(EngineerManagement engineers) {
        this.engineers = engineers;
    }

    @PostMapping
    ResponseEntity<Response> register(@Valid @RequestBody Registration request) {
        var engineer = Response.from(engineers.register(request.engineerName(), request.engineerPosition(),
                request.email()));
        return ResponseEntity.created(URI.create("/api/engineers/" + engineer.id())).body(engineer);
    }

    @GetMapping
    PageResponse<Response> list(@RequestParam(defaultValue = "0") @Min(0) int page,
                                @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                @RequestParam(defaultValue = "id,asc") String sort) {
        return PageResponse.from(engineers.list(PageResponse.request(page, size, sort)).map(Response::from));
    }

    @GetMapping("/{id}")
    Response get(@PathVariable @Positive long id) {
        return Response.from(engineers.get(id));
    }

    @PutMapping("/{id}/roles")
    Response replaceRoles(@PathVariable @Positive long id, @Valid @RequestBody Roles request) {
        return Response.from(engineers.replaceRoles(id, Set.copyOf(request.roles())));
    }

    record Registration(@NotBlank @Size(max = IDENTITY_TEXT_MAX_LENGTH) String engineerName,
                        @NotBlank @Size(max = IDENTITY_TEXT_MAX_LENGTH) String engineerPosition,
                        @NotBlank @Email @Size(max = IDENTITY_TEXT_MAX_LENGTH) String email) {
        Registration {
            if (email != null) {
                email = email.trim();
            }
        }
    }

    record Roles(@JsonSetter(nulls = Nulls.SET, contentNulls = Nulls.SET)
                 @NotNull List<@NotNull EngineerRole> roles) {}

    record Response(long id, String engineerName, String engineerPosition, String email, List<EngineerRole> roles) {
        static Response from(EngineerManagement.Details engineer) {
            return new Response(engineer.id(), engineer.engineerName(), engineer.engineerPosition(),
                    engineer.email(), engineer.roles());
        }
    }
}
