package com.ranchcount.api;

import com.ranchcount.api.client.MetNoClient;
import com.ranchcount.api.client.NominatimClient;
import com.ranchcount.api.client.OpenMeteoClient;
import com.ranchcount.api.client.TelegramAlertClient;
import com.ranchcount.api.dto.response.AlertaPartoResultadoResponse;
import com.ranchcount.api.dto.response.ClimaResponse;
import com.ranchcount.api.dto.response.DiagnosticoAgroResponse;
import com.ranchcount.api.dto.response.GeoUbicacionResponse;
import com.ranchcount.api.entity.Bovino;
import com.ranchcount.api.entity.EstadoBovino;
import com.ranchcount.api.entity.EstadoCultivo;
import com.ranchcount.api.entity.LoteSiembra;
import com.ranchcount.api.entity.SexoBovino;
import com.ranchcount.api.repository.BovinoRepository;
import com.ranchcount.api.repository.LoteSiembraRepository;
import com.ranchcount.api.repository.RanchoConfigRepository;
import com.ranchcount.api.service.AlertaPartoService;
import com.ranchcount.api.service.ClimaService;
import com.ranchcount.api.service.GeoService;
import com.ranchcount.api.service.impl.AlertaPartoServiceImpl;
import com.ranchcount.api.service.impl.ClimaServiceImpl;
import com.ranchcount.api.service.impl.GeoServiceImpl;
import com.ranchcount.api.service.impl.LoteSiembraServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ExternalClientsIntegrationTests {

  private MockWebServer mockWebServer;

  @Autowired
  private BovinoRepository bovinoRepository;

  @Autowired
  private LoteSiembraRepository loteSiembraRepository;

  @Autowired
  private RanchoConfigRepository ranchoConfigRepository;

  @Autowired
  private ObjectMapper objectMapper;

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
  @DisplayName("4. Consumo de Open-Meteo API mediante WebClient y mapeo meteorologico")
  void consumoOpenMeteoViaWebClient() throws InterruptedException {
    String openMeteoMockJson = """
        {
          "latitude": 20.66,
          "longitude": -103.35,
          "timezone": "America/Mexico_City",
          "elevation": 1560.0,
          "current": {
            "time": "2026-11-03T12:00",
            "temperature_2m": 26.4,
            "relative_humidity_2m": 48,
            "apparent_temperature": 25.9,
            "precipitation": 0.0,
            "weather_code": 0,
            "wind_speed_10m": 11.2
          },
          "daily": {
            "time": ["2026-11-03", "2026-11-04"],
            "weather_code": [0, 61],
            "temperature_2m_max": [28.0, 24.5],
            "temperature_2m_min": [13.2, 14.0],
            "precipitation_sum": [0.0, 8.4]
          }
        }
        """;

    mockWebServer.enqueue(new MockResponse()
        .setResponseCode(200)
        .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
        .setBody(openMeteoMockJson));

    String baseUrl = mockWebServer.url("/v1/forecast").toString();
    WebClient webClient = WebClient.builder().baseUrl(baseUrl).build();
    OpenMeteoClient client = new OpenMeteoClient(webClient);
    ClimaService climaService = new ClimaServiceImpl(client, 20.6597, -103.3496);

    ClimaResponse respuesta = climaService.consultarClimaRancho(null, null);

    assertThat(respuesta.temperaturaActualC()).isEqualTo(26.4);
    assertThat(respuesta.condicionActual()).isEqualTo("Cielo despejado");
    assertThat(respuesta.pronosticoProximosDias()).hasSize(2);
    assertThat(respuesta.pronosticoProximosDias().get(1).condicion()).isEqualTo("Lluvia");

    RecordedRequest recordedRequest = mockWebServer.takeRequest();
    assertThat(recordedRequest.getPath()).contains("latitude=20.6597");
    assertThat(recordedRequest.getPath()).contains("longitude=-103.3496");
  }

  @Test
  @DisplayName("5. Scheduler/Servicio de Alertas consume Telegram Bot API para bovino <= 7 dias de parto")
  void envioAlertaTelegramPartoProximo() throws InterruptedException {
    // Registrar hembra CARGADA a 5 dias de parir
    Bovino vacaProxima = new Bovino();
    vacaProxima.setAreteCodigo("MX-ALERTA-007");
    vacaProxima.setNombre("Luna");
    vacaProxima.setRaza("Holstein");
    vacaProxima.setSexo(SexoBovino.HEMBRA);
    vacaProxima.setPesoKg(new BigDecimal("510.00"));
    vacaProxima.setEstado(EstadoBovino.CARGADA);
    vacaProxima.setFechaMonta(LocalDate.now().minusDays(278));
    vacaProxima.setFechaEstimadaParto(LocalDate.now().plusDays(5));
    bovinoRepository.save(vacaProxima);

    mockWebServer.enqueue(new MockResponse()
        .setResponseCode(200)
        .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
        .setBody("{\"ok\": true, \"result\": {\"message_id\": 1}}"));

    String telegramBaseUrl = mockWebServer.url("/").toString();
    // Quitar barra final si la hay para evitar dobles barras
    if (telegramBaseUrl.endsWith("/")) {
      telegramBaseUrl = telegramBaseUrl.substring(0, telegramBaseUrl.length() - 1);
    }

    WebClient webClient = WebClient.builder().baseUrl(telegramBaseUrl).build();
    TelegramAlertClient telegramClient = new TelegramAlertClient(
        webClient,
        "123456:ABC-DEF1234ghIkl-zyx57W2v1u123ew11",
        "987654321",
        true);

    AlertaPartoService alertaService = new AlertaPartoServiceImpl(
        bovinoRepository,
        telegramClient,
        7,
        "987654321");

    AlertaPartoResultadoResponse resultado = alertaService.procesarAlertasPartosProximos(false);

    assertThat(resultado.alertasEnviadasExitosamente()).isGreaterThanOrEqualTo(1);
    assertThat(resultado.aretesNotificados()).contains("MX-ALERTA-007");

    RecordedRequest request = mockWebServer.takeRequest();
    assertThat(request.getPath()).contains("/bot123456:ABC-DEF1234ghIkl-zyx57W2v1u123ew11/sendMessage");
    assertThat(request.getPath()).contains("chat_id=987654321");
    assertThat(request.getPath()).contains("MX-ALERTA-007");

    // Una segunda ejecucion el mismo dia sin forzar no debe duplicar mensajes
    AlertaPartoResultadoResponse segundaEjecucion = alertaService.procesarAlertasPartosProximos(false);
    assertThat(segundaEjecucion.aretesNotificados()).doesNotContain("MX-ALERTA-007");
    assertThat(segundaEjecucion.alertasOmitidasYaNotificadasHoy()).isGreaterThanOrEqualTo(1);
  }

  @Test
  @DisplayName("6. Nominatim Client: geocodificacion inversa y busqueda con User-Agent requerido")
  void consumoNominatimReverseYBusqueda() throws InterruptedException {
    String reverseJson = """
        {
          "lat": "20.659700",
          "lon": "-103.349600",
          "display_name": "Guadalajara, Jalisco, Mexico",
          "type": "administrative",
          "address": {
            "city": "Guadalajara",
            "state": "Jalisco",
            "country": "México"
          }
        }
        """;
    String searchJson = """
        [
          {
            "lat": "18.653100",
            "lon": "-91.816900",
            "display_name": "Ciudad del Carmen, Campeche, Mexico",
            "type": "city",
            "address": {
              "city": "Ciudad del Carmen",
              "state": "Campeche",
              "country": "México"
            }
          }
        ]
        """;

    mockWebServer.enqueue(new MockResponse()
        .setResponseCode(200)
        .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
        .setBody(reverseJson));
    mockWebServer.enqueue(new MockResponse()
        .setResponseCode(200)
        .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
        .setBody(searchJson));

    String baseUrl = mockWebServer.url("/").toString();
    if (baseUrl.endsWith("/")) baseUrl = baseUrl.substring(0, baseUrl.length() - 1);

    WebClient webClient = WebClient.builder()
        .baseUrl(baseUrl)
        .defaultHeader(HttpHeaders.USER_AGENT, "RanchCount-Test/1.0")
        .build();
    GeoService geoService = new GeoServiceImpl(new NominatimClient(webClient));

    GeoUbicacionResponse rev = geoService.reverse(20.6597, -103.3496);
    assertThat(rev.municipioOCiudad()).isEqualTo("Guadalajara");
    assertThat(rev.estado()).isEqualTo("Jalisco");
    assertThat(rev.ubicacionCorta()).isEqualTo("Guadalajara, Jalisco");

    var req1 = mockWebServer.takeRequest();
    assertThat(req1.getHeader(HttpHeaders.USER_AGENT)).isEqualTo("RanchCount-Test/1.0");
    assertThat(req1.getPath()).contains("/reverse");

    var results = geoService.buscar("Ciudad del Carmen", 5);
    assertThat(results).hasSize(1);
    assertThat(results.get(0).ubicacionCorta()).isEqualTo("Ciudad del Carmen, Campeche");
  }

  @Test
  @DisplayName("7. Open-Meteo Agro: diagnostico de humedad de suelo y semaforo de riego para parcela")
  void consumoOpenMeteoAgroDiagnosticoLote() {
    LoteSiembra lote = new LoteSiembra();
    lote.setCodigoLote("LOTE-AGRO-01");
    lote.setNombre("Parcela Norte");
    lote.setTipoCultivo("Maiz Forrajero");
    lote.setHectareas(new BigDecimal("10.00"));
    lote.setLatitud(new BigDecimal("20.660000"));
    lote.setLongitud(new BigDecimal("-103.350000"));
    lote.setInversionTotal(new BigDecimal("25000.00"));
    lote.setFechaSiembra(LocalDate.now().minusDays(20));
    lote.setFechaEstimadaCosecha(LocalDate.now().plusDays(90));
    lote.setEstado(EstadoCultivo.EN_CRECIMIENTO);
    lote = loteSiembraRepository.save(lote);

    String agroJson = """
        {
          "latitude": 20.66,
          "longitude": -103.35,
          "timezone": "America/Mexico_City",
          "hourly": {
            "time": ["2026-12-06T00:00", "2026-12-06T01:00"],
            "soil_moisture_0_to_7cm": [0.12, 0.13],
            "soil_temperature_0cm": [22.5, 21.8],
            "precipitation_probability": [10, 15]
          },
          "daily": {
            "time": ["2026-12-06", "2026-12-07", "2026-12-08"],
            "et0_fao_evapotranspiration": [4.35, 4.10, 4.00],
            "temperature_2m_max": [29.0, 28.5, 27.9],
            "temperature_2m_min": [13.5, 14.0, 13.8],
            "precipitation_sum": [0.0, 1.2, 0.5],
            "uv_index_max": [8.4, 8.1, 7.9]
          }
        }
        """;

    mockWebServer.enqueue(new MockResponse()
        .setResponseCode(200)
        .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
        .setBody(agroJson));

    String baseUrl = mockWebServer.url("/v1/forecast").toString();
    OpenMeteoClient agroClient = new OpenMeteoClient(WebClient.builder().baseUrl(baseUrl).build());
    LoteSiembraServiceImpl loteService = new LoteSiembraServiceImpl(
        loteSiembraRepository, ranchoConfigRepository, objectMapper, agroClient);

    DiagnosticoAgroResponse diag = loteService.obtenerDiagnosticoAgro(lote.getId());
    assertThat(diag.estadoSemaforo()).isEqualTo("RIEGO_RECOMENDADO");
    assertThat(diag.humedadSueloPorcentaje()).isEqualTo(12.0);
    assertThat(diag.evapotranspiracionMmDia()).isEqualTo(4.35);
    assertThat(diag.lluviaEsperada3DiasMm()).isEqualTo(1.7);
  }

  @Test
  @DisplayName("8. Cache TTL y respaldo MET Norway cuando Open-Meteo retorna HTTP 429")
  void cacheYRespaldoMetNoAnteRateLimit429() {
    String metNoJson = """
        {
          "geometry": { "coordinates": [-91.81, 18.65, 5.0] },
          "properties": {
            "timeseries": [
              {
                "time": "2026-12-06T18:00:00Z",
                "data": {
                  "instant": {
                    "details": {
                      "air_temperature": 29.5,
                      "relative_humidity": 72.0,
                      "wind_speed": 3.5,
                      "ultraviolet_index_clear_sky": 6.2
                    }
                  },
                  "next_1_hours": {
                    "summary": { "symbol_code": "clearsky_day" },
                    "details": { "precipitation_amount": 0.0 }
                  },
                  "next_6_hours": {
                    "summary": { "symbol_code": "fair_day" },
                    "details": { "precipitation_amount": 0.2 }
                  }
                }
              }
            ]
          }
        }
        """;

    // Primer llamado: Open-Meteo devuelve 429 -> debe activar respaldo MetNoClient
    mockWebServer.enqueue(new MockResponse().setResponseCode(429).setBody("rate limit"));
    mockWebServer.enqueue(new MockResponse()
        .setResponseCode(200)
        .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
        .setBody(metNoJson));

    String openMeteoUrl = mockWebServer.url("/v1/forecast").toString();
    String metNoUrl = mockWebServer.url("/compact").toString();

    OpenMeteoClient openMeteo = new OpenMeteoClient(WebClient.builder().baseUrl(openMeteoUrl).build());
    MetNoClient metNo = new MetNoClient(WebClient.builder().baseUrl(metNoUrl).build());
    ClimaServiceImpl climaService = new ClimaServiceImpl(openMeteo, metNo, 18.6531, -91.8169);

    ClimaResponse fallback = climaService.consultarClimaRancho(null, null);
    assertThat(fallback.temperaturaActualC()).isEqualTo(29.5);
    assertThat(fallback.recomendacionOperativa()).contains("MET Norway");

    // Segundo llamado sin encolar mas respuestas -> debe responder desde cache en memoria
    ClimaResponse cached = climaService.consultarClimaRancho(null, null);
    assertThat(cached.temperaturaActualC()).isEqualTo(29.5);
  }
}
