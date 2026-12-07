package com.ranchcount.api.service.impl;

import com.ranchcount.api.client.MetNoClient;
import com.ranchcount.api.client.OpenMeteoClient;
import com.ranchcount.api.client.OpenMeteoRawResponse;
import com.ranchcount.api.dto.response.ClimaResponse;
import com.ranchcount.api.exception.BusinessRuleException;
import com.ranchcount.api.service.ClimaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class ClimaServiceImpl implements ClimaService {

    private static final Logger log = LoggerFactory.getLogger(ClimaServiceImpl.class);
    private static final Duration CACHE_TTL = Duration.ofMinutes(30);
    private static final Duration FALLBACK_CACHE_TTL = Duration.ofMinutes(15);

    private final OpenMeteoClient openMeteoClient;
    private final MetNoClient metNoClient;
    private final double defaultLatitude;
    private final double defaultLongitude;
    private final ConcurrentHashMap<String, CachedClima> cache = new ConcurrentHashMap<>();

    public ClimaServiceImpl(
            OpenMeteoClient openMeteoClient,
            double defaultLatitude,
            double defaultLongitude) {
        this(openMeteoClient, null, defaultLatitude, defaultLongitude);
    }

    @Autowired
    public ClimaServiceImpl(
            OpenMeteoClient openMeteoClient,
            @Autowired(required = false) MetNoClient metNoClient,
            @Value("${app.integrations.open-meteo.default-latitude}") double defaultLatitude,
            @Value("${app.integrations.open-meteo.default-longitude}") double defaultLongitude) {
        this.openMeteoClient = openMeteoClient;
        this.metNoClient = metNoClient;
        this.defaultLatitude = defaultLatitude;
        this.defaultLongitude = defaultLongitude;
    }

    @Override
    public ClimaResponse consultarClimaRancho(Double latitud, Double longitud) {
        double lat = latitud != null ? latitud : defaultLatitude;
        double lon = longitud != null ? longitud : defaultLongitude;

        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            throw new BusinessRuleException("Coordenadas geograficas fuera de rango permitido (lat: -90..90, lon: -180..180)");
        }

        String cacheKey = String.format(Locale.US, "%.2f,%.2f", lat, lon);
        Instant now = Instant.now();
        CachedClima cached = cache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return cached.response();
        }

        try {
            OpenMeteoRawResponse raw = openMeteoClient.obtenerPronostico(lat, lon);
            OpenMeteoRawResponse.CurrentBlock cur = raw.current();

            String condicionActual = traducirCodigoWmo(cur.weatherCode());
            String recomendacion = generarRecomendacionOperativa(
                    cur.temperature2m(),
                    cur.precipitation(),
                    cur.windSpeed10m(),
                    cur.weatherCode()
            );

            List<ClimaResponse.PronosticoDiaItem> pronosticoDias = construirPronosticoDiario(raw.daily());

            ClimaResponse response = new ClimaResponse(
                    raw.latitude(),
                    raw.longitude(),
                    raw.timezone(),
                    raw.elevation(),
                    cur.time(),
                    cur.temperature2m(),
                    cur.apparentTemperature(),
                    cur.relativeHumidity2m(),
                    cur.precipitation(),
                    cur.windSpeed10m(),
                    cur.weatherCode(),
                    condicionActual,
                    recomendacion,
                    pronosticoDias
            );
            cache.put(cacheKey, new CachedClima(response, now.plus(CACHE_TTL)));
            return response;
        } catch (RuntimeException primaryEx) {
            if (cached != null) {
                log.warn("Open-Meteo indisponible ({}); devolviendo lectura en cache previa para {}", primaryEx.getMessage(), cacheKey);
                return cached.response();
            }
            if (metNoClient != null) {
                log.warn("Open-Meteo indisponible ({}); activando respaldo MET Norway para {}", primaryEx.getMessage(), cacheKey);
                ClimaResponse fallback = consultarConMetNo(lat, lon);
                cache.put(cacheKey, new CachedClima(fallback, now.plus(FALLBACK_CACHE_TTL)));
                return fallback;
            }
            throw primaryEx;
        }
    }

    private ClimaResponse consultarConMetNo(double lat, double lon) {
        MetNoClient.MetNoForecast met = metNoClient.obtenerPronostico(lat, lon);
        List<ClimaResponse.PronosticoDiaItem> dias = met.dias().stream()
                .map(d -> new ClimaResponse.PronosticoDiaItem(
                        d.fecha(),
                        d.tempMax(),
                        d.tempMin(),
                        d.lluviaMm(),
                        d.condicion()
                ))
                .toList();

        String baseRec = generarRecomendacionOperativa(met.temperaturaC(), met.precipitacionMm(), met.vientoKmh(), null);
        return new ClimaResponse(
                met.latitud(),
                met.longitud(),
                "America/Mexico_City",
                met.elevacionMetros(),
                met.fechaHoraLectura(),
                met.temperaturaC(),
                met.temperaturaC(),
                met.humedadRelativa(),
                met.precipitacionMm(),
                met.vientoKmh(),
                null,
                met.condicionActual(),
                baseRec + " (Fuente alterna: MET Norway)",
                dias
        );
    }

    private record CachedClima(ClimaResponse response, Instant expiresAt) {
    }

    private List<ClimaResponse.PronosticoDiaItem> construirPronosticoDiario(OpenMeteoRawResponse.DailyBlock daily) {
        List<ClimaResponse.PronosticoDiaItem> lista = new ArrayList<>();
        if (daily == null || daily.time() == null) {
            return lista;
        }
        int dias = daily.time().size();
        for (int i = 0; i < dias; i++) {
            Double max = obtenerSeguro(daily.temperatureMax(), i);
            Double min = obtenerSeguro(daily.temperatureMin(), i);
            Double lluvia = obtenerSeguro(daily.precipitationSum(), i);
            Integer code = obtenerEnteroSeguro(daily.weatherCode(), i);
            lista.add(new ClimaResponse.PronosticoDiaItem(
                    daily.time().get(i),
                    max,
                    min,
                    lluvia,
                    traducirCodigoWmo(code)
            ));
        }
        return lista;
    }

    private Double obtenerSeguro(List<Double> valores, int idx) {
        return (valores != null && idx < valores.size()) ? valores.get(idx) : null;
    }

    private Integer obtenerEnteroSeguro(List<Integer> valores, int idx) {
        return (valores != null && idx < valores.size()) ? valores.get(idx) : null;
    }

    private String traducirCodigoWmo(Integer code) {
        if (code == null) {
            return "No disponible";
        }
        return switch (code) {
            case 0 -> "Cielo despejado";
            case 1, 2 -> "Parcialmente nublado";
            case 3 -> "Nublado";
            case 45, 48 -> "Niebla";
            case 51, 53, 55 -> "Llovizna ligera a moderada";
            case 61, 63, 65 -> "Lluvia";
            case 71, 73, 75 -> "Caida de nieve o granizo fino";
            case 80, 81, 82 -> "Chubascos de lluvia";
            case 95, 96, 99 -> "Tormenta electrica";
            default -> "Condicion meteorologica codigo " + code;
        };
    }

    private String generarRecomendacionOperativa(Double tempC, Double precipMm, Double vientoKmh, Integer wmoCode) {
        if (wmoCode != null && wmoCode >= 95) {
            return "Alerta de tormenta electrica: resguardar ganado y suspender aplicacion de agroquimicos.";
        }
        if (precipMm != null && precipMm > 5.0) {
            return "Lluvia activa significativa: revisar drenaje en lotes de siembra y corrales de paricion.";
        }
        if (tempC != null && tempC >= 35.0) {
            return "Estres termico por calor elevado: asegurar sombra y agua fresca continua en bebederos.";
        }
        if (vientoKmh != null && vientoKmh >= 30.0) {
            return "Viento fuerte: evitar aspersiones agricolas en lotes abiertos por deriva.";
        }
        return "Condiciones favorables para labores ganaderas y agricolas en campo.";
    }
}
