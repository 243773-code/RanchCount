package com.ranchcount.api.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ranchcount.api.dto.common.CoordenadaDto;
import com.ranchcount.api.dto.request.RanchoConfigRequest;
import com.ranchcount.api.dto.response.RanchoConfigResponse;
import com.ranchcount.api.entity.RanchoConfig;
import com.ranchcount.api.exception.BusinessRuleException;
import com.ranchcount.api.repository.RanchoConfigRepository;
import com.ranchcount.api.service.RanchoConfigService;
import com.ranchcount.api.util.GeoUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Service
public class RanchoConfigServiceImpl implements RanchoConfigService {

    private static final Logger log = LoggerFactory.getLogger(RanchoConfigServiceImpl.class);
    private static final String DEFAULT_NOMBRE = "Mi Rancho";
    private static final String DEFAULT_PROPOSITO = "Doble propósito";

    private final RanchoConfigRepository ranchoConfigRepository;
    private final ObjectMapper objectMapper;

    public RanchoConfigServiceImpl(RanchoConfigRepository ranchoConfigRepository, ObjectMapper objectMapper) {
        this.ranchoConfigRepository = ranchoConfigRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public RanchoConfigResponse obtenerConfiguracion() {
        RanchoConfig config = obtenerOCrearPorDefecto();
        return RanchoConfigResponse.fromEntity(config, deserializarPoligono(config.getPoligonoJson()));
    }

    @Override
    @Transactional
    public RanchoConfigResponse actualizarConfiguracion(RanchoConfigRequest request) {
        RanchoConfig config = obtenerOCrearPorDefecto();
        config.setNombreRancho(request.nombreRancho().trim());
        config.setProposito(
                (request.proposito() == null || request.proposito().isBlank())
                        ? DEFAULT_PROPOSITO
                        : request.proposito().trim()
        );
        config.setHectareasTotales(request.hectareasTotales());
        config.setUbicacionTexto(
                (request.ubicacionTexto() == null || request.ubicacionTexto().isBlank())
                        ? null
                        : request.ubicacionTexto().trim()
        );

        if (request.poligono() != null) {
            if (request.poligono().isEmpty()) {
                config.setPoligonoJson(null);
                config.setCentroLatitud(null);
                config.setCentroLongitud(null);
                config.setHectareasCalculadasPoligono(null);
            } else if (request.poligono().size() < 3) {
                throw new BusinessRuleException("El poligono del rancho debe contener al menos 3 vertices (o enviarse vacio para eliminarlo)");
            } else {
                List<CoordenadaDto> verticesNormalizados = request.poligono().stream()
                        .map(v -> new CoordenadaDto(
                                v.lat().setScale(6, RoundingMode.HALF_UP),
                                v.lon().setScale(6, RoundingMode.HALF_UP)
                        ))
                        .toList();

                BigDecimal areaHa = GeoUtils.calcularAreaHectareas(verticesNormalizados);
                if (areaHa == null || areaHa.compareTo(BigDecimal.ZERO) <= 0) {
                    throw new BusinessRuleException("Los vertices del poligono no forman un area valida");
                }
                CoordenadaDto centroide = GeoUtils.calcularCentroide(verticesNormalizados);

                try {
                    config.setPoligonoJson(objectMapper.writeValueAsString(verticesNormalizados));
                } catch (Exception ex) {
                    throw new BusinessRuleException("No fue posible serializar el poligono geografico");
                }
                config.setCentroLatitud(centroide.lat());
                config.setCentroLongitud(centroide.lon());
                config.setHectareasCalculadasPoligono(areaHa);
            }
        }

        RanchoConfig saved = ranchoConfigRepository.save(config);
        return RanchoConfigResponse.fromEntity(saved, deserializarPoligono(saved.getPoligonoJson()));
    }

    private RanchoConfig obtenerOCrearPorDefecto() {
        return ranchoConfigRepository.findTopByOrderByIdAsc()
                .orElseGet(() -> {
                    RanchoConfig inicial = new RanchoConfig();
                    inicial.setNombreRancho(DEFAULT_NOMBRE);
                    inicial.setProposito(DEFAULT_PROPOSITO);
                    return ranchoConfigRepository.save(inicial);
                });
    }

    private List<CoordenadaDto> deserializarPoligono(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<CoordenadaDto> lista = objectMapper.readValue(json, new TypeReference<>() {});
            return lista != null ? lista : List.of();
        } catch (Exception ex) {
            log.warn("No se pudo deserializar poligono_json de rancho_config: {}", ex.getMessage());
            return List.of();
        }
    }
}
