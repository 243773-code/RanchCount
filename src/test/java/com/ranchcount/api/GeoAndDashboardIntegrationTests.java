package com.ranchcount.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ranchcount.api.repository.RanchoConfigRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GeoAndDashboardIntegrationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RanchoConfigRepository ranchoConfigRepository;

    @AfterEach
    void cleanUpRanchoConfig() {
        ranchoConfigRepository.deleteAll();
    }

    private String loginAndGetBearer(String username, String password) throws Exception {
        String payload = """
                {
                  "username": "%s",
                  "password": "%s"
                }
                """.formatted(username, password);

        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return "Bearer " + json.get("accessToken").asText();
    }

    @Test
    @DisplayName("9. Poligono de rancho, geocerca de parcelas (Ray-Casting) y Dashboard RBAC")
    void poligonoRanchoGeocercaYDashboardRbac() throws Exception {
        String ownerBearer = loginAndGetBearer("owner_test", "OwnerTestPassword123!");

        // Crear operador para validar RBAC en Dashboard
        mockMvc.perform(post("/api/v1/usuarios")
                        .header(HttpHeaders.AUTHORIZATION, ownerBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "nombreCompleto": "Operador Geo",
                                  "username": "op_geo_test",
                                  "password": "OperadorPassword123!",
                                  "rol": "ROLE_OPERATOR"
                                }
                                """))
                .andExpect(status().isCreated());
        String operatorBearer = loginAndGetBearer("op_geo_test", "OperadorPassword123!");

        // 1. Poligono invalido (<3 vertices) retorna 400 Bad Request (BusinessRuleException)
        mockMvc.perform(put("/api/v1/rancho")
                        .header(HttpHeaders.AUTHORIZATION, ownerBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "nombreRancho": "Rancho San Marcos",
                                  "proposito": "Doble proposito",
                                  "poligono": [
                                    { "lat": 20.6500, "lon": -103.3500 },
                                    { "lat": 20.6600, "lon": -103.3500 }
                                  ]
                                }
                                """))
                .andExpect(status().isBadRequest());

        // 2. Poligono valido (~1 km x 1 km => ~100 ha) calcula area geodesica y centroide
        mockMvc.perform(put("/api/v1/rancho")
                        .header(HttpHeaders.AUTHORIZATION, ownerBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "nombreRancho": "Rancho San Marcos",
                                  "proposito": "Doble proposito",
                                  "hectareasTotales": 120.00,
                                  "ubicacionTexto": "Zapopan, Jalisco",
                                  "poligono": [
                                    { "lat": 20.650000, "lon": -103.350000 },
                                    { "lat": 20.650000, "lon": -103.340000 },
                                    { "lat": 20.660000, "lon": -103.340000 },
                                    { "lat": 20.660000, "lon": -103.350000 }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.poligono.length()").value(4))
                .andExpect(jsonPath("$.centroLatitud").value(20.655))
                .andExpect(jsonPath("$.centroLongitud").value(-103.345))
                .andExpect(jsonPath("$.hectareasCalculadasPoligono", greaterThan(50.0)));

        // 3. Actualizar solo nombre (poligono=null) debe PRESERVAR el poligono existente
        mockMvc.perform(put("/api/v1/rancho")
                        .header(HttpHeaders.AUTHORIZATION, ownerBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "nombreRancho": "Rancho San Marcos Actualizado",
                                  "proposito": "Lecheria",
                                  "hectareasTotales": 120.00,
                                  "ubicacionTexto": "Zapopan, Jalisco"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombreRancho").value("Rancho San Marcos Actualizado"))
                .andExpect(jsonPath("$.poligono.length()").value(4));

        // 4. Lote dentro del poligono vs lote fuera del poligono
        mockMvc.perform(post("/api/v1/lotes")
                        .header(HttpHeaders.AUTHORIZATION, ownerBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "codigoLote": "GEO-IN-01",
                                  "nombre": "Potrero Centro",
                                  "tipoCultivo": "Alfalfa",
                                  "hectareas": 12.00,
                                  "latitud": 20.655000,
                                  "longitud": -103.345000,
                                  "inversionTotal": 15000.00,
                                  "fechaSiembra": "2026-10-01",
                                  "fechaEstimadaCosecha": "2027-02-01",
                                  "estado": "SEMBRADO"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.dentroDelRancho").value(true))
                .andExpect(jsonPath("$.distanciaAlCentroKm").value(0.0));

        mockMvc.perform(post("/api/v1/lotes")
                        .header(HttpHeaders.AUTHORIZATION, ownerBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "codigoLote": "GEO-OUT-01",
                                  "nombre": "Potrero Externo",
                                  "tipoCultivo": "Sorgo",
                                  "hectareas": 8.00,
                                  "latitud": 20.750000,
                                  "longitud": -103.500000,
                                  "inversionTotal": 9000.00,
                                  "fechaSiembra": "2026-10-01",
                                  "fechaEstimadaCosecha": "2027-02-01",
                                  "estado": "SEMBRADO"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.dentroDelRancho").value(false))
                .andExpect(jsonPath("$.distanciaAlCentroKm", greaterThan(5.0)));

        // Lote sin coordenadas: diagnostico agro debe retornar 400 controlado
        MvcResult noCoordRes = mockMvc.perform(post("/api/v1/lotes")
                        .header(HttpHeaders.AUTHORIZATION, ownerBearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "codigoLote": "GEO-NOC-01",
                                  "nombre": "Potrero Sin GPS",
                                  "tipoCultivo": "Avena",
                                  "hectareas": 5.00,
                                  "inversionTotal": 4000.00,
                                  "fechaSiembra": "2026-10-01",
                                  "fechaEstimadaCosecha": "2027-02-01",
                                  "estado": "PREPARACION"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        long noCoordId = objectMapper.readTree(noCoordRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/v1/lotes/" + noCoordId + "/diagnostico-agro")
                        .header(HttpHeaders.AUTHORIZATION, operatorBearer))
                .andExpect(status().isBadRequest());

        // 5. Dashboard unificado: OWNER recibe finanzas en MXN; OPERATOR recibe finanzas=null
        mockMvc.perform(get("/api/v1/dashboard/resumen")
                        .header(HttpHeaders.AUTHORIZATION, ownerBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rancho.tienePoligono").value(true))
                .andExpect(jsonPath("$.agricultura.lotesFueraDelRancho", greaterThan(0)))
                .andExpect(jsonPath("$.finanzas.totalIngresosMxn").isNumber())
                .andExpect(jsonPath("$.finanzas.totalEgresosMxn").isNumber())
                .andExpect(jsonPath("$.finanzas.balanceNetoMxn").isNumber());

        mockMvc.perform(get("/api/v1/dashboard/resumen")
                        .header(HttpHeaders.AUTHORIZATION, operatorBearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rancho.nombreRancho").value("Rancho San Marcos Actualizado"))
                .andExpect(jsonPath("$.finanzas").value(nullValue()));
    }
}
