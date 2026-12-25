package com.carbonwise.provider;

import com.carbonwise.ai.AiServiceClient;
import com.carbonwise.dto.PredictionDTO;
import com.carbonwise.provider.adapter.ElectricityMapsAdapter;
import com.carbonwise.provider.adapter.IndiaOfficialGridAdapter;
import com.carbonwise.provider.adapter.OpenWeatherMapAdapter;
import com.carbonwise.provider.adapter.WattTimeAdapter;
import com.carbonwise.provider.config.ProviderProperties;
import com.carbonwise.provider.dto.ProviderDTO;
import com.carbonwise.provider.entity.ProviderConfig;
import com.carbonwise.provider.entity.ProviderHealth;
import com.carbonwise.provider.repository.ProviderAuditLogRepository;
import com.carbonwise.provider.repository.ProviderConfigRepository;
import com.carbonwise.provider.repository.ProviderHealthRepository;
import com.carbonwise.provider.repository.RenewableSnapshotRepository;
import com.carbonwise.provider.repository.WeatherObservationRepository;
import com.carbonwise.provider.security.CredentialEncryptor;
import com.carbonwise.provider.service.GridDataService;
import com.carbonwise.provider.service.ProviderRegistryService;
import com.carbonwise.provider.service.WeatherDataService;
import com.carbonwise.provider.util.ProviderCache;
import com.carbonwise.provider.util.ProviderFetchException;
import com.carbonwise.provider.util.ProviderRateLimiter;
import com.carbonwise.provider.util.ProviderRetryExecutor;
import com.carbonwise.repository.CarbonIntensityRepository;
import com.carbonwise.utils.CarbonCalculator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Mock-upstream automated tests for Milestone 2 external data providers.
 * NOTE: All external HTTP calls here use MockRestServiceServer fixtures — NOT live API verification.
 */
@ExtendWith(MockitoExtension.class)
class ProviderAdaptersAndServicesTest {

    @Mock private ProviderConfigRepository configRepo;
    @Mock private ProviderHealthRepository healthRepo;
    @Mock private ProviderAuditLogRepository auditRepo;
    @Mock private CarbonIntensityRepository carbonRepo;
    @Mock private WeatherObservationRepository weatherRepo;
    @Mock private RenewableSnapshotRepository renewableRepo;
    @Mock private AiServiceClient aiServiceClient;

    private ProviderProperties props;
    private CredentialEncryptor encryptor;
    private ProviderRegistryService registry;
    private ProviderRetryExecutor retryExecutor;
    private ProviderCache cache;
    private ObjectMapper mapper;
    private RestTemplate restTemplate;
    private MockRestServiceServer server;

    @BeforeEach
    void setup() {
        props = new ProviderProperties();
        props.setMaxRetries(1);
        props.setRetryBackoffMs(0L);
        props.setCacheTtlSeconds(300);
        props.setStaleAfterSeconds(3600);
        props.getElectricityMaps().setEnabled(true);
        props.getElectricityMaps().setApiKey("fixture-em-key");
        props.getWatttime().setEnabled(true);
        props.getWatttime().setUsername("fixture-wt-user");
        props.getWatttime().setPassword("fixture-wt-pass");
        props.getIndiaOfficialGrid().setEnabled(true);
        props.getIndiaOfficialGrid().setBaseUrl("https://india-grid.example/feed.json");
        props.getOpenweathermap().setEnabled(true);
        props.getOpenweathermap().setApiKey("fixture-owm-key");

        mapper = new ObjectMapper();
        encryptor = new CredentialEncryptor("0123456789abcdef0123456789abcdef");
        registry = new ProviderRegistryService(props, configRepo, healthRepo, auditRepo, encryptor, mapper);
        retryExecutor = new ProviderRetryExecutor();
        cache = new ProviderCache();
        restTemplate = new RestTemplate();
        server = MockRestServiceServer.createServer(restTemplate);

        lenient().when(configRepo.findById(anyString())).thenAnswer(inv -> {
            String k = inv.getArgument(0);
            String regions = switch (k) {
                case ProviderRegistryService.KEY_ELECTRICITY_MAPS -> "IN-SO,IN";
                case ProviderRegistryService.KEY_WATTTIME -> "CAISO_NORTH,IND_IN";
                case ProviderRegistryService.KEY_INDIA_OFFICIAL -> "IN_NATIONAL_GRID_PROXY";
                default -> "GLOBAL";
            };
            String url = ProviderRegistryService.KEY_INDIA_OFFICIAL.equals(k)
                    ? "https://india-grid.example/feed.json" : null;
            return Optional.of(ProviderConfig.builder()
                    .providerKey(k)
                    .category(ProviderRegistryService.KEY_OPENWEATHERMAP.equals(k) ? "WEATHER" : "GRID")
                    .displayName(k)
                    .enabled(true)
                    .isPreferred(ProviderRegistryService.KEY_ELECTRICITY_MAPS.equals(k))
                    .priority(10)
                    .baseUrl(url)
                    .supportedRegions(regions)
                    .build());
        });
        lenient().when(healthRepo.findById(anyString())).thenReturn(Optional.of(
                ProviderHealth.builder().providerKey("x").status("DEGRADED").consecutiveFailures(0).build()));
    }

