package com.unla.accesscontrol.dtos;

import jakarta.validation.constraints.NotBlank;

public record PlateValidationRequestDTO(@NotBlank String id, @NotBlank String lector) {
}
