package com.ranchcount.api.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ranchcount.api.client.MetNoClient;
import com.ranchcount.api.client.OpenMeteoAgroRawResponse;
import com.ranchcount.api.client.OpenMeteoClient;
import com.ranchcount.api.dto.common.CoordenadaDto;
import com.ranchcount.api.dto.request.LoteSiembraRequest;
import com.ranchcount.api.dto.response.DiagnosticoAgroResponse;
import com.ranchcount.api.dto.response.LoteSiembraResponse;
import com.ranchcount.api.entity.EstadoCultivo;
import com.ranchcount.api.entity.LoteSiembra;
import com.ranchcount.api.entity.RanchoConfig;
import com.ranchcount.api.exception.BusinessRuleException;
import com.ranchcount.api.exception.DuplicateResourceException;
import com.ranchcount.api.exception.ResourceNotFoundException;
import com.ranchcount.api.repository.LoteSiembraRepository;
import com.ranchcount.api.repository.RanchoConfigRepository;
import com.ranchcount.api.service.LoteSiembraService;
import com.ranchcount.api.util.GeoUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class LoteSiembraServiceImpl implements LoteSiembraService {

    private static final Logger log = LoggerFactory.getLogger(LoteSiembraServiceImpl.class);
    private static final Duration AGRO_CACHE_TTL = Duration.ofMinutes(30);
    private static final Duration AGRO_FALLBACK_TTL = Duration.ofMinutes(15);

    private final LoteSiembraRepository loteSiembraRepository;
    private final RanchoConfigRepository ranchoConfigRepository;
    private final ObjectMapper objectMapper;
    private final OpenMeteoClient openMeteoClient;
    private final MetNoClient metNoClient;
    private final ConcurrentHashMap<String, CachedAgro> agroCache = new ConcurrentHashMap<>();

    public LoteSiembraServiceImpl(
            LoteSiembraRepository loteSiembraRepository,
            RanchoConfigRepository ranchoConfigRepository,
            ObjectMapper objectMapper,
            OpenMeteoClient openMeteoClient) {
        this(loteSiembraRepository, ranchoConfigRepository, objectMapper, openMeteoClient, null);
    }

    @Autowired
    public LoteSiembraServiceImpl(
            LoteSiembraRepository loteSiembraRepository,
            RanchoConfigRepository ranchoConfigRepository,
            ObjectMapper objectMapper,
            OpenMeteoClient openMeteoClient,
            @Autowired(required = false) MetNoClient metNoClient) {
        this.loteSiembraRepository = loteSiembraRepository;
        this.ranchoConfigRepository = ranchoConfigRepository;
        this.objectMapper = objectMapper;
        this.openMeteoClient = openMeteoClient;
        this.metNoClient = metNoClient;
    }

    @Override
    @Transactional(readOnly = true)
    public List<LoteSiembraResponse> listar(EstadoCultivo estado) {
        List<LoteSiembra> lotes = (estado != null)
                ? loteSiembraRepository.findByEstadoOrderByFechaSiembraDesc(estado)
                : loteSiembraRepository.findAllByOrderByFechaSiembraDesc();

        RanchoGeoContext geoContext = cargarGeoContextRancho();
        return lotes.stream()
                .map(lote -> construirRespuesta(lote, geoContext))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public LoteSiembraResponse obtenerPorId(Long id) {
        LoteSiembra lote = loteSiembraRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("LoteSiembra", "id", id));
        return construirRespuesta(lote, cargarGeoContextRancho());
    }

    @Override
    @Transactional(readOnly = true)
    public DiagnosticoAgroResponse obtenerDiagnosticoAgro(Long id) {
        LoteSiembra lote = loteSiembraRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("LoteSiembra", "id", id));

        if (lote.getLatitud() == null || lote.getLongitud() == null) {
            throw new BusinessRuleException(
                    "El lote no tiene coordenadas GPS registradas. Edita el lote para agregar latitud y longitud."
            );
        }

        double lat = lote.getLatitud().doubleValue();
        double lon = lote.getLongitud().doubleValue();
        String cacheKey = String.format(Locale.US, "%d:%.3f,%.3f", lote.getId(), lat, lon);
        Instant now = Instant.now();
        CachedAgro cached = agroCache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return cached.response();
        }

        try {
            OpenMeteoAgroRawResponse raw = openMeteoClient.obtenerDiagnosticoAgro(lat, lon);

            int hourIdx = resolverIndiceHoraActual(raw.hourly() != null ? raw.hourly().time() : null);

            Double humedadSueloVol = extraerDouble(raw.hourly() != null ? raw.hourly().soilMoisture0To7cm() : null, hourIdx);
            Double humedadSueloPct = humedadSueloVol != null
                    ? BigDecimal.valueOf(humedadSueloVol * 100.0).setScale(1, RoundingMode.HALF_UP).doubleValue()
                    : null;
            Double tempSuelo = redondear1(extraerDouble(raw.hourly() != null ? raw.hourly().soilTemperature0cm() : null, hourIdx));
            Integer probLluviaMax24h = calcularProbabilidadLluvia24h(
                    raw.hourly() != null ? raw.hourly().precipitationProbability() : null,
                    hourIdx
            );

            Double et0Hoy = redondear2(extraerDouble(raw.daily() != null ? raw.daily().et0FaoEvapotranspiration() : null, 0));
            Double tempMaxHoy = redondear1(extraerDouble(raw.daily() != null ? raw.daily().temperatureMax() : null, 0));
            Double tempMinHoy = redondear1(extraerDouble(raw.daily() != null ? raw.daily().temperatureMin() : null, 0));
            Double uvMaxHoy = redondear1(extraerDouble(raw.daily() != null ? raw.daily().uvIndexMax() : null, 0));
            Double lluvia3Dias = sumarValores(raw.daily() != null ? raw.daily().precipitationSum() : null);

            EvaluacionSemaforo eval = evaluarSemaforo(humedadSueloPct, probLluviaMax24h, lluvia3Dias, tempMinHoy, et0Hoy);

            DiagnosticoAgroResponse response = new DiagnosticoAgroResponse(
                    lote.getId(),
                    lote.getCodigoLote(),
                    lote.getNombre(),
                    lote.getTipoCultivo(),
                    lote.getLatitud(),
                    lote.getLongitud(),
                    humedadSueloPct,
                    tempSuelo,
                    et0Hoy,
                    probLluviaMax24h,
                    lluvia3Dias,
                    tempMinHoy,
                    tempMaxHoy,
                    uvMaxHoy,
                    eval.estado(),
                    eval.recomendacion()
            );
            agroCache.put(cacheKey, new CachedAgro(response, now.plus(AGRO_CACHE_TTL)));
            return response;
        } catch (RuntimeException primaryEx) {
            if (cached != null) {
                log.warn("Open-Meteo Agro indisponible ({}); devolviendo diagnostico cacheado para lote {}", primaryEx.getMessage(), lote.getId());
                return cached.response();
            }
            if (metNoClient != null) {
                log.warn("Open-Meteo Agro indisponible ({}); construyendo diagnostico de respaldo con MET Norway para lote {}", primaryEx.getMessage(), lote.getId());
                DiagnosticoAgroResponse fallback = construirDiagnosticoRespaldo(lote, lat, lon);
                agroCache.put(cacheKey, new CachedAgro(fallback, now.plus(AGRO_FALLBACK_TTL)));
                return fallback;
            }
            throw primaryEx;
        }
    }

    private DiagnosticoAgroResponse construirDiagnosticoRespaldo(LoteSiembra lote, double lat, double lon) {
        MetNoClient.MetNoForecast met = metNoClient.obtenerPronostico(lat, lon);
        Double lluvia3Dias = met.dias().stream()
                .limit(3)
                .map(MetNoClient.MetNoDay::lluviaMm)
                .filter(v -> v != null)
                .reduce(0.0, Double::sum);
        lluvia3Dias = redondear2(lluvia3Dias);
        Double tempMinHoy = met.dias().isEmpty() ? met.temperaturaC() : met.dias().get(0).tempMin();
        Double tempMaxHoy = met.dias().isEmpty() ? met.temperaturaC() : met.dias().get(0).tempMax();
        Integer probLluvia = (lluvia3Dias != null && lluvia3Dias >= 5.0) ? 70 : 15;

        // Estimacion conservadora de humedad superficial basada en humedad relativa y lluvia proyectada
        Double humedadEstimada = met.humedadRelativa() != null
                ? redondear1(Math.max(10.0, Math.min(45.0, met.humedadRelativa() * 0.32)))
                : null;
        EvaluacionSemaforo eval = evaluarSemaforo(humedadEstimada, probLluvia, lluvia3Dias, tempMinHoy, null);

        return new DiagnosticoAgroResponse(
                lote.getId(),
                lote.getCodigoLote(),
                lote.getNombre(),
                lote.getTipoCultivo(),
                lote.getLatitud(),
                lote.getLongitud(),
                humedadEstimada,
                met.temperaturaC(),
                null,
                probLluvia,
                lluvia3Dias,
                tempMinHoy,
                tempMaxHoy,
                met.indiceUv(),
                eval.estado(),
                eval.recomendacion() + " (Estimado con MET Norway por saturacion temporal de Open-Meteo)"
        );
    }

    private record CachedAgro(DiagnosticoAgroResponse response, Instant expiresAt) {
    }

    @Override
    @Transactional
    public LoteSiembraResponse crear(LoteSiembraRequest request) {
        String codigoNormalizado = request.codigoLote().trim().toUpperCase();
        if (loteSiembraRepository.existsByCodigoLoteIgnoreCase(codigoNormalizado)) {
            throw new DuplicateResourceException("Ya existe un lote de siembra con el codigo: " + codigoNormalizado);
        }

        validarFechasCultivo(request);
        validarCoordenadas(request.latitud(), request.longitud());

        LoteSiembra lote = new LoteSiembra();
        mapearCampos(lote, request, codigoNormalizado);

        return construirRespuesta(loteSiembraRepository.save(lote), cargarGeoContextRancho());
    }

    @Override
    @Transactional
    public LoteSiembraResponse actualizar(Long id, LoteSiembraRequest request) {
        LoteSiembra lote = loteSiembraRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("LoteSiembra", "id", id));

        String codigoNormalizado = request.codigoLote().trim().toUpperCase();
        if (!lote.getCodigoLote().equalsIgnoreCase(codigoNormalizado)
                && loteSiembraRepository.existsByCodigoLoteIgnoreCase(codigoNormalizado)) {
            throw new DuplicateResourceException("Ya existe otro lote de siembra con el codigo: " + codigoNormalizado);
        }

        validarFechasCultivo(request);
        validarCoordenadas(request.latitud(), request.longitud());
        mapearCampos(lote, request, codigoNormalizado);

        return construirRespuesta(loteSiembraRepository.save(lote), cargarGeoContextRancho());
    }

    @Override
    @Transactional
    public void eliminar(Long id) {
        LoteSiembra lote = loteSiembraRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("LoteSiembra", "id", id));
        loteSiembraRepository.delete(lote);
    }

    private RanchoGeoContext cargarGeoContextRancho() {
        RanchoConfig config = ranchoConfigRepository.findTopByOrderByIdAsc().orElse(null);
        if (config == null || config.getPoligonoJson() == null || config.getPoligonoJson().isBlank()) {
            return new RanchoGeoContext(List.of(), null, null);
        }
        try {
            List<CoordenadaDto> vertices = objectMapper.readValue(config.getPoligonoJson(), new TypeReference<>() {});
            return new RanchoGeoContext(
                    vertices != null ? vertices : List.of(),
                    config.getCentroLatitud(),
                    config.getCentroLongitud()
            );
        } catch (Exception ex) {
            log.warn("Error leyendo poligono_json del rancho: {}", ex.getMessage());
            return new RanchoGeoContext(List.of(), config.getCentroLatitud(), config.getCentroLongitud());
        }
    }

    private LoteSiembraResponse construirRespuesta(LoteSiembra lote, RanchoGeoContext geoContext) {
        Boolean dentro = null;
        Double distanciaKm = null;
        if (lote.getLatitud() != null && lote.getLongitud() != null) {
            double lat = lote.getLatitud().doubleValue();
            double lon = lote.getLongitud().doubleValue();
            if (geoContext.poligono().size() >= 3) {
                dentro = GeoUtils.estaDentroDelPoligono(lat, lon, geoContext.poligono());
            }
            if (geoContext.centroLatitud() != null && geoContext.centroLongitud() != null) {
                distanciaKm = GeoUtils.distanciaKm(
                        lat,
                        lon,
                        geoContext.centroLatitud().doubleValue(),
                        geoContext.centroLongitud().doubleValue()
                );
            }
        }
        return LoteSiembraResponse.fromEntity(lote, dentro, distanciaKm);
    }

    private int resolverIndiceHoraActual(List<String> times) {
        if (times == null || times.isEmpty()) {
            return 0;
        }
        String prefix = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH"));
        for (int i = 0; i < times.size(); i++) {
            if (times.get(i) != null && times.get(i).startsWith(prefix)) {
                return i;
            }
        }
        return 0;
    }

    private Integer calcularProbabilidadLluvia24h(List<Integer> probs, int startIdx) {
        if (probs == null || probs.isEmpty()) {
            return null;
        }
        int from = Math.max(0, Math.min(startIdx, probs.size() - 1));
        int to = Math.min(probs.size(), from + 24);
        Integer max = null;
        for (int i = from; i < to; i++) {
            Integer val = probs.get(i);
            if (val != null && (max == null || val > max)) {
                max = val;
            }
        }
        return max;
    }

    private Double extraerDouble(List<Double> lista, int idx) {
        if (lista == null || idx < 0 || idx >= lista.size()) {
            return null;
        }
        return lista.get(idx);
    }

    private Double sumarValores(List<Double> lista) {
        if (lista == null || lista.isEmpty()) {
            return null;
        }
        double sum = 0.0;
        boolean hasValue = false;
        for (Double v : lista) {
            if (v != null) {
                sum += v;
                hasValue = true;
            }
        }
        return hasValue ? redondear2(sum) : null;
    }

    private Double redondear1(Double val) {
        return val == null ? null : BigDecimal.valueOf(val).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }

    private Double redondear2(Double val) {
        return val == null ? null : BigDecimal.valueOf(val).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    private EvaluacionSemaforo evaluarSemaforo(
            Double humedadPct,
            Integer probLluvia24h,
            Double lluvia3DiasMm,
            Double tempMinC,
            Double et0MmDia) {
        if (tempMinC != null && tempMinC <= 3.0) {
            return new EvaluacionSemaforo(
                    "ALERTA_HELADA",
                    "Riesgo de baja temperatura (" + tempMinC + " °C). Proteger brotes tiernos y suspender riegos nocturnos."
            );
        }
        if ((probLluvia24h != null && probLluvia24h >= 60) || (lluvia3DiasMm != null && lluvia3DiasMm >= 12.0)) {
            return new EvaluacionSemaforo(
                    "POSPONER_RIEGO_LLUVIA",
                    "Alta probabilidad de precipitacion proxima (" + (probLluvia24h != null ? probLluvia24h + "%" : "lluvia esperada")
                            + "). Posponer riego para evitar lixiviacion y ahorrar agua."
            );
        }
        if (humedadPct != null && humedadPct < 18.0) {
            return new EvaluacionSemaforo(
                    "RIEGO_RECOMENDADO",
                    "Humedad superficial baja (" + humedadPct + "%)"
                            + (et0MmDia != null ? " con demanda ET0 de " + et0MmDia + " mm/dia" : "")
                            + ". Programar riego de reposicion en la parcela."
            );
        }
        return new EvaluacionSemaforo(
                "HUMEDAD_OPTIMA",
                "Humedad de suelo adecuada"
                        + (humedadPct != null ? " (" + humedadPct + "%)" : "")
                        + ". Mantener monitoreo regular de cultivo."
        );
    }

    private record RanchoGeoContext(List<CoordenadaDto> poligono, BigDecimal centroLatitud, BigDecimal centroLongitud) {
    }

    private record EvaluacionSemaforo(String estado, String recomendacion) {
    }

    private void validarFechasCultivo(LoteSiembraRequest request) {
        if (!request.fechaEstimadaCosecha().isAfter(request.fechaSiembra())) {
            throw new BusinessRuleException(
                    "La fecha estimada de cosecha debe ser estrictamente posterior a la fecha de siembra"
            );
        }
    }

    private void validarCoordenadas(BigDecimal latitud, BigDecimal longitud) {
        if ((latitud != null) != (longitud != null)) {
            throw new BusinessRuleException(
                    "Debe proporcionar tanto la latitud como la longitud del lote"
            );
        }
    }

    private void mapearCampos(LoteSiembra lote, LoteSiembraRequest request, String codigoNormalizado) {
        lote.setCodigoLote(codigoNormalizado);
        lote.setNombre(request.nombre().trim());
        lote.setTipoCultivo(request.tipoCultivo().trim());
        lote.setHectareas(request.hectareas().setScale(2, RoundingMode.HALF_UP));
        lote.setLatitud(request.latitud() != null ? request.latitud().setScale(6, RoundingMode.HALF_UP) : null);
        lote.setLongitud(request.longitud() != null ? request.longitud().setScale(6, RoundingMode.HALF_UP) : null);
        lote.setInversionTotal(request.inversionTotal().setScale(2, RoundingMode.HALF_UP));
        lote.setFechaSiembra(request.fechaSiembra());
        lote.setFechaEstimadaCosecha(request.fechaEstimadaCosecha());
        lote.setEstado(request.estado());
        lote.setObservaciones(
                request.observaciones() == null || request.observaciones().isBlank()
                        ? null
                        : request.observaciones().trim()
        );
    }
}
