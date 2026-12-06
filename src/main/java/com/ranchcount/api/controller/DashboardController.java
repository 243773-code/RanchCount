package com.ranchcount.api.controller;

import com.ranchcount.api.dto.response.DashboardResumenResponse;
import com.ranchcount.api.service.DashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "10. Dashboard Ejecutivo", description = "Resumen ejecutivo unificado en una sola peticion (BFF) en MXN")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/api/v1/dashboard/resumen")
    @PreAuthorize("hasAnyRole('OWNER', 'OPERATOR')")
    @Operation(summary = "Resumen ejecutivo unificado del rancho (ROLE_OPERATOR recibe finanzas=null por seguridad RBAC)")
    public ResponseEntity<DashboardResumenResponse> obtenerResumen(Authentication authentication) {
        boolean esOwner = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_OWNER".equals(a.getAuthority()));
        return ResponseEntity.ok(dashboardService.obtenerResumen(esOwner));
    }
}
