package com.epam.reportportal.base.core.tms.controller.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.ResultActions;

/**
 * A test case execution result from the past: the times of the execution PATCH (EPMRPP-124787).
 *
 * <p>Fixture: launch 202 starts at 2024-01-17 10:00 and has no end; its execution 15 (item 2005,
 * folder item 10007, both from 10:05) is In Progress. Launch 201 starts at 2024-01-16 10:00;
 * its execution 12 (item 2002) passed from 10:05 to 10:20 and its execution 13 (item 2003) passed
 * from 10:25 to 10:35. Launch 100 started at 2023-10-06 10:00 and ended at 11:00; its execution
 * 1 (item 1000) passed from 10:00 to 10:05.
 */
@Sql("/db/tms/tms-manual-launch/tms-manual-launch-fill.sql")
class TmsExecutionPastTimeIntegrationTest extends BaseMvcTest {

  private static final String EXECUTION_URL =
      "/v1/project/superadmin_personal/launch/manual/%d/test-case/execution/%d";

  @Autowired
  private TestItemRepository testItemRepository;
  @Autowired
  private LaunchRepository launchRepository;
  @Autowired
  private TmsTestCaseExecutionRepository executionRepository;
  @PersistenceContext
  private EntityManager entityManager;

  @Test
  void finishWithPastTimesKeepsThemOnTheExecutionItemAndFolder() throws Exception {
    var start = Instant.parse("2024-01-17T10:02:00Z");
    var end = Instant.parse("2024-01-17T10:07:30Z");

    patchExecution(202, 15, """
        {"status": "PASSED", "startTime": "2024-01-17T10:02:00Z", "endTime": "2024-01-17T10:07:30Z"}
        """)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.executionStatus").value("PASSED"))
        .andExpect(jsonPath("$.startedAt").value(start.toEpochMilli()))
        .andExpect(jsonPath("$.finishedAt").value(end.toEpochMilli()))
        .andExpect(jsonPath("$.duration").value(330_000));

    entityManager.flush();
    entityManager.clear();
    var item = testItemRepository.findById(2005L).orElseThrow();
    assertThat(item.getStartTime()).isEqualTo(start);
    assertThat(item.getItemResults().getEndTime()).isEqualTo(end);
    assertThat(item.getItemResults().getDuration()).isEqualTo(330d);
    // the folder started at 10:05: it moves back to the start of its case
    assertThat(testItemRepository.findById(10007L).orElseThrow().getStartTime()).isEqualTo(start);
    // the launch is not finished: it gets no end
    assertThat(launchRepository.findById(202L).orElseThrow().getEndTime()).isNull();
  }

