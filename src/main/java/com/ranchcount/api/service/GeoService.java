package com.ranchcount.api.service;

import com.ranchcount.api.dto.response.GeoUbicacionResponse;

import java.util.List;

public interface GeoService {

    GeoUbicacionResponse reverse(double latitud, double longitud);

    List<GeoUbicacionResponse> buscar(String query, int limite);
}
