package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Location tool — geocoding via Open-Meteo Geocoding API (free, no API key).
 * Supports: city name → coordinates, or "auto" for IP-based location.
 */
@Component
public class LocationTool implements Tool {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Override
    public String getName() {
        return "location";
    }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition(
                "location",
                "Get geographic location information. " +
                "Pass a city name (e.g. 'Singapore', 'Beijing') to get its coordinates, " +
                "or pass 'auto' to get your current location based on IP.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "query", Map.of(
                                        "type", "string",
                                        "description", "City name to look up, or 'auto' for current IP-based location"
                                )
                        ),
                        "required", List.of("query")
                )
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        String query = (String) input.get("query");
        if (query == null || query.isBlank()) {
            return "Error: query is required (city name or 'auto')";
        }

        try {
            if ("auto".equalsIgnoreCase(query)) {
                return getLocationByIp();
            } else {
                return geocode(query);
            }
        } catch (Exception e) {
            return "Error fetching location: " + e.getMessage();
        }
    }

    private String getLocationByIp() throws Exception {
        // ipapi.co — free, no key needed
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://ipapi.co/json/"))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        return response.body();
    }

    private String geocode(String city) throws Exception {
        // Try without language hint first
        String body = tryGeocode(city, null);
        if (body.contains("\"results\"")) return body;
        // Fallback: Chinese city names
        body = tryGeocode(city, "zh");
        return body;
    }

    private String tryGeocode(String city, String lang) throws Exception {
        String encoded = URLEncoder.encode(city, StandardCharsets.UTF_8);
        String langParam = (lang != null) ? "&language=" + lang : "";
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://geocoding-api.open-meteo.com/v1/search?name=" + encoded + "&count=3" + langParam + "&format=json"))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        return response.body();
    }
}
