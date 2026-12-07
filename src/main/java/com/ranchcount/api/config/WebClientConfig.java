package com.ranchcount.api.config;

import io.netty.channel.ChannelOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;

@Configuration
public class WebClientConfig {

    @Bean(name = "openMeteoWebClient")
    public WebClient openMeteoWebClient(
            @Value("${app.integrations.open-meteo.api-url}") String openMeteoBaseUrl) {
        return buildBaseWebClientBuilder()
                .baseUrl(openMeteoBaseUrl)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Bean(name = "telegramWebClient")
    public WebClient telegramWebClient(
            @Value("${app.integrations.telegram.api-url:https://api.telegram.org}") String telegramBaseUrl) {
        return buildBaseWebClientBuilder()
                .baseUrl(telegramBaseUrl)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    @Bean(name = "nominatimWebClient")
    public WebClient nominatimWebClient(
            @Value("${app.integrations.nominatim.api-url:https://nominatim.openstreetmap.org}") String nominatimBaseUrl,
            @Value("${app.integrations.nominatim.user-agent:RanchCount-API/1.0}") String userAgent) {
        return buildBaseWebClientBuilder()
                .baseUrl(nominatimBaseUrl)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
                .build();
    }

    @Bean(name = "metNoWebClient")
    public WebClient metNoWebClient(
            @Value("${app.integrations.met-no.api-url:https://api.met.no/weatherapi/locationforecast/2.0/compact}") String metNoBaseUrl,
            @Value("${app.integrations.met-no.user-agent:RanchCount-API/1.0 (contacto@ranchcount.local)}") String userAgent) {
        return buildBaseWebClientBuilder()
                .baseUrl(metNoBaseUrl)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
                .build();
    }

    private WebClient.Builder buildBaseWebClientBuilder() {
        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 8000)
                .responseTimeout(Duration.ofSeconds(12));

        return WebClient.builder()
                .clientConnector(new ReactorClientHttpConnector(httpClient));
    }
}
