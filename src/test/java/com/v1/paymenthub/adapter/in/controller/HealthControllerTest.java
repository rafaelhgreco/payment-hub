package com.v1.paymenthub.adapter.in.controller;

import com.v1.paymenthub.adapter.in.controller.HealthController;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class HealthControllerTest {

    @Test
    void shouldReturnHealthyStatus() {
        HealthController controller = new HealthController();

        ResponseEntity<Map<String, Object>> response = controller.health();

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        Map<String, Object> body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.get("status")).isEqualTo("UP");
        assertThat(body.get("version")).isEqualTo("0.0.1-SNAPSHOT");
        assertThat(body.get("uptime")).isNotNull();
        assertThat(body.get("uptime")).isInstanceOf(String.class);
    }
}
