package com.ranchcount.api.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record NominatimRawItem(
        String lat,
        String lon,
        @JsonProperty("display_name")
        String displayName,
        String type,
        Map<String, Object> address
) {
}
