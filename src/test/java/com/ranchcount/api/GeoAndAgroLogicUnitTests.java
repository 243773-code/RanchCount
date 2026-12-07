package com.ranchcount.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ranchcount.api.client.NominatimClient;
import com.ranchcount.api.client.OpenMeteoClient;
import com.ranchcount.api.dto.common.CoordenadaDto;
import com.ranchcount.api.dto.response.DiagnosticoAgroResponse;
import com.ranchcount.api.entity.EstadoCultivo;
import com.ranchcount.api.entity.LoteSiembra;
import com.ranchcount.api.exception.BusinessRuleException;
import com.ranchcount.api.repository.LoteSiembraRepository;
import com.ranchcount.api.repository.RanchoConfigRepository;
import com.ranchcount.api.service.impl.GeoServiceImpl;
import com.ranchcount.api.service.impl.LoteSiembraServiceImpl;
import com.ranchcount.api.util.GeoUtils;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GeoAndAgroLogicUnitTests {

    private MockWebServer mockWebServer;

    @BeforeEach
    void setUp() throws IOException {
        mockWebServer = new MockWebServer();
        mockWebServer.start();
    }

    @AfterEach
    void tearDown() throws IOException {
        mockWebServer.shutdown();
    }

    @Test
    @DisplayName("Logica GeoUtils: area en hectareas, centroide, Ray-Casting (concavo) y Haversine")
    void geoUtilsCalculosYGeocercaCompleta() {
        // Lista menor a 3 vertices debe retornar null
        assertThat(GeoUtils.calcularCentroide(List.of())).isNull();
        assertThat(GeoUtils.calcularAreaHectareas(List.of(
                new CoordenadaDto(new BigDecimal("20.65"), new BigDecimal("-103.35")),
                new CoordenadaDto(new BigDecimal("20.66"), new BigDecimal("-103.35"))
        ))).isNull();
        assertThat(GeoUtils.estaDentroDelPoligono(20.65, -103.35, List.of())).isNull();

        // Cuadrado ~0.01 x 0.01 grados cerca de Guadalajara (~115 ha)
        List<CoordenadaDto> cuadrado = List.of(
                new CoordenadaDto(new BigDecimal("20.650000"), new BigDecimal("-103.350000")),
                new CoordenadaDto(new BigDecimal("20.650000"), new BigDecimal("-103.340000")),
                new CoordenadaDto(new BigDecimal("20.660000"), new BigDecimal("-103.340000")),
                new CoordenadaDto(new BigDecimal("20.660000"), new BigDecimal("-103.350000"))
        );
        BigDecimal areaCuadrado = GeoUtils.calcularAreaHectareas(cuadrado);
        assertThat(areaCuadrado).isBetween(new BigDecimal("100.00"), new BigDecimal("125.00"));

        CoordenadaDto centroide = GeoUtils.calcularCentroide(cuadrado);
        assertThat(centroide.lat()).isEqualByComparingTo("20.655000");
        assertThat(centroide.lon()).isEqualByComparingTo("-103.345000");

        // Triangulo valido > 0
        List<CoordenadaDto> triangulo = List.of(
                new CoordenadaDto(new BigDecimal("20.650000"), new BigDecimal("-103.350000")),
                new CoordenadaDto(new BigDecimal("20.650000"), new BigDecimal("-103.340000")),
                new CoordenadaDto(new BigDecimal("20.660000"), new BigDecimal("-103.345000"))
        );
        assertThat(GeoUtils.calcularAreaHectareas(triangulo)).isGreaterThan(BigDecimal.ZERO);

        // Poligono concavo en forma de L (muesca superior derecha excluida)
        List<CoordenadaDto> poligonoL = List.of(
                new CoordenadaDto(new BigDecimal("20.000000"), new BigDecimal("-103.000000")),
                new CoordenadaDto(new BigDecimal("20.000000"), new BigDecimal("-102.980000")),
                new CoordenadaDto(new BigDecimal("20.010000"), new BigDecimal("-102.980000")),
                new CoordenadaDto(new BigDecimal("20.010000"), new BigDecimal("-102.990000")),
                new CoordenadaDto(new BigDecimal("20.020000"), new BigDecimal("-102.990000")),
                new CoordenadaDto(new BigDecimal("20.020000"), new BigDecimal("-103.000000"))
        );
        assertThat(GeoUtils.estaDentroDelPoligono(20.015, -102.995, poligonoL)).isTrue();
        assertThat(GeoUtils.estaDentroDelPoligono(20.005, -102.985, poligonoL)).isTrue();
        assertThat(GeoUtils.estaDentroDelPoligono(20.015, -102.985, poligonoL)).isFalse(); // En la muesca exterior

        // Distancia Haversine: mismo punto = 0.0; CDMX -> Guadalajara ~460 km
        assertThat(GeoUtils.distanciaKm(19.4326, -99.1332, 19.4326, -99.1332)).isEqualTo(0.0);
        double distCdmxGdl = GeoUtils.distanciaKm(19.4326, -99.1332, 20.6597, -103.3496);
        assertThat(distCdmxGdl).isBetween(445.0, 475.0);
    }

    @Test
    @DisplayName("Logica Agro: los 4 estados del semaforo (HELADA, POSPONER_LLUVIA, RIEGO_RECOMENDADO, HUMEDAD_OPTIMA)")
    void semaforoAgronomicoCuatroEstados() {
        LoteSiembra lote = new LoteSiembra();
        lote.setId(99L);
        lote.setCodigoLote("UNIT-AGRO");
        lote.setNombre("Parcela Pruebas");
        lote.setTipoCultivo("Alfalfa");
        lote.setHectareas(new BigDecimal("10.00"));
        lote.setLatitud(new BigDecimal("20.659700"));
        lote.setLongitud(new BigDecimal("-103.349600"));
        lote.setInversionTotal(new BigDecimal("10000.00"));
        lote.setFechaSiembra(LocalDate.now().minusDays(15));
        lote.setFechaEstimadaCosecha(LocalDate.now().plusDays(60));
        lote.setEstado(EstadoCultivo.EN_CRECIMIENTO);

        LoteSiembraRepository loteRepo = mock(LoteSiembraRepository.class);
        when(loteRepo.findById(99L)).thenReturn(Optional.of(lote));
        RanchoConfigRepository ranchoRepo = mock(RanchoConfigRepository.class);
        when(ranchoRepo.findTopByOrderByIdAsc()).thenReturn(Optional.empty());

        String baseUrl = mockWebServer.url("/v1/forecast").toString();
        OpenMeteoClient agroClient = new OpenMeteoClient(WebClient.builder().baseUrl(baseUrl).build());

        // 1. ALERTA_HELADA (tempMin <= 3.0)
        enqueueAgroMock(0.25, 4.0, 10, 18.0, 1.5, 0.0);
        DiagnosticoAgroResponse r1 = new LoteSiembraServiceImpl(loteRepo, ranchoRepo, new ObjectMapper(), agroClient)
                .obtenerDiagnosticoAgro(99L);
        assertThat(r1.estadoSemaforo()).isEqualTo("ALERTA_HELADA");

        // 2. POSPONER_RIEGO_LLUVIA (probabilidad lluvia >= 60%)
        enqueueAgroMock(0.14, 21.0, 75, 25.0, 12.0, 4.0);
        DiagnosticoAgroResponse r2 = new LoteSiembraServiceImpl(loteRepo, ranchoRepo, new ObjectMapper(), agroClient)
                .obtenerDiagnosticoAgro(99L);
        assertThat(r2.estadoSemaforo()).isEqualTo("POSPONER_RIEGO_LLUVIA");

        // 3. RIEGO_RECOMENDADO (humedad < 18%, sin lluvia ni helada)
        enqueueAgroMock(0.11, 24.0, 15, 29.0, 13.0, 0.5);
        DiagnosticoAgroResponse r3 = new LoteSiembraServiceImpl(loteRepo, ranchoRepo, new ObjectMapper(), agroClient)
                .obtenerDiagnosticoAgro(99L);
        assertThat(r3.estadoSemaforo()).isEqualTo("RIEGO_RECOMENDADO");

        // 4. HUMEDAD_OPTIMA (humedad >= 18%, sin lluvia alta ni helada) + verificacion de cache
        enqueueAgroMock(0.28, 22.0, 20, 26.0, 14.0, 1.0);
        LoteSiembraServiceImpl serviceConCache = new LoteSiembraServiceImpl(loteRepo, ranchoRepo, new ObjectMapper(), agroClient);
        DiagnosticoAgroResponse r4 = serviceConCache.obtenerDiagnosticoAgro(99L);
        assertThat(r4.estadoSemaforo()).isEqualTo("HUMEDAD_OPTIMA");
        DiagnosticoAgroResponse r4Cached = serviceConCache.obtenerDiagnosticoAgro(99L);
        assertThat(r4Cached.estadoSemaforo()).isEqualTo("HUMEDAD_OPTIMA");
    }

    @Test
    @DisplayName("Logica GeoService: validaciones de coordenadas, query corta y clamping de limite")
    void geoServiceValidacionesYClamping() throws InterruptedException {
        String baseUrl = mockWebServer.url("/").toString();
        if (baseUrl.endsWith("/")) baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        NominatimClient nominatimClient = new NominatimClient(WebClient.builder().baseUrl(baseUrl).build());
        GeoServiceImpl geoService = new GeoServiceImpl(nominatimClient);

        assertThatThrownBy(() -> geoService.reverse(95.0, -100.0))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> geoService.reverse(20.0, -200.0))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> geoService.buscar("a", 5))
                .isInstanceOf(BusinessRuleException.class);

        mockWebServer.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .setBody("[]"));
        mockWebServer.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .setBody("[]"));

        geoService.buscar("Zapopan", 0); // debe clamp a 1
        assertThat(mockWebServer.takeRequest().getPath()).contains("limit=1");

        geoService.buscar("Zapopan", 50); // debe clamp a 10
        assertThat(mockWebServer.takeRequest().getPath()).contains("limit=10");
    }

    private void enqueueAgroMock(
            double soilMoisture,
            double soilTemp,
            int rainProb,
            double tempMax,
            double tempMin,
            double rainDay) {
        String json = """
                {
                  "latitude": 20.66,
                  "longitude": -103.35,
                  "timezone": "America/Mexico_City",
                  "hourly": {
                    "time": ["2026-12-06T00:00"],
                    "soil_moisture_0_to_7cm": [%s],
                    "soil_temperature_0cm": [%s],
                    "precipitation_probability": [%d]
                  },
                  "daily": {
                    "time": ["2026-12-06"],
                    "et0_fao_evapotranspiration": [4.20],
                    "temperature_2m_max": [%s],
                    "temperature_2m_min": [%s],
                    "precipitation_sum": [%s],
                    "uv_index_max": [7.5]
                  }
                }
                """.formatted(soilMoisture, soilTemp, rainProb, tempMax, tempMin, rainDay);

        mockWebServer.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .setBody(json));
    }
}
