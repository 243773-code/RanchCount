package com.ranchcount.api.dto.common;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

@Schema(description = "Coordenada geografica en formato WGS84 (latitud, longitud)")
public record CoordenadaDto(
        @Schema(description = "Latitud decimal (-90 a 90)", example = "20.659700")
        @NotNull(message = "La latitud del vertice es obligatoria")
        @DecimalMin(value = "-90.0", message = "La latitud debe ser >= -90")
        @DecimalMax(value = "90.0", message = "La latitud debe ser <= 90")
        BigDecimal lat,

        @Schema(description = "Longitud decimal (-180 a 180)", example = "-103.349600")
        @NotNull(message = "La longitud del vertice es obligatoria")
        @DecimalMin(value = "-180.0", message = "La longitud debe ser >= -180")
        @DecimalMax(value = "180.0", message = "La longitud debe ser <= 180")
        BigDecimal lon
) {
}
