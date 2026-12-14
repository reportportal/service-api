package com.epam.reportportal.base.core.tms.controller.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.ws.BaseMvcTest;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.ResultMatcher;

/**
 * Quick Run of a test case from a test plan (US-TMS-SPL-004): the shared Quick launch of the test
 * plan, its execution statuses, the "quickLaunch" filter and flag, and the protected name.
 */
@Sql("/db/tms/tms-manual-launch/tms-manual-launch-fill.sql")
class TmsQuickRunIntegrationTest extends BaseMvcTest {

  private static final String PROJECT_URL = "/v1/project/superadmin_personal";
  private static final long TEST_PLAN_ID = 1L;
  private static final String QUICK_LAUNCH_NAME = "Quick launch for Sprint 25 Test Plan";

  private String quickRun(long testPlanId, long testCaseId, ResultMatcher expectedStatus)
      throws Exception {
    return mockMvc.perform(post(PROJECT_URL + "/tms/test-plan/{testPlanId}/test-case/{id}/quick-run",
            testPlanId, testCaseId)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(expectedStatus)
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private String quickRun(long testCaseId) throws Exception {
    return quickRun(TEST_PLAN_ID, testCaseId, status().isOk());
  }

  private static <T> T read(String json, String path) {
    return JsonPath.read(json, path);
  }

  private List<Integer> findLaunchIds(String quickLaunch) throws Exception {
    return findLaunchIds("eq", quickLaunch);
  }

  private List<Integer> findLaunchIds(String operator, String quickLaunch) throws Exception {
    var response = mockMvc.perform(get(PROJECT_URL + "/launch/manual")
            .param("filter.eq.testPlanId", String.valueOf(TEST_PLAN_ID))
            .param("filter." + operator + ".quickLaunch", quickLaunch)
            .param("page.size", "100")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
    return read(response, "$.content[*].id");
  }

  @Test
  void firstQuickRun_ShouldCreateQuickLaunchLinkedToPlanWithExecutionInProgress() throws Exception {
    var result = quickRun(4L);

    assertThat((Boolean) read(result, "$.launchCreated")).isTrue();
    assertThat((String) read(result, "$.launchName")).isEqualTo(QUICK_LAUNCH_NAME);
    assertThat((String) read(result, "$.executionStatus")).isEqualTo("IN_PROGRESS");
    Integer launchId = read(result, "$.launchId");

    mockMvc.perform(get(PROJECT_URL + "/launch/manual/{launchId}", launchId)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value(QUICK_LAUNCH_NAME))
        .andExpect(jsonPath("$.testPlan.id").value(TEST_PLAN_ID))
        .andExpect(jsonPath("$.quickLaunch").value(true))
        .andExpect(jsonPath("$.attributes").isEmpty())
        .andExpect(jsonPath("$.executionStatistic.inProgress").value(1));
  }

  @Test
  void laterQuickRuns_ShouldReuseQuickLaunchAndExecution() throws Exception {
    var first = quickRun(4L);
    var again = quickRun(4L);
    var otherTestCase = quickRun(5L);

    Integer launchId = read(first, "$.launchId");
    assertThat((Boolean) read(again, "$.launchCreated")).isFalse();
    assertThat((Integer) read(again, "$.launchId")).isEqualTo(launchId);
    assertThat((Integer) read(again, "$.executionId"))
        .isEqualTo((Integer) read(first, "$.executionId"));
    assertThat((Boolean) read(otherTestCase, "$.launchCreated")).isFalse();
    assertThat((Integer) read(otherTestCase, "$.launchId")).isEqualTo(launchId);
    assertThat((String) read(otherTestCase, "$.executionStatus")).isEqualTo("IN_PROGRESS");
  }

  @Test
  void quickRun_WithResult_ShouldNotChangeExecution() throws Exception {
    var first = quickRun(4L);
    Integer launchId = read(first, "$.launchId");
    Integer executionId = read(first, "$.executionId");
    mockMvc.perform(patch(PROJECT_URL + "/launch/manual/{launchId}/test-case/execution/{executionId}",
            launchId, executionId)
            .contentType(APPLICATION_JSON)
            .content("{\"status\":\"PASSED\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    var again = quickRun(4L);

    assertThat((String) read(again, "$.executionStatus")).isEqualTo("PASSED");
    assertThat((Integer) read(again, "$.executionId")).isEqualTo(executionId);
  }

  @Test
  void quickLaunchFilter_ShouldKeepOrLeaveOutQuickLaunch() throws Exception {
    Integer launchId = read(quickRun(4L), "$.launchId");

    assertThat(findLaunchIds("true")).containsExactly(launchId);
    assertThat(findLaunchIds("false")).doesNotContain(launchId).contains(200, 202);
  }

  @Test
  void quickLaunchFilter_WithNotEquals_ShouldInvertValue() throws Exception {
    Integer launchId = read(quickRun(4L), "$.launchId");

    assertThat(findLaunchIds("ne", "true")).doesNotContain(launchId).contains(200, 202);
    assertThat(findLaunchIds("ne", "false")).containsExactly(launchId);
  }

  @Test
  void quickLaunchFilter_WithUnsupportedOperator_ShouldReturnBadRequest() throws Exception {
    mockMvc.perform(get(PROJECT_URL + "/launch/manual")
            .param("filter.cnt.quickLaunch", "true")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void testCaseInTestPlan_ShouldMarkQuickLaunchExecution() throws Exception {
    Integer launchId = read(quickRun(4L), "$.launchId");

    var response = mockMvc.perform(get(PROJECT_URL + "/tms/test-plan/{testPlanId}/test-case/{id}",
            TEST_PLAN_ID, 4L)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();

    List<Boolean> quickLaunchFlags =
        read(response, "$.executions[?(@.launch.id == " + launchId + ")].launch.quickLaunch");
    assertThat(quickLaunchFlags).containsExactly(true);
  }

  @Test
  void patchQuickLaunchName_ShouldReturnBadRequest() throws Exception {
    Integer launchId = read(quickRun(4L), "$.launchId");

    mockMvc.perform(patch(PROJECT_URL + "/launch/manual/{launchId}", launchId)
            .contentType(APPLICATION_JSON)
            .content("{\"name\":\"Renamed\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void quickRunAfterQuickLaunchDeleted_ShouldCreateNewQuickLaunch() throws Exception {
    Integer launchId = read(quickRun(4L), "$.launchId");
    mockMvc.perform(delete(PROJECT_URL + "/launch/manual/{launchId}", launchId)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    var result = quickRun(4L);

    assertThat((Boolean) read(result, "$.launchCreated")).isTrue();
    assertThat((Integer) read(result, "$.launchId")).isNotEqualTo(launchId);
  }

  @Test
  void quickRun_WithTestCaseNotInPlanOrUnknownPlan_ShouldReturnNotFound() throws Exception {
    // test case 7 is in test plan 2 only
    quickRun(TEST_PLAN_ID, 7L, status().isNotFound());
    quickRun(999L, 4L, status().isNotFound());
  }
}
