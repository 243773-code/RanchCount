package com.ranchcount.api.dto.response;

import com.ranchcount.api.dto.common.CoordenadaDto;
import com.ranchcount.api.entity.RanchoConfig;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "Configuracion persistente del perfil y perimetro geografico del rancho")
public record RanchoConfigResponse(
        Long id,
        String nombreRancho,
        String proposito,
        BigDecimal hectareasTotales,
        String ubicacionTexto,
        List<CoordenadaDto> poligono,
        BigDecimal centroLatitud,
        BigDecimal centroLongitud,
        BigDecimal hectareasCalculadasPoligono,
        LocalDateTime creadoAt,
        LocalDateTime actualizadoAt
) {
    public static RanchoConfigResponse fromEntity(RanchoConfig entity) {
        return fromEntity(entity, List.of());
    }

    public static RanchoConfigResponse fromEntity(RanchoConfig entity, List<CoordenadaDto> poligono) {
        return new RanchoConfigResponse(
                entity.getId(),
                entity.getNombreRancho(),
                entity.getProposito(),
                entity.getHectareasTotales(),
                entity.getUbicacionTexto(),
                poligono != null ? poligono : List.of(),
                entity.getCentroLatitud(),
                entity.getCentroLongitud(),
                entity.getHectareasCalculadasPoligono(),
                entity.getCreadoAt(),
                entity.getActualizadoAt()
        );
    }
}