  @Test
  void finishWithEpochMillisIsAccepted() throws Exception {
    var end = Instant.parse("2024-01-17T11:00:00Z");

    patchExecution(202, 15, """
        {"status": "FAILED", "endTime": %d}
        """.formatted(end.toEpochMilli()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.finishedAt").value(end.toEpochMilli()))
        // the start of the item stays: 10:05
        .andExpect(jsonPath("$.duration").value(55 * 60_000));
  }

  @Test
  void finishWithoutTimesTakesTheTimeOfTheRequest() throws Exception {
    var before = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    patchExecution(202, 15, """
        {"status": "PASSED"}
        """)
        .andExpect(status().isOk());

    entityManager.flush();
    entityManager.clear();
    var item = testItemRepository.findById(2005L).orElseThrow();
    assertThat(item.getStartTime()).isEqualTo(Instant.parse("2024-01-17T10:05:00Z"));
    assertThat(item.getItemResults().getEndTime()).isAfterOrEqualTo(before);
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      // in the future
      "{\"status\": \"PASSED\", \"endTime\": \"2999-01-01T00:00:00Z\"}"
          + "|endTime 2999-01-01T00:00:00Z is in the future",
      "{\"status\": \"IN_PROGRESS\", \"startTime\": \"2999-01-01T00:00:00Z\"}"
          + "|startTime 2999-01-01T00:00:00Z is in the future",
      // the end before the start
      "{\"status\": \"PASSED\", \"startTime\": \"2024-01-17T12:00:00Z\", "
          + "\"endTime\": \"2024-01-17T11:00:00Z\"}"
          + "|endTime 2024-01-17T11:00:00Z is before startTime 2024-01-17T12:00:00Z",
      "{\"status\": \"PASSED\", \"endTime\": \"2024-01-17T10:03:00Z\"}"
          + "|before the start of the execution 2024-01-17T10:05:00Z; send startTime as well",
      // before the start of the launch
      "{\"status\": \"PASSED\", \"startTime\": \"2024-01-16T10:00:00Z\", "
          + "\"endTime\": \"2024-01-17T11:00:00Z\"}"
          + "|startTime 2024-01-16T10:00:00Z is before the start of the launch",
      // the end needs a final status, and the times need a status
      "{\"status\": \"IN_PROGRESS\", \"endTime\": \"2024-01-17T11:00:00Z\"}"
          + "|endTime can be sent only with a final status, not with IN_PROGRESS",
      "{\"endTime\": \"2024-01-17T11:00:00Z\"}"
          + "|startTime and endTime can be sent only together with a status"
  })
  void invalidTimesAreRejectedAndChangeNothing(String body, String message) throws Exception {
    patchExecution(202, 15, body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(containsString(message)));

    entityManager.clear();
    var item = testItemRepository.findById(2005L).orElseThrow();
    assertThat(item.getItemResults().getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
    assertThat(item.getStartTime()).isEqualTo(Instant.parse("2024-01-17T10:05:00Z"));
  }

  @Test
  void unparsableTimeIsRejected() throws Exception {
    patchExecution(202, 15, """
        {"status": "PASSED", "endTime": "yesterday"}
        """)
        .andExpect(status().isBadRequest());
  }

  @Test
  void reRunFromThePastGivesTheRetryItemTheTimes() throws Exception {
    var start = Instant.parse("2024-01-16T11:00:00Z");
    var end = Instant.parse("2024-01-16T11:10:00Z");

    patchExecution(201, 13, """
        {"status": "TO_RUN", "startTime": "2024-01-16T11:00:00Z"}
        """)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.startedAt").value(start.toEpochMilli()));
    patchExecution(201, 13, """
        {"status": "PASSED", "endTime": "2024-01-16T11:10:00Z"}
        """)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.finishedAt").value(end.toEpochMilli()))
        .andExpect(jsonPath("$.duration").value(600_000));

    entityManager.flush();
    entityManager.clear();
    var retryItemId = executionRepository.findById(13L).orElseThrow().getTestItem().getItemId();
    assertThat(retryItemId).isNotEqualTo(2003L);
    var retryItem = testItemRepository.findById(retryItemId).orElseThrow();
    assertThat(retryItem.getRetryOf()).isEqualTo(2003L);
    assertThat(retryItem.getStartTime()).isEqualTo(start);
    assertThat(retryItem.getItemResults().getEndTime()).isEqualTo(end);
  }

  @Test
  void changeOfAFinalResultTakesTheNewTimes() throws Exception {
    patchExecution(201, 12, """
        {"status": "FAILED", "startTime": "2024-01-16T10:01:00Z", "endTime": "2024-01-16T10:30:00Z"}
        """)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.executionStatus").value("FAILED"))
        .andExpect(jsonPath("$.duration").value(29 * 60_000));

    entityManager.flush();
    entityManager.clear();
    var item = testItemRepository.findById(2002L).orElseThrow();
    assertThat(item.getItemResults().getDuration()).isEqualTo(29 * 60d);
  }

  @Test
  void sameStatusWithAStartAfterTheEndIsRejected() throws Exception {
    // execution 12 ended at 10:20
    patchExecution(201, 12, """
        {"status": "PASSED", "startTime": "2024-01-16T10:30:00Z"}
        """)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(containsString(
            "is after the end of the execution 2024-01-16T10:20:00Z; send endTime as well")));
  }

  @Test
  void laterEndMovesTheEndOfAFinishedLaunch() throws Exception {
    patchExecution(100, 1, """
        {"status": "FAILED", "endTime": "2023-10-06T12:00:00Z"}
        """)
        .andExpect(status().isOk());

    entityManager.flush();
    entityManager.clear();
    assertThat(launchRepository.findById(100L).orElseThrow().getEndTime())
        .isEqualTo(Instant.parse("2023-10-06T12:00:00Z"));
  }

  private ResultActions patchExecution(long launchId, long executionId, String body)
      throws Exception {
    return mockMvc.perform(patch(EXECUTION_URL.formatted(launchId, executionId))
        .contentType(APPLICATION_JSON)
        .content(body)
        .with(token(oAuthHelper.getSuperadminToken())));
  }
}
