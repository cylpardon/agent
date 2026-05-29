package com.core.agent.tool;

import com.core.agent.model.ToolDefinition;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Weather tool — fetches current weather from Open-Meteo API (free, no API key).
 * Supports query by city name (auto-geocodes) or by latitude/longitude.
 */
@Component
public class WeatherTool implements Tool {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Override
    public String getName() {
        return "weather";
    }

    @Override
    public ToolDefinition getDefinition() {
        return new ToolDefinition(
                "weather",
                "Get current weather for a location. " +
                "Provide either 'city' (e.g. 'Singapore'), or 'latitude' and 'longitude'. " +
                "Returns temperature, wind speed, and weather conditions.",
                Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "city", Map.of(
                                        "type", "string",
                                        "description", "City name, e.g. 'Singapore', 'Beijing'"
                                ),
                                "latitude", Map.of(
                                        "type", "number",
                                        "description", "Latitude (if city not provided)"
                                ),
                                "longitude", Map.of(
                                        "type", "number",
                                        "description", "Longitude (if city not provided)"
                                )
                        ),
                        "required", List.of()
                )
        );
    }

    @Override
    public String execute(Map<String, Object> input) {
        try {
            double lat, lon;

            Object latObj = input.get("latitude");
            Object lonObj = input.get("longitude");
            String city = (String) input.get("city");

            if (latObj != null && lonObj != null) {
                lat = toDouble(latObj);
                lon = toDouble(lonObj);
            } else if (city != null && !city.isBlank()) {
                double[] coords = geocode(city);
                if (coords == null) {
                    return "Error: Could not find location for city: " + city;
                }
                lat = coords[0];
                lon = coords[1];
            } else {
                return "Error: Provide either 'city' or both 'latitude' and 'longitude'";
            }

            return fetchWeather(lat, lon);
        } catch (Exception e) {
            return "Error fetching weather: " + e.getMessage();
        }
    }

    private double[] geocode(String city) throws Exception {
        // Try without language hint first, then fall back to Chinese
        double[] coords = tryGeocode(city, null);
        if (coords != null) return coords;
        // Fallback: try with zh language for Chinese city names
        coords = tryGeocode(city, "zh");
        if (coords != null) return coords;
        return null;
    }

    private double[] tryGeocode(String city, String lang) throws Exception {
        String encoded = java.net.URLEncoder.encode(city, java.nio.charset.StandardCharsets.UTF_8);
        String langParam = (lang != null) ? "&language=" + lang : "";
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://geocoding-api.open-meteo.com/v1/search?name=" + encoded + "&count=1" + langParam + "&format=json"))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        String body = response.body();
        // Quick parse: extract latitude and longitude from JSON
        int latIdx = body.indexOf("\"latitude\":");
        int lonIdx = body.indexOf("\"longitude\":");
        if (latIdx < 0 || lonIdx < 0) return null;

        String latStr = body.substring(latIdx + 11, body.indexOf(",", latIdx));
        String lonStr = body.substring(lonIdx + 12, body.indexOf(",", lonIdx));
        return new double[]{Double.parseDouble(latStr), Double.parseDouble(lonStr)};
    }

    private String fetchWeather(double lat, double lon) throws Exception {
        String url = String.format(
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m,wind_direction_10m" +
                "&timezone=auto&forecast_days=1",
                lat, lon
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

        // Parse and format the response
        return formatWeather(response.body());
    }

    private String formatWeather(String json) {
        // Simple JSON parsing to extract key fields
        StringBuilder sb = new StringBuilder();

        extractDouble(json, "latitude", "Latitude").ifPresent(v -> sb.append("Latitude: ").append(v).append("\n"));
        extractDouble(json, "longitude", "Longitude").ifPresent(v -> sb.append("Longitude: ").append(v).append("\n"));
        extractString(json, "timezone", "Timezone").ifPresent(v -> {
            // timezone is in the format "Asia/Shanghai"
            String tz = v.replace("_", " ");
            sb.append("Timezone: ").append(tz).append("\n");
        });

        // Current weather
        int currentIdx = json.indexOf("\"current\":{");
        if (currentIdx >= 0) {
            sb.append("\n--- Current Weather ---\n");
            extractDoubleFrom(json, currentIdx, "temperature_2m", "Temperature").ifPresent(v -> sb.append("Temperature: ").append(v).append("°C\n"));
            extractDoubleFrom(json, currentIdx, "apparent_temperature", "Feels Like").ifPresent(v -> sb.append("Feels Like: ").append(v).append("°C\n"));
            extractDoubleFrom(json, currentIdx, "relative_humidity_2m", "Humidity").ifPresent(v -> sb.append("Humidity: ").append(v).append("%\n"));
            extractDoubleFrom(json, currentIdx, "wind_speed_10m", "Wind Speed").ifPresent(v -> sb.append("Wind Speed: ").append(v).append(" km/h\n"));
            extractDoubleFrom(json, currentIdx, "wind_direction_10m", "Wind Direction").ifPresent(v -> sb.append("Wind Direction: ").append(v).append("°\n"));
            extractIntFrom(json, currentIdx, "weather_code", "Weather Code").ifPresent(v -> {
                sb.append("Weather: ").append(weatherCodeToString(v)).append(" (code: ").append(v).append(")\n");
            });
        }

        return sb.toString().trim();
    }

    // ── JSON helpers (zero-dependency parsing) ────────────────────────

    private java.util.Optional<String> extractString(String json, String key, String label) {
        int idx = json.indexOf("\"" + key + "\":");
        if (idx < 0) return java.util.Optional.empty();
        int start = json.indexOf("\"", idx + key.length() + 3) + 1;
        int end = json.indexOf("\"", start);
        return java.util.Optional.of(label + ": " + json.substring(start, end));
    }

    private java.util.Optional<Double> extractDouble(String json, String key, String label) {
        int idx = json.indexOf("\"" + key + "\":");
        if (idx < 0) return java.util.Optional.empty();
        int start = idx + key.length() + 3;
        int end = json.indexOf(",", start);
        if (end < 0) end = json.indexOf("}", start);
        return java.util.Optional.of(Double.parseDouble(json.substring(start, end).trim()));
    }

    private java.util.Optional<Double> extractDoubleFrom(String json, int fromIdx, String key, String label) {
        int idx = json.indexOf("\"" + key + "\":", fromIdx);
        if (idx < 0) return java.util.Optional.empty();
        int start = idx + key.length() + 3;
        int end = json.indexOf(",", start);
        if (end < 0) end = json.indexOf("}", start);
        return java.util.Optional.of(Double.parseDouble(json.substring(start, end).trim()));
    }

    private java.util.Optional<Integer> extractIntFrom(String json, int fromIdx, String key, String label) {
        int idx = json.indexOf("\"" + key + "\":", fromIdx);
        if (idx < 0) return java.util.Optional.empty();
        int start = idx + key.length() + 3;
        int end = json.indexOf(",", start);
        if (end < 0) end = json.indexOf("}", start);
        return java.util.Optional.of(Integer.parseInt(json.substring(start, end).trim()));
    }

    private String weatherCodeToString(int code) {
        return switch (code) {
            case 0 -> "Clear sky";
            case 1, 2, 3 -> "Partly cloudy";
            case 45, 48 -> "Fog";
            case 51, 53, 55 -> "Drizzle";
            case 56, 57 -> "Freezing drizzle";
            case 61, 63, 65 -> "Rain";
            case 66, 67 -> "Freezing rain";
            case 71, 73, 75 -> "Snow";
            case 77 -> "Snow grains";
            case 80, 81, 82 -> "Rain showers";
            case 85, 86 -> "Snow showers";
            case 95 -> "Thunderstorm";
            case 96, 99 -> "Thunderstorm with hail";
            default -> "Unknown";
        };
    }

    private double toDouble(Object obj) {
        if (obj instanceof Number n) return n.doubleValue();
        return Double.parseDouble(obj.toString());
    }
}
