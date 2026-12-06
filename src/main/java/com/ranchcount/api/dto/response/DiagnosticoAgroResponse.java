package com.ranchcount.api.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

@Schema(description = "Diagnostico agronomico satelital en tiempo real para una parcela (Open-Meteo Agro)")
public record DiagnosticoAgroResponse(
        Long loteId,
        String codigoLote,
        String nombreLote,
        String tipoCultivo,
        BigDecimal latitud,
        BigDecimal longitud,
        Double humedadSueloPorcentaje,
        Double temperaturaSueloC,
        Double evapotranspiracionMmDia,
        Integer probabilidadLluviaPorcentaje,
        Double lluviaEsperada3DiasMm,
        Double temperaturaMinC,
        Double temperaturaMaxC,
        Double indiceUvMax,
        String estadoSemaforo,
        String recomendacionAgronomica
) {
}
