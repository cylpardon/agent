package com.core.agent.tool;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LocationToolTest {

    private final LocationTool tool = new LocationTool();

    @Test
    void shouldReturnToolName() {
        assertThat(tool.getName()).isEqualTo("location");
    }

    @Test
    void shouldDefineToolSchema() {
        var def = tool.getDefinition();
        assertThat(def.getName()).isEqualTo("location");
        assertThat(def.getInputSchema()).containsKeys("type", "properties", "required");
    }

    @Test
    void shouldReturnErrorForBlankQuery() {
        String result = tool.execute(Map.of("query", ""));
        assertThat(result).startsWith("Error");
    }

    @Test
    void shouldGeocodeCity() {
        String result = tool.execute(Map.of("query", "Singapore"));
        assertThat(result).contains("latitude");
        assertThat(result).contains("longitude");
    }

    @Test
    void shouldGetLocationByIp() {
        String result = tool.execute(Map.of("query", "auto"));
        assertThat(result).isNotEmpty();
    }
}
