package com.ranchcount.api.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.ranchcount.api.exception.ExternalApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Cliente de respaldo meteorologico gratuito usando MET Norway (api.met.no).
 * No requiere API key (solo User-Agent identificador) y evita caidas cuando
 * Open-Meteo limita temporalmente la IP compartida de un datacenter (HTTP 429).
 */
@Component
public class MetNoClient {

    private static final Logger log = LoggerFactory.getLogger(MetNoClient.class);

    private final WebClient metNoWebClient;

    public MetNoClient(@Qualifier("metNoWebClient") WebClient metNoWebClient) {
        this.metNoWebClient = metNoWebClient;
    }

    public MetNoForecast obtenerPronostico(double latitud, double longitud) {
        try {
            String latStr = String.format(Locale.US, "%.4f", latitud);
            String lonStr = String.format(Locale.US, "%.4f", longitud);

            JsonNode root = metNoWebClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .queryParam("lat", latStr)
                            .queryParam("lon", lonStr)
                            .build())
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block();

            JsonNode timeseries = root != null ? root.path("properties").path("timeseries") : null;
            if (timeseries == null || !timeseries.isArray() || timeseries.isEmpty()) {
                throw new ExternalApiException("MET Norway retorno una respuesta vacia");
            }

            JsonNode first = timeseries.get(0);
            String time = first.path("time").asText(null);
            JsonNode details = first.path("data").path("instant").path("details");
            Double temp = readDouble(details, "air_temperature");
            Double humidityDouble = readDouble(details, "relative_humidity");
            Integer humidity = humidityDouble != null ? (int) Math.round(humidityDouble) : null;
            Double windMs = readDouble(details, "wind_speed");
            Double windKmh = windMs != null ? Math.round(windMs * 3.6 * 10.0) / 10.0 : null;
            Double uv = readDouble(details, "ultraviolet_index_clear_sky");

            JsonNode next6h = first.path("data").path("next_6_hours");
            Double precip6h = readDouble(next6h.path("details"), "precipitation_amount");
            String symbolCode = next6h.path("summary").path("symbol_code").asText("");
            String condicion = traducirSimboloMet(symbolCode);

            Double elevation = null;
            JsonNode coords = root.path("geometry").path("coordinates");
            if (coords.isArray() && coords.size() >= 3 && coords.get(2).isNumber()) {
                elevation = coords.get(2).asDouble();
            }

            Map<String, DayAcc> porDia = new LinkedHashMap<>();
            for (int i = 0; i < Math.min(timeseries.size(), 96); i++) {
                JsonNode item = timeseries.get(i);
                String t = item.path("time").asText("");
                if (t.length() < 10) continue;
                String fecha = t.substring(0, 10);
                DayAcc acc = porDia.computeIfAbsent(fecha, k -> new DayAcc());
                Double tHour = readDouble(item.path("data").path("instant").path("details"), "air_temperature");
                if (tHour != null) {
                    acc.minTemp = acc.minTemp == null ? tHour : Math.min(acc.minTemp, tHour);
                    acc.maxTemp = acc.maxTemp == null ? tHour : Math.max(acc.maxTemp, tHour);
                }
                Double rain1h = readDouble(item.path("data").path("next_1_hours").path("details"), "precipitation_amount");
                if (rain1h != null) {
                    acc.rainSum += rain1h;
                }
                if (acc.symbol == null) {
                    String s1 = item.path("data").path("next_1_hours").path("summary").path("symbol_code").asText("");
                    if (!s1.isBlank()) acc.symbol = s1;
                }
            }

            List<MetNoDay> dias = new ArrayList<>();
            for (Map.Entry<String, DayAcc> e : porDia.entrySet()) {
                if (dias.size() >= 5) break;
                DayAcc a = e.getValue();
                dias.add(new MetNoDay(
                        e.getKey(),
                        a.maxTemp != null ? Math.round(a.maxTemp * 10.0) / 10.0 : temp,
                        a.minTemp != null ? Math.round(a.minTemp * 10.0) / 10.0 : temp,
                        Math.round(a.rainSum * 10.0) / 10.0,
                        traducirSimboloMet(a.symbol != null ? a.symbol : symbolCode)
                ));
            }

            return new MetNoForecast(
                    latitud,
                    longitud,
                    elevation,
                    time != null ? time : LocalDate.now().toString(),
                    temp,
                    humidity,
                    precip6h,
                    windKmh,
                    uv,
                    condicion,
                    dias
            );
        } catch (ExternalApiException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("Error al consultar respaldo MET Norway: {}", ex.getMessage());
            throw new ExternalApiException("No fue posible consultar el respaldo meteorologico MET Norway", ex);
        }
    }

    private Double readDouble(JsonNode node, String field) {
        if (node == null || node.isMissingNode()) return null;
        JsonNode val = node.get(field);
        return (val != null && val.isNumber()) ? val.asDouble() : null;
    }

    private String traducirSimboloMet(String symbol) {
        if (symbol == null || symbol.isBlank()) return "Condicion estable";
        String s = symbol.toLowerCase(Locale.ROOT);
        if (s.contains("thunder")) return "Tormenta electrica";
        if (s.contains("heavyrain")) return "Lluvia fuerte";
        if (s.contains("rain")) return "Lluvia";
        if (s.contains("fog")) return "Niebla";
        if (s.contains("cloudy") || s.contains("overcast")) return "Nublado";
        if (s.contains("partlycloudy") || s.contains("fair")) return "Parcialmente nublado";
        if (s.contains("clearsky")) return "Cielo despejado";
        return "Condicion estable";
    }

    private static class DayAcc {
        Double minTemp;
        Double maxTemp;
        double rainSum = 0.0;
        String symbol;
    }

    public record MetNoDay(
            String fecha,
            Double tempMax,
            Double tempMin,
            Double lluviaMm,
            String condicion
    ) {
    }

    public record MetNoForecast(
            Double latitud,
            Double longitud,
            Double elevacionMetros,
            String fechaHoraLectura,
            Double temperaturaC,
            Integer humedadRelativa,
            Double precipitacionMm,
            Double vientoKmh,
            Double indiceUv,
            String condicionActual,
            List<MetNoDay> dias
    ) {
    }
}
