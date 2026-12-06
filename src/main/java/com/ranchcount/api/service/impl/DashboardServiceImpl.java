package com.ranchcount.api.service.impl;

import com.ranchcount.api.dto.response.DashboardResumenResponse;
import com.ranchcount.api.dto.response.LoteSiembraResponse;
import com.ranchcount.api.dto.response.RanchoConfigResponse;
import com.ranchcount.api.dto.response.ResumenFinancieroResponse;
import com.ranchcount.api.entity.Bovino;
import com.ranchcount.api.entity.EstadoBovino;
import com.ranchcount.api.entity.EstadoCultivo;
import com.ranchcount.api.entity.SexoBovino;
import com.ranchcount.api.repository.BovinoRepository;
import com.ranchcount.api.service.DashboardService;
import com.ranchcount.api.service.LoteSiembraService;
import com.ranchcount.api.service.RanchoConfigService;
import com.ranchcount.api.service.TransaccionService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

@Service
public class DashboardServiceImpl implements DashboardService {

    private final RanchoConfigService ranchoConfigService;
    private final BovinoRepository bovinoRepository;
    private final LoteSiembraService loteSiembraService;
    private final TransaccionService transaccionService;

    public DashboardServiceImpl(
            RanchoConfigService ranchoConfigService,
            BovinoRepository bovinoRepository,
            LoteSiembraService loteSiembraService,
            TransaccionService transaccionService) {
        this.ranchoConfigService = ranchoConfigService;
        this.bovinoRepository = bovinoRepository;
        this.loteSiembraService = loteSiembraService;
        this.transaccionService = transaccionService;
    }

    @Override
    @Transactional(readOnly = true)
    public DashboardResumenResponse obtenerResumen(boolean incluirFinanzas) {
        RanchoConfigResponse ranchoCfg = ranchoConfigService.obtenerConfiguracion();
        int vertices = ranchoCfg.poligono() == null ? 0 : ranchoCfg.poligono().size();
        DashboardResumenResponse.RanchoResumen ranchoResumen = new DashboardResumenResponse.RanchoResumen(
                ranchoCfg.nombreRancho(),
                ranchoCfg.proposito(),
                ranchoCfg.ubicacionTexto(),
                ranchoCfg.hectareasTotales(),
                ranchoCfg.hectareasCalculadasPoligono(),
                vertices >= 3,
                vertices,
                ranchoCfg.centroLatitud(),
                ranchoCfg.centroLongitud()
        );

        List<Bovino> bovinos = bovinoRepository.findAllByOrderByIdDesc();
        long totalRegistrados = bovinos.size();
        List<Bovino> activos = bovinos.stream()
                .filter(b -> b.getEstado() != EstadoBovino.VENDIDO && b.getEstado() != EstadoBovino.BAJA)
                .toList();

        long machosActivos = activos.stream().filter(b -> b.getSexo() == SexoBovino.MACHO).count();
        long hembrasActivas = activos.stream().filter(b -> b.getSexo() == SexoBovino.HEMBRA).count();
        long vacasCargadas = activos.stream().filter(b -> b.getEstado() == EstadoBovino.CARGADA).count();
        long enLactancia = activos.stream().filter(b -> b.getEstado() == EstadoBovino.LACTANDO).count();

        LocalDate hoy = LocalDate.now();
        LocalDate limite7d = hoy.plusDays(7);
        long proximosPartos7d = activos.stream()
                .filter(b -> b.getEstado() == EstadoBovino.CARGADA
                        && b.getFechaEstimadaParto() != null
                        && !b.getFechaEstimadaParto().isBefore(hoy)
                        && !b.getFechaEstimadaParto().isAfter(limite7d))
                .count();

        BigDecimal pesoTotalActivo = activos.stream()
                .map(Bovino::getPesoKg)
                .filter(p -> p != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        DashboardResumenResponse.GanadoResumen ganadoResumen = new DashboardResumenResponse.GanadoResumen(
                totalRegistrados,
                activos.size(),
                machosActivos,
                hembrasActivas,
                vacasCargadas,
                enLactancia,
                proximosPartos7d,
                pesoTotalActivo
        );

        List<LoteSiembraResponse> lotes = loteSiembraService.listar(null);
        long totalLotes = lotes.size();
        List<LoteSiembraResponse> activosLotes = lotes.stream()
                .filter(l -> l.estado() != EstadoCultivo.COSECHADO && l.estado() != EstadoCultivo.SINIESTRADO)
                .toList();

        BigDecimal hectareasSembradas = activosLotes.stream()
                .map(LoteSiembraResponse::hectareas)
                .filter(h -> h != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        long lotesConCoordenadas = lotes.stream()
                .filter(l -> l.latitud() != null && l.longitud() != null)
                .count();

        long lotesFueraDelRancho = lotes.stream()
                .filter(l -> Boolean.FALSE.equals(l.dentroDelRancho()))
                .count();

        LoteSiembraResponse proximoLote = activosLotes.stream()
                .filter(l -> l.diasRestantesCosecha() != null)
                .min(Comparator.comparingLong(LoteSiembraResponse::diasRestantesCosecha))
                .orElse(null);

        DashboardResumenResponse.AgriculturaResumen agroResumen = new DashboardResumenResponse.AgriculturaResumen(
                totalLotes,
                activosLotes.size(),
                hectareasSembradas,
                lotesConCoordenadas,
                lotesFueraDelRancho,
                proximoLote != null ? proximoLote.nombre() : null,
                proximoLote != null ? proximoLote.diasRestantesCosecha() : null
        );

        DashboardResumenResponse.FinanzasResumen finanzasResumen = null;
        if (incluirFinanzas) {
            ResumenFinancieroResponse fin = transaccionService.obtenerResumen(null, null);
            finanzasResumen = new DashboardResumenResponse.FinanzasResumen(
                    fin.totalIngresos(),
                    fin.totalEgresos(),
                    fin.balanceNeto()
            );
        }

        return new DashboardResumenResponse(ranchoResumen, ganadoResumen, agroResumen, finanzasResumen);
    }
}
