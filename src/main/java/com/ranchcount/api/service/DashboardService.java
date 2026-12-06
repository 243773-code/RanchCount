package com.ranchcount.api.service;

import com.ranchcount.api.dto.response.DashboardResumenResponse;

public interface DashboardService {

    DashboardResumenResponse obtenerResumen(boolean incluirFinanzas);
}
