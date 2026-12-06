package com.ranchcount.api.util;

import com.ranchcount.api.dto.common.CoordenadaDto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Utilidades geodesicas puras para poligonos de rancho y geocercas de parcelas:
 * - Calculo de area geodesica en hectareas (proyeccion equirectangular local + Shoelace)
 * - Calculo de centroide
 * - Algoritmo Ray-Casting (Point-in-Polygon)
 * - Distancia Haversine en kilometros
 */
public final class GeoUtils {

    private static final double EARTH_RADIUS_METERS = 6_371_008.8;
    private static final double SQ_METERS_PER_HECTARE = 10_000.0;

    private GeoUtils() {
    }

    public static CoordenadaDto calcularCentroide(List<CoordenadaDto> vertices) {
        if (vertices == null || vertices.isEmpty()) {
            return null;
        }
        double sumLat = 0.0;
        double sumLon = 0.0;
        for (CoordenadaDto v : vertices) {
            sumLat += v.lat().doubleValue();
            sumLon += v.lon().doubleValue();
        }
        BigDecimal avgLat = BigDecimal.valueOf(sumLat / vertices.size()).setScale(6, RoundingMode.HALF_UP);
        BigDecimal avgLon = BigDecimal.valueOf(sumLon / vertices.size()).setScale(6, RoundingMode.HALF_UP);
        return new CoordenadaDto(avgLat, avgLon);
    }

    public static BigDecimal calcularAreaHectareas(List<CoordenadaDto> vertices) {
        if (vertices == null || vertices.size() < 3) {
            return null;
        }
        CoordenadaDto centroide = calcularCentroide(vertices);
        double refLatRad = Math.toRadians(centroide.lat().doubleValue());
        double cosRefLat = Math.cos(refLatRad);

        int n = vertices.size();
        double[] xs = new double[n];
        double[] ys = new double[n];

        for (int i = 0; i < n; i++) {
            double latRad = Math.toRadians(vertices.get(i).lat().doubleValue());
            double lonRad = Math.toRadians(vertices.get(i).lon().doubleValue());
            xs[i] = EARTH_RADIUS_METERS * lonRad * cosRefLat;
            ys[i] = EARTH_RADIUS_METERS * latRad;
        }

        double sum = 0.0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            sum += (xs[i] * ys[j]) - (xs[j] * ys[i]);
        }

        double areaSqMeters = Math.abs(sum) / 2.0;
        double areaHectareas = areaSqMeters / SQ_METERS_PER_HECTARE;
        return BigDecimal.valueOf(areaHectareas).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Determina si un punto (lat, lon) se encuentra dentro del poligono mediante Ray-Casting.
     * Retorna null si el poligono no tiene al menos 3 vertices.
     */
    public static Boolean estaDentroDelPoligono(double lat, double lon, List<CoordenadaDto> poligono) {
        if (poligono == null || poligono.size() < 3) {
            return null;
        }
        boolean inside = false;
        int n = poligono.size();
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double yi = poligono.get(i).lat().doubleValue();
            double xi = poligono.get(i).lon().doubleValue();
            double yj = poligono.get(j).lat().doubleValue();
            double xj = poligono.get(j).lon().doubleValue();

            boolean intersecta = ((yi > lat) != (yj > lat))
                    && (lon < (xj - xi) * (lat - yi) / ((yj - yi) == 0.0 ? 1e-12 : (yj - yi)) + xi);
            if (intersecta) {
                inside = !inside;
            }
        }
        return inside;
    }

    /**
     * Distancia Haversine entre dos puntos en kilometros, redondeada a 2 decimales.
     */
    public static Double distanciaKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        double km = (EARTH_RADIUS_METERS / 1000.0) * c;
        return BigDecimal.valueOf(km).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
