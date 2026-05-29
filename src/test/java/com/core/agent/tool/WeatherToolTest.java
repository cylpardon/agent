package com.core.agent.tool;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WeatherToolTest {

    private final WeatherTool tool = new WeatherTool();

    @Test
    void shouldReturnToolName() {
        assertThat(tool.getName()).isEqualTo("weather");
    }

    @Test
    void shouldDefineToolSchema() {
        var def = tool.getDefinition();
        assertThat(def.getName()).isEqualTo("weather");
        assertThat(def.getInputSchema()).containsKeys("type", "properties", "required");
    }

    @Test
    void shouldReturnErrorForMissingParams() {
        String result = tool.execute(Map.of());
        assertThat(result).startsWith("Error");
    }

    @Test
    void shouldFetchWeatherByCity() {
        String result = tool.execute(Map.of("city", "Singapore"));
        assertThat(result).contains("Temperature");
        assertThat(result).contains("°C");
    }

    @Test
    void shouldFetchWeatherByCoordinates() {
        String result = tool.execute(Map.of("latitude", 1.3521, "longitude", 103.8198));
        assertThat(result).contains("Temperature");
        assertThat(result).contains("°C");
    }

    @Test
    void shouldReturnErrorForUnknownCity() {
        String result = tool.execute(Map.of("city", "zzznotarealcityzzz"));
        assertThat(result).startsWith("Error");
    }
}
