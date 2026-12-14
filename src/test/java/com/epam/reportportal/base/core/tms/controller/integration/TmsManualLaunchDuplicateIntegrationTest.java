package com.epam.reportportal.base.core.tms.controller.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanRepository;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlMergeMode;
import org.springframework.test.context.jdbc.SqlMergeMode.MergeMode;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/**
 * Duplicate launch (US-TMS-LTP-008). Source launch 203 has the executions: test case 4 (PASSED and
 * FAILED), 6 (PASSED), 7 (PASSED) and 10 (SKIPPED).
 */
@Sql("/db/tms/tms-manual-launch/tms-manual-launch-fill.sql")
// the statements of a test run after the fill script, not instead of it
@SqlMergeMode(MergeMode.MERGE)
class TmsManualLaunchDuplicateIntegrationTest extends BaseMvcTest {

  private static final String URL = "/v1/project/superadmin_personal/launch/manual/";
  private static final long SOURCE_LAUNCH_ID = 203L;

  private final JsonMapper mapper = JsonMapper.builder().build();

  @Autowired
  private LaunchRepository launchRepository;
  @Autowired
  private TmsTestCaseExecutionRepository executionRepository;
  @Autowired
  private TmsTestPlanRepository testPlanRepository;

  private ResultActions duplicate(long launchId, String body) throws Exception {
    return mockMvc.perform(post(URL + launchId + "/duplicate")
        .contentType(APPLICATION_JSON)
        .content(body)
        .with(token(oAuthHelper.getSuperadminToken())));
  }

  private long duplicateOk(String body) throws Exception {
    var content = duplicate(SOURCE_LAUNCH_ID, body)
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    return mapper.readTree(content).get("id").asLong();
  }

  private Map<String, Long> statusCounts(long launchId) {
    return executionRepository.findTestCaseExecutionCountsByLaunchId(launchId).stream()
        .collect(Collectors.toMap(row -> String.valueOf(row.getStatus()), row -> row.getCount()));
  }

  @Test
  void duplicateCopiesEveryTestCaseAsToRunAndKeepsTheSource() throws Exception {
    var sourceCounts = statusCounts(SOURCE_LAUNCH_ID);

    var content = duplicate(SOURCE_LAUNCH_ID,
        "{\"name\":\"Copy of 203\",\"description\":\"Nightly\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.addTestCasesStatistic.successCount").value(4))
        .andExpect(jsonPath("$.addTestCasesStatistic.failureCount").value(0))
        .andReturn().getResponse().getContentAsString();
    var newLaunchId = mapper.readTree(content).get("id").asLong();

