package com.ranchcount.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Resumen ejecutivo unificado del rancho (ganado, agricultura, geocerca y finanzas en MXN solo para ROLE_OWNER)")
public record DashboardResumenResponse(
        RanchoResumen rancho,
        GanadoResumen ganado,
        AgriculturaResumen agricultura,
        @Schema(description = "Resumen financiero en MXN (null cuando consulta ROLE_OPERATOR)")
        FinanzasResumen finanzas
) {
    public record RanchoResumen(
            String nombreRancho,
            String proposito,
            String ubicacionTexto,
            BigDecimal hectareasTotales,
            BigDecimal hectareasCalculadasPoligono,
            boolean tienePoligono,
            int verticesPoligono,
            BigDecimal centroLatitud,
            BigDecimal centroLongitud
    ) {
    }

    public record GanadoResumen(
            long totalRegistrados,
            long totalActivos,
            long machosActivos,
            long hembrasActivas,
            long vacasCargadas,
            long enLactancia,
            long proximosPartos7Dias,
            BigDecimal pesoTotalActivoKg
    ) {
    }

    public record AgriculturaResumen(
            long totalLotes,
            long lotesActivos,
            BigDecimal hectareasSembradasActivas,
            long lotesConCoordenadas,
            long lotesFueraDelRancho,
            String proximoLoteACosechar,
            Long diasParaProximaCosecha
    ) {
    }

    public record FinanzasResumen(
            BigDecimal totalIngresosMxn,
            BigDecimal totalEgresosMxn,
            BigDecimal balanceNetoMxn
    ) {
    }
}
