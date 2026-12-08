package com.epam.reportportal.base.ws.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.ws.BaseMvcTest;
import org.junit.jupiter.api.Test;

public class ActuatorControllerTest extends BaseMvcTest {

  private static final String TEST_PLAN_LIMIT = "tms.add-by-folder.max-test-cases.plan";
  private static final String LAUNCH_LIMIT = "tms.add-by-folder.max-test-cases.launch";

  @Test
  void getPrometheusMetrics() throws Exception {
    mockMvc.perform(get("/prometheus")
            .with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk());
  }

  @Test
  void anonymousInfoContainsTmsLimitsAsNumbers() throws Exception {
    // the UI reads /info once at startup, usually before sign-in
    mockMvc.perform(get("/info"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.extensions.result['" + TEST_PLAN_LIMIT + "']").isNumber())
        .andExpect(jsonPath("$.extensions.result['" + TEST_PLAN_LIMIT + "']").value(50000))
        .andExpect(jsonPath("$.extensions.result['" + LAUNCH_LIMIT + "']").isNumber())
        .andExpect(jsonPath("$.extensions.result['" + LAUNCH_LIMIT + "']").value(5000));
  }

  @Test
  void authenticatedInfoContainsTmsLimitsNextToServerSettings() throws Exception {
    // TMS limits are merged into the same map as the server settings, as JSON numbers
    mockMvc.perform(get("/info").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.extensions.result['" + TEST_PLAN_LIMIT + "']").isNumber())
        .andExpect(jsonPath("$.extensions.result['" + TEST_PLAN_LIMIT + "']").value(50000))
        .andExpect(jsonPath("$.extensions.result['" + LAUNCH_LIMIT + "']").isNumber())
        .andExpect(jsonPath("$.extensions.result['" + LAUNCH_LIMIT + "']").value(5000));
  }
}
