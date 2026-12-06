package com.ranchcount.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Ubicacion geocodificada mediante OpenStreetMap Nominatim")
public record GeoUbicacionResponse(
        Double latitud,
        Double longitud,
        String nombreMostrar,
        String municipioOCiudad,
        String estado,
        String pais,
        String ubicacionCorta
) {
}
