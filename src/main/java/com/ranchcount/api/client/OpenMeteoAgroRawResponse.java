package com.ranchcount.api.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OpenMeteoAgroRawResponse(
        Double latitude,
        Double longitude,
        String timezone,
        HourlyAgro hourly,
        DailyAgro daily
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HourlyAgro(
            List<String> time,
            @JsonProperty("soil_moisture_0_to_7cm")
            List<Double> soilMoisture0To7cm,
            @JsonProperty("soil_temperature_0cm")
            List<Double> soilTemperature0cm,
            @JsonProperty("precipitation_probability")
            List<Integer> precipitationProbability
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DailyAgro(
            List<String> time,
            @JsonProperty("et0_fao_evapotranspiration")
            List<Double> et0FaoEvapotranspiration,
            @JsonProperty("temperature_2m_max")
            List<Double> temperatureMax,
            @JsonProperty("temperature_2m_min")
            List<Double> temperatureMin,
            @JsonProperty("precipitation_sum")
            List<Double> precipitationSum,
            @JsonProperty("uv_index_max")
            List<Double> uvIndexMax
    ) {
    }
}
