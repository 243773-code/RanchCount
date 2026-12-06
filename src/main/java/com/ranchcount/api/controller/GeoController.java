package com.ranchcount.api.controller;

import com.ranchcount.api.dto.response.GeoUbicacionResponse;
import com.ranchcount.api.service.GeoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/geo")
@Tag(name = "9. Geolocalizacion (OpenStreetMap Nominatim)", description = "Geocodificacion inversa y busqueda geografica gratuita para rancho y parcelas")
public class GeoController {

    private final GeoService geoService;

    public GeoController(GeoService geoService) {
        this.geoService = geoService;
    }

    @GetMapping("/reverse")
    @PreAuthorize("hasAnyRole('OWNER', 'OPERATOR')")
    @Operation(summary = "Geocodificacion inversa: convierte latitud/longitud en municipio, estado y pais")
    public ResponseEntity<GeoUbicacionResponse> reverse(
            @RequestParam double lat,
            @RequestParam double lon) {
        return ResponseEntity.ok(geoService.reverse(lat, lon));
    }

    @GetMapping("/buscar")
    @PreAuthorize("hasAnyRole('OWNER', 'OPERATOR')")
    @Operation(summary = "Busca localidades o municipios por nombre mediante Nominatim")
    public ResponseEntity<List<GeoUbicacionResponse>> buscar(
            @RequestParam String q,
            @RequestParam(defaultValue = "5") int limite) {
        return ResponseEntity.ok(geoService.buscar(q, limite));
    }
}
