package com.ranchcount.api.service.impl;

import com.ranchcount.api.client.NominatimClient;
import com.ranchcount.api.client.NominatimRawItem;
import com.ranchcount.api.dto.response.GeoUbicacionResponse;
import com.ranchcount.api.exception.BusinessRuleException;
import com.ranchcount.api.service.GeoService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class GeoServiceImpl implements GeoService {

    private final NominatimClient nominatimClient;

    public GeoServiceImpl(NominatimClient nominatimClient) {
        this.nominatimClient = nominatimClient;
    }

    @Override
    public GeoUbicacionResponse reverse(double latitud, double longitud) {
        if (latitud < -90.0 || latitud > 90.0 || longitud < -180.0 || longitud > 180.0) {
            throw new BusinessRuleException("Coordenadas geograficas fuera de rango permitido (lat: -90..90, lon: -180..180)");
        }
        NominatimRawItem raw = nominatimClient.reverse(latitud, longitud);
        return mapItem(raw, latitud, longitud);
    }

    @Override
    public List<GeoUbicacionResponse> buscar(String query, int limite) {
        if (query == null || query.isBlank() || query.trim().length() < 2) {
            throw new BusinessRuleException("La consulta de busqueda geografica debe tener al menos 2 caracteres");
        }
        String cleanQuery = query.trim();
        if (cleanQuery.length() > 120) {
            cleanQuery = cleanQuery.substring(0, 120);
        }
        int safeLimit = Math.max(1, Math.min(limite, 10));
        return nominatimClient.buscar(cleanQuery, safeLimit).stream()
                .map(item -> mapItem(item, parseDoubleOrNull(item.lat()), parseDoubleOrNull(item.lon())))
                .filter(res -> res.latitud() != null && res.longitud() != null)
                .toList();
    }

    private GeoUbicacionResponse mapItem(NominatimRawItem item, Double fallbackLat, Double fallbackLon) {
        Double lat = parseDoubleOrNull(item.lat());
        Double lon = parseDoubleOrNull(item.lon());
        if (lat == null) lat = fallbackLat;
        if (lon == null) lon = fallbackLon;

        Map<String, Object> address = item.address();
        String municipio = extractFirst(address, "city", "town", "village", "municipality", "county");
        String estado = extractFirst(address, "state", "region");
        String pais = extractFirst(address, "country");

        StringBuilder shortLabel = new StringBuilder();
        if (municipio != null) {
            shortLabel.append(municipio);
        }
        if (estado != null) {
            if (!shortLabel.isEmpty()) shortLabel.append(", ");
            shortLabel.append(estado);
        }
        if (shortLabel.isEmpty() && item.displayName() != null) {
            String[] parts = item.displayName().split(",");
            if (parts.length >= 2) {
                shortLabel.append(parts[0].trim()).append(", ").append(parts[1].trim());
            } else {
                shortLabel.append(item.displayName().trim());
            }
        }
        String ubicacionCorta = shortLabel.toString();
        if (ubicacionCorta.length() > 160) {
            ubicacionCorta = ubicacionCorta.substring(0, 160);
        }

        return new GeoUbicacionResponse(
                lat,
                lon,
                item.displayName(),
                municipio,
                estado,
                pais,
                ubicacionCorta.isBlank() ? null : ubicacionCorta
        );
    }

    private String extractFirst(Map<String, Object> address, String... keys) {
        if (address == null) return null;
        for (String key : keys) {
            Object value = address.get(key);
            if (value instanceof String str && !str.isBlank()) {
                return str.trim();
            }
        }
        return null;
    }

    private Double parseDoubleOrNull(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
