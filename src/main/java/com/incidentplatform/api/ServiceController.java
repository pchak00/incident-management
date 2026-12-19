package com.incidentplatform.api;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.incidentplatform.Entity.HealthStatus;
import com.incidentplatform.application.ServiceManagement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

import static com.incidentplatform.Entity.Service.CONFIGURATION_TEXT_MAX_LENGTH;

@RestController
@Profile("local-management")
@RequestMapping("/api/services")
class ServiceController {
    private final ServiceManagement services;

    ServiceController(ServiceManagement services) {
        this.services = services;
    }

    @PostMapping
    ResponseEntity<Response> register(@Valid @RequestBody Registration request) {
        var service = Response.from(services.register(request.serviceName(), request.serviceUrl(),
                request.checkIntervalSeconds()));
        return ResponseEntity.created(URI.create("/api/services/" + service.id())).body(service);
    }

    @GetMapping
    PageResponse<Response> list(@RequestParam(defaultValue = "0") @Min(0) int page,
                                @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                @RequestParam(defaultValue = "id,asc") String sort,
                                @RequestParam(required = false) Boolean active,
                                @RequestParam(required = false) HealthStatus status) {
        return PageResponse.from(services.list(active, status, PageResponse.request(page, size, sort))
                .map(Response::from));
    }

    @GetMapping("/{id}")
    Response get(@PathVariable @Positive long id) {
        return Response.from(services.get(id));
    }

    @PatchMapping("/{id}")
    Response update(@PathVariable @Positive long id, @Valid @RequestBody Update request) {
        return Response.from(services.update(id, request.serviceName, request.serviceUrl,
                request.checkIntervalSeconds));
    }

    @PostMapping("/{id}/activate")
    Response activate(@PathVariable @Positive long id) {
        return Response.from(services.activate(id));
    }

    @PostMapping("/{id}/deactivate")
    Response deactivate(@PathVariable @Positive long id) {
        return Response.from(services.deactivate(id));
    }

    record Registration(@NotBlank @Size(max = CONFIGURATION_TEXT_MAX_LENGTH) String serviceName,
                        @NotBlank @Size(max = CONFIGURATION_TEXT_MAX_LENGTH) String serviceUrl,
                        @Positive Integer checkIntervalSeconds) {}

    static final class Update {
        @Size(max = CONFIGURATION_TEXT_MAX_LENGTH)
        private String serviceName;
        @Size(max = CONFIGURATION_TEXT_MAX_LENGTH)
        private String serviceUrl;
        @Positive
        private Integer checkIntervalSeconds;

        @JsonSetter(nulls = Nulls.FAIL)
        public void setServiceName(String serviceName) {
            this.serviceName = serviceName;
        }

        @JsonSetter(nulls = Nulls.FAIL)
        public void setServiceUrl(String serviceUrl) {
            this.serviceUrl = serviceUrl;
        }

        @JsonSetter(nulls = Nulls.FAIL)
        public void setCheckIntervalSeconds(Integer checkIntervalSeconds) {
            this.checkIntervalSeconds = checkIntervalSeconds;
        }
    }

    record Response(long id, String serviceName, String serviceUrl, boolean active,
                    HealthStatus status, int consecutiveFailures, int checkIntervalSeconds) {
        static Response from(ServiceManagement.Details service) {
            return new Response(service.id(), service.serviceName(), service.serviceUrl(), service.active(),
                    service.status(), service.consecutiveFailures(), service.checkIntervalSeconds());
        }
    }
}