    @Test
    void electricityMapsParsesLiveCarbonAndPowerBreakdown() {
        ElectricityMapsAdapter adapter = new ElectricityMapsAdapter(restTemplate, props, registry, retryExecutor, mapper);
        server.expect(requestTo("https://api.electricitymap.org/v3/carbon-intensity/latest?zone=IN-SO"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"zone\":\"IN-SO\",\"carbonIntensity\":612.4,\"datetime\":\"2026-12-25T12:00:00Z\",\"isEstimated\":false}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.electricitymap.org/v3/power-breakdown/latest?zone=IN-SO"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(
                        "{\"zone\":\"IN-SO\",\"datetime\":\"2026-12-25T12:00:00Z\",\"isEstimated\":true,\"renewablePercentage\":31.5,\"fossilFreePercentage\":35.0,\"powerProductionBreakdown\":{\"solar\":100,\"wind\":150,\"hydro\":50,\"coal\":700}}",
                        MediaType.APPLICATION_JSON));

        ProviderDTO.GridObservation obs = adapter.fetchCurrent("IN-SO", null, null);
        assertEquals(612.4, obs.getIntensityGco2ePerKwh());
        assertEquals("MEASURED", obs.getClassification());
        assertTrue(obs.getIsLive());

        ProviderDTO.RenewableSnapshotDTO ren = adapter.fetchCurrentRenewable("IN-SO", null, null);
        assertEquals("ESTIMATED", ren.getClassification());
        assertFalse(ren.getIsLive());
        assertEquals(31.5, ren.getRenewablePercent());
        assertEquals(10.0, ren.getSolarPercent());
        assertEquals(15.0, ren.getWindPercent());
        server.verify();
    }

    @Test
    void electricityMapsAuthFailureDoesNotRetryAndMarksAuthFailed() {
        ElectricityMapsAdapter adapter = new ElectricityMapsAdapter(restTemplate, props, registry, retryExecutor, mapper);
        server.expect(requestTo("https://api.electricitymap.org/v3/carbon-intensity/latest?zone=IN"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        ProviderFetchException ex = assertThrows(ProviderFetchException.class,
                () -> adapter.fetchCurrent("IN_NATIONAL_GRID_PROXY", null, null));
        assertEquals("AUTH_FAILED", ex.getHealthStatus());
        assertEquals(401, ex.getHttpStatus());
        server.verify();
    }

    @Test
    void wattTimeConvertsLbsPerMwhToGPerKwhAndHandlesRateLimit() {
        WattTimeAdapter adapter = new WattTimeAdapter(restTemplate, props, registry, retryExecutor, mapper);
        HttpHeaders rateHeaders = new HttpHeaders();
        rateHeaders.set("Retry-After", "60");
        rateHeaders.set("X-RateLimit-Remaining", "0");
        server.expect(requestTo("https://api.watttime.org/login"))
                .andRespond(withSuccess("{\"token\":\"fixture-bearer-token\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.watttime.org/v3/signal-index?region=CAISO_NORTH&signal_type=co2_moer"))
                .andRespond(withSuccess(
                        "{\"data\":[{\"point_time\":\"2026-12-25T12:00:00Z\",\"value\":1000.0}]}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.watttime.org/v3/signal-index?region=CAISO_NORTH&signal_type=co2_moer"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).headers(rateHeaders));

        ProviderDTO.GridObservation obs = adapter.fetchCurrent("CAISO_NORTH", null, null);
        assertEquals(453.59, obs.getIntensityGco2ePerKwh(), 0.01);
        assertEquals("MEASURED", obs.getClassification());

        ProviderFetchException ex = assertThrows(ProviderFetchException.class,
                () -> adapter.fetchCurrent("CAISO_NORTH", null, null));
        assertEquals("RATE_LIMITED", ex.getHealthStatus());
        assertEquals(0, ex.getRateLimitRemaining());
        assertNotNull(ex.getRateLimitResetAt());
        server.verify();
    }

    @Test
    void indiaOfficialFeedParsesRecordsAndUnconfiguredReturnsUnconfigured() {
        IndiaOfficialGridAdapter adapter = new IndiaOfficialGridAdapter(restTemplate, props, registry, retryExecutor, mapper);
        server.expect(requestTo("https://india-grid.example/feed.json"))
                .andRespond(withSuccess(
                        "{\"records\":[{\"emission_factor_gco2e_kwh\":708.5,\"timestamp\":\"2026-12-25T10:00:00Z\",\"source\":\"CEA fixture\"}]}",
                        MediaType.APPLICATION_JSON));

        ProviderDTO.GridObservation obs = adapter.fetchCurrent("IN_NATIONAL_GRID_PROXY", null, null);
        assertEquals(708.5, obs.getIntensityGco2ePerKwh());
        assertEquals("ESTIMATED", obs.getClassification());
        assertFalse(obs.getIsLive());
        server.verify();

        // Unconfigured case
        props.getIndiaOfficialGrid().setBaseUrl("");
        when(configRepo.findById(ProviderRegistryService.KEY_INDIA_OFFICIAL)).thenReturn(Optional.of(
                ProviderConfig.builder()
                        .providerKey(ProviderRegistryService.KEY_INDIA_OFFICIAL)
                        .category("GRID").displayName("India").enabled(true).baseUrl("").build()));
        ProviderFetchException ex = assertThrows(ProviderFetchException.class,
                () -> adapter.fetchCurrent("IN_NATIONAL_GRID_PROXY", null, null));
        assertEquals("UNCONFIGURED", ex.getHealthStatus());
    }

    @Test
    void openWeatherMapParsesWeatherAndRedactsAppId() {
        OpenWeatherMapAdapter adapter = new OpenWeatherMapAdapter(restTemplate, props, registry, retryExecutor, mapper);
        server.expect(requestTo("https://api.openweathermap.org/data/2.5/weather?lat=13.0827&lon=80.2707&units=metric&appid=fixture-owm-key"))
                .andRespond(withSuccess(
                        "{\"dt\":1766664000,\"main\":{\"temp\":30.5,\"humidity\":72},\"wind\":{\"speed\":4.2},\"clouds\":{\"all\":40},\"weather\":[{\"main\":\"Clouds\",\"description\":\"scattered clouds\"}]}",
                        MediaType.APPLICATION_JSON));

        ProviderDTO.WeatherObservationDTO obs = adapter.fetchCurrent(13.0827, 80.2707, "IN_NATIONAL_GRID_PROXY");
        assertEquals(30.5, obs.getTemperatureC());
        assertEquals(72.0, obs.getHumidityPercent());
        assertEquals(4.2, obs.getWindSpeedMs());
        assertEquals(40.0, obs.getCloudCoveragePercent());
        assertEquals("scattered clouds", obs.getWeatherDescription());
        assertTrue(obs.getIsLive());
        server.verify();

        String sanitized = ProviderRetryExecutor.sanitize("GET /weather?lat=13&appid=SUPERSECRET123&mode=json");
        assertFalse(sanitized.contains("SUPERSECRET123"));
        assertTrue(sanitized.contains("appid=[REDACTED]"));
    }

    @Test
    void retryExecutorRetriesTimeoutsAndStopsAfterMax() {
        int[] attempts = {0};
        ProviderFetchException ex = assertThrows(ProviderFetchException.class, () ->
                retryExecutor.execute("TEST", 1, 0L, () -> {
                    attempts[0]++;
                    throw new ResourceAccessException("timed out");
                }));
        assertEquals("TIMEOUT", ex.getHealthStatus());
        assertEquals(2, attempts[0]);
    }

    @Test
    void gridDataServiceFallsBackAndServesStaleCacheAndForecastProxy() {
        ElectricityMapsAdapter failingPrimary = mock(ElectricityMapsAdapter.class);
        when(failingPrimary.providerKey()).thenReturn(ProviderRegistryService.KEY_ELECTRICITY_MAPS);
        when(failingPrimary.supportsRegion("IN_NATIONAL_GRID_PROXY")).thenReturn(true);
        when(failingPrimary.isConfigured()).thenReturn(true);
        when(failingPrimary.fetchCurrent(any(), any(), any()))
                .thenThrow(ProviderFetchException.error(503, "down", true, null));

        IndiaOfficialGridAdapter backup = mock(IndiaOfficialGridAdapter.class);
        when(backup.providerKey()).thenReturn(ProviderRegistryService.KEY_INDIA_OFFICIAL);
        when(backup.supportsRegion("IN_NATIONAL_GRID_PROXY")).thenReturn(true);
        when(backup.isConfigured()).thenReturn(true);
        when(backup.fetchCurrent(any(), any(), any())).thenReturn(ProviderDTO.GridObservation.builder()
                .region("IN_NATIONAL_GRID_PROXY").intensityGco2ePerKwh(700.0)
                .classification("ESTIMATED").provider(ProviderRegistryService.KEY_INDIA_OFFICIAL)
                .isLive(false).stale(false).status("ok").observedAt("2026-12-25T10:00:00Z").build());

        when(configRepo.findByCategoryOrderByPriorityAsc("GRID")).thenReturn(List.of(
                ProviderConfig.builder().providerKey(ProviderRegistryService.KEY_ELECTRICITY_MAPS).category("GRID").enabled(true).isPreferred(true).priority(10).build(),
                ProviderConfig.builder().providerKey(ProviderRegistryService.KEY_INDIA_OFFICIAL).category("GRID").enabled(true).isPreferred(false).priority(20).build()
        ));

        WeatherDataService weatherSvc = mock(WeatherDataService.class);
        GridDataService svc = new GridDataService(
                List.of(failingPrimary, backup), registry, props, cache, carbonRepo,
                new CarbonCalculator(), weatherSvc, aiServiceClient);

        ProviderDTO.GridObservation current = svc.getCurrent("IN_NATIONAL_GRID_PROXY", 13.08, 80.27);
        assertEquals(700.0, current.getIntensityGco2ePerKwh());
        assertEquals(ProviderRegistryService.KEY_INDIA_OFFICIAL, current.getProvider());

        // Unsupported region with no providers returns UNAVAILABLE (never fabricated)
        ProviderDTO.GridObservation unsupported = svc.getCurrent("UNSUPPORTED", 51.5, -0.12);
        assertEquals("UNAVAILABLE", unsupported.getClassification());
        assertNull(unsupported.getIntensityGco2ePerKwh());

        // Forecast proxy fallback without 25h live DB history calls GET /prediction (not POST)
        when(aiServiceClient.getPrediction(6)).thenReturn(PredictionDTO.builder()
                .dataSource("historical_dataset").isLive(false)
                .dataPoints(List.of(PredictionDTO.DataPoint.builder()
                        .time("2026-12-25T18:00:00").predictedIntensity(695.0).forecastStrategy("direct").build()))
                .build());
        ProviderDTO.GridSeriesResponse forecast = svc.getForecast("IN_NATIONAL_GRID_PROXY", 13.08, 80.27, 6);
        assertEquals("PREDICTED", forecast.getClassification());
        assertFalse(forecast.getWeatherEnriched());
        assertEquals("HISTORICAL_CONSTANT", forecast.getWeatherSource());
        assertEquals(1, forecast.getPoints().size());
    }

    @Test
    void credentialEncryptorRoundTripsAndRejectsMissingKey() {
        String enc = encryptor.encrypt("{\"apiKey\":\"secret-value\"}");
        assertNotEquals("{\"apiKey\":\"secret-value\"}", enc);
        assertEquals("{\"apiKey\":\"secret-value\"}", encryptor.decrypt(enc));

        CredentialEncryptor weak = new CredentialEncryptor("short");
        assertFalse(weak.isConfigured());
        assertThrows(IllegalStateException.class, () -> weak.encrypt("secret"));
    }

    @Test
    void rateLimiterEnforcesPerMinuteWindow() {
        ProviderRateLimiter limiter = new ProviderRateLimiter();
        assertTrue(limiter.allow("ip1", 2));
        assertTrue(limiter.allow("ip1", 2));
        assertFalse(limiter.allow("ip1", 2));
        assertTrue(limiter.allow("ip2", 2));
    }
}
