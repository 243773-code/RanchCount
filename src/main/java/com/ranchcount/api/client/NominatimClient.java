package com.ranchcount.api.client;

import com.ranchcount.api.exception.ExternalApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.util.Arrays;
import java.util.List;

@Component
public class NominatimClient {

    private static final Logger log = LoggerFactory.getLogger(NominatimClient.class);

    private final WebClient nominatimWebClient;

    public NominatimClient(@Qualifier("nominatimWebClient") WebClient nominatimWebClient) {
        this.nominatimWebClient = nominatimWebClient;
    }

    public NominatimRawItem reverse(double latitud, double longitud) {
        try {
            NominatimRawItem response = nominatimWebClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/reverse")
                            .queryParam("format", "jsonv2")
                            .queryParam("lat", latitud)
                            .queryParam("lon", longitud)
                            .queryParam("addressdetails", 1)
                            .queryParam("accept-language", "es")
                            .build())
                    .retrieve()
                    .bodyToMono(NominatimRawItem.class)
                    .block();

            if (response == null || response.displayName() == null) {
                throw new ExternalApiException("Nominatim no encontro informacion para las coordenadas indicadas");
            }
            return response;
        } catch (WebClientResponseException ex) {
            log.error("Nominatim /reverse respondio HTTP {}: {}", ex.getStatusCode(), ex.getResponseBodyAsString());
            throw new ExternalApiException("Error al consultar servicio geografico Nominatim (HTTP " + ex.getStatusCode().value() + ")", ex);
        } catch (ExternalApiException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("Error de red al consultar Nominatim /reverse: {}", ex.getMessage());
            throw new ExternalApiException("No fue posible conectar con el servicio geografico Nominatim", ex);
        }
    }

    public List<NominatimRawItem> buscar(String query, int limite) {
        try {
            NominatimRawItem[] items = nominatimWebClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/search")
                            .queryParam("format", "jsonv2")
                            .queryParam("q", query)
                            .queryParam("limit", limite)
                            .queryParam("addressdetails", 1)
                            .queryParam("accept-language", "es")
                            .build())
                    .retrieve()
                    .bodyToMono(NominatimRawItem[].class)
                    .block();

            return items == null ? List.of() : Arrays.asList(items);
        } catch (WebClientResponseException ex) {
            log.error("Nominatim /search respondio HTTP {}: {}", ex.getStatusCode(), ex.getResponseBodyAsString());
            throw new ExternalApiException("Error al buscar ubicacion en Nominatim (HTTP " + ex.getStatusCode().value() + ")", ex);
        } catch (Exception ex) {
            log.error("Error de red al consultar Nominatim /search: {}", ex.getMessage());
            throw new ExternalApiException("No fue posible conectar con el servicio de busqueda Nominatim", ex);
        }
    }
}