    assertEquals(Set.of(4L, 6L, 7L, 10L), executionRepository.findTestCaseIdsByLaunchId(newLaunchId));
    // results are not copied: every execution of the new launch is To run
    assertEquals(Map.of("TO_RUN", 4L), statusCounts(newLaunchId));
    var newLaunch = launchRepository.findById(newLaunchId).orElseThrow();
    assertEquals("Copy of 203", newLaunch.getName());
    assertEquals("Nightly", newLaunch.getDescription());
    assertEquals(sourceCounts, statusCounts(SOURCE_LAUNCH_ID));
  }

  @Test
  void duplicateByStatusCopiesOnlyTheMatchingTestCases() throws Exception {
    var newLaunchId = duplicateOk("{\"name\":\"Failed or skipped\","
        + "\"testCaseFilter\":{\"statuses\":[\"FAILED\",\"SKIPPED\"],\"priorities\":[]}}");

    assertEquals(Set.of(4L, 10L), executionRepository.findTestCaseIdsByLaunchId(newLaunchId));
  }

  @Test
  @Sql(statements = {
      "UPDATE tms_test_case_execution SET priority = 'CRITICAL' WHERE id = 20",
      "UPDATE tms_test_case_execution SET priority = 'HIGH' WHERE id = 17"})
  void duplicateByStatusAndPriorityCombinesTheGroupsWithAnd() throws Exception {
    var newLaunchId = duplicateOk("{\"name\":\"Failed or skipped, critical\","
        + "\"testCaseFilter\":{\"statuses\":[\"FAILED\",\"SKIPPED\"],"
        + "\"priorities\":[\"BLOCKER\",\"CRITICAL\"]}}");

    assertEquals(Set.of(10L), executionRepository.findTestCaseIdsByLaunchId(newLaunchId));
  }

  @Test
  void duplicateWithNothingCheckedCreatesAnEmptyLaunchWithTestPlanAndAttributes()
      throws Exception {
    var newLaunchId = duplicateOk("{\"name\":\"Empty copy\",\"testPlan\":{\"id\":2},"
        + "\"attributes\":[{\"key\":\"sprint\",\"value\":\"Sprint-25\"}],"
        + "\"testCaseFilter\":{\"statuses\":[],\"priorities\":[]}}");

    assertEquals(Set.of(), executionRepository.findTestCaseIdsByLaunchId(newLaunchId));
    var newLaunch = launchRepository.findById(newLaunchId).orElseThrow();
    assertEquals(2L, newLaunch.getTestPlanId());
    assertEquals(Set.of("sprint:Sprint-25"), newLaunch.getAttributes().stream()
        .filter(attribute -> !Boolean.TRUE.equals(attribute.isSystem()))
        .map(attribute -> attribute.getKey() + ":" + attribute.getValue())
        .collect(Collectors.toSet()));
  }

  @Test
  @Sql(statements = "INSERT INTO launch_attribute (id, key, value, system, launch_id) "
      + "VALUES (9001, 'quickLaunch', 'true', true, 203)")
  void duplicateOfQuickLaunchReturnsBadRequest() throws Exception {
    var launchCount = launchRepository.count();

    duplicate(SOURCE_LAUNCH_ID, "{\"name\":\"Quick copy\"}").andExpect(status().isBadRequest());

    assertEquals(launchCount, launchRepository.count());
  }

  @Test
  void duplicateWithoutNameOrWithTooLongNameReturnsBadRequest() throws Exception {
    var launchCount = launchRepository.count();

    duplicate(SOURCE_LAUNCH_ID, "{\"description\":\"x\"}").andExpect(status().isBadRequest());
    duplicate(SOURCE_LAUNCH_ID, "{\"name\":\"" + "a".repeat(257) + "\"}")
        .andExpect(status().isBadRequest());

    assertEquals(launchCount, launchRepository.count());
  }

  @Test
  @Sql(statements = "INSERT INTO tms_milestone (id, name, status, start_date, end_date, type, "
      + "project_id, display_id) VALUES (95130, 'Milestone 95130', 'SCHEDULED', "
      + "'2026-01-01 00:00:00', '2026-01-31 00:00:00', 'RELEASE', 1, 'M-95130')")
  void duplicateWithNewTestPlanCreatesThePlanAndLinksTheLaunch() throws Exception {
    var newLaunchId = duplicateOk("{\"name\":\"Copy with a new plan\","
        + "\"testPlan\":{\"name\":\"Sprint 13\",\"milestoneId\":95130}}");

    var testPlanId = launchRepository.findById(newLaunchId).orElseThrow().getTestPlanId();
    assertEquals("Sprint 13", testPlanRepository.findById(testPlanId).orElseThrow().getName());
    assertEquals(Set.of(4L, 6L, 7L, 10L), executionRepository.findTestCaseIdsByLaunchId(newLaunchId));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      // a supplied but blank name
      "{\"name\":\"   \",\"milestoneId\":1}",
      // an attribute with neither an id nor a key
      "{\"name\":\"Sprint 13\",\"milestoneId\":1,\"attributes\":[{}]}"
  })
  void duplicateWithInvalidNewTestPlanReturnsBadRequest(String testPlan) throws Exception {
    var launchCount = launchRepository.count();
    var testPlanCount = testPlanRepository.count();

    duplicate(SOURCE_LAUNCH_ID, "{\"name\":\"Copy\",\"testPlan\":" + testPlan + "}")
        .andExpect(status().isBadRequest());

    assertEquals(launchCount, launchRepository.count());
    assertEquals(testPlanCount, testPlanRepository.count());
  }

  @Test
  void duplicateWithUnknownStatusReturnsBadRequest() throws Exception {
    duplicate(SOURCE_LAUNCH_ID, "{\"name\":\"x\",\"testCaseFilter\":{\"statuses\":[\"BROKEN\"]}}")
        .andExpect(status().isBadRequest());
  }

  @Test
  void duplicateOfLaunchOfAnotherProjectOrOfAutomationLaunchReturnsNotFound() throws Exception {
    duplicate(205L, "{\"name\":\"x\"}").andExpect(status().isNotFound());
    duplicate(204L, "{\"name\":\"x\"}").andExpect(status().isNotFound());
  }

  @Test
  void countReturnsExecutionsByStatusAndPriority() throws Exception {
    mockMvc.perform(get(URL + SOURCE_LAUNCH_ID + "/test-case/count")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.statuses.TO_RUN").value(0))
        .andExpect(jsonPath("$.statuses.IN_PROGRESS").value(0))
        .andExpect(jsonPath("$.statuses.PASSED").value(3))
        .andExpect(jsonPath("$.statuses.FAILED").value(1))
        .andExpect(jsonPath("$.statuses.SKIPPED").value(1))
        .andExpect(jsonPath("$.priorities.BLOCKER").value(0))
        .andExpect(jsonPath("$.priorities.UNSPECIFIED").value(5));
  }

  @Test
  void countOfUnknownLaunchReturnsNotFound() throws Exception {
    mockMvc.perform(get(URL + "99999/test-case/count")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }
}
