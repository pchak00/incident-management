package com.incidentplatform.api;

import com.incidentplatform.application.ManagementException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;

public record PageResponse<T>(List<T> items, int page, int size, long totalElements, int totalPages) {
    static <T> PageResponse<T> from(Page<T> result) {
        return new PageResponse<>(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    static PageRequest request(int page, int size, String sort) {
        Sort order = switch (sort) {
            case "id,asc" -> Sort.by("id").ascending();
            case "id,desc" -> Sort.by("id").descending();
            default -> throw ManagementException.invalidInput("Sort must be id,asc or id,desc.");
        };
        if ((long) page * size > Integer.MAX_VALUE) {
            throw ManagementException.invalidInput("The requested page offset is too large.");
        }
        return PageRequest.of(page, size, order);
    }
}
