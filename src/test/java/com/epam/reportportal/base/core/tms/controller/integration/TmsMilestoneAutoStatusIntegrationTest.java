package com.epam.reportportal.base.core.tms.controller.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.core.tms.service.TmsMilestoneAutoStatusService;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsMilestoneRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsMilestone;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.enums.TmsMilestoneStatus;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.jdbc.Sql;

/**
 * Integration tests for the automatic milestone status options (EPMRPP-109759).
 */
@Sql("/db/tms/tms-milestone/tms-milestone-auto-status-fill.sql")
class TmsMilestoneAutoStatusIntegrationTest extends BaseMvcTest {

  private static final String MILESTONE_URL = "/v1/project/superadmin_personal/tms/milestone";

  @PersistenceContext
  private EntityManager entityManager;

  @Autowired
  private TmsMilestoneRepository tmsMilestoneRepository;

  @Autowired
  private TmsMilestoneAutoStatusService tmsMilestoneAutoStatusService;

  private static final Long PROJECT_ID = 1L;

  // findByIdAndProjectId, not findById: the entity maps product_version_id as non-optional, so
  // findById inner-joins it and misses milestones without a product version (service-api#2940).
  private TmsMilestone reload(long milestoneId) {
    entityManager.clear();
    return tmsMilestoneRepository.findByIdAndProjectId(milestoneId, PROJECT_ID).orElseThrow();
  }

  private TmsMilestoneStatus statusOf(long milestoneId) {
    return reload(milestoneId).getStatus();
  }

  @Test
  void applyToAll_shouldMoveOnlyMilestonesWhoseOptionsApply() {
    var changed = tmsMilestoneAutoStatusService.applyToAll(Instant.now());

    assertEquals(4, changed);
    assertEquals(TmsMilestoneStatus.TESTING, statusOf(900));
    assertEquals(TmsMilestoneStatus.SCHEDULED, statusOf(901));
    assertEquals(TmsMilestoneStatus.SCHEDULED, statusOf(902));
    assertEquals(TmsMilestoneStatus.COMPLETED, statusOf(903));
    assertEquals(TmsMilestoneStatus.TESTING, statusOf(904));
    assertEquals(TmsMilestoneStatus.TESTING, statusOf(905));
    assertEquals(TmsMilestoneStatus.SCHEDULED, statusOf(906));
    assertEquals(TmsMilestoneStatus.COMPLETED, statusOf(907));
    assertEquals(TmsMilestoneStatus.TESTING, statusOf(908));
    assertEquals(TmsMilestoneStatus.SCHEDULED, statusOf(909));
    assertEquals(TmsMilestoneStatus.COMPLETED, statusOf(910));
    // Interrupted is not Passed, Failed or Skipped
    assertEquals(TmsMilestoneStatus.SCHEDULED, statusOf(911));
  }

  @Test
  void existsExecutedTestByMilestoneId_shouldIgnoreTestsToRunAndInProgress() {
    assertTrue(tmsMilestoneRepository.existsExecutedTestByMilestoneId(905L));
    assertFalse(tmsMilestoneRepository.existsExecutedTestByMilestoneId(906L));
    assertFalse(tmsMilestoneRepository.existsExecutedTestByMilestoneId(909L));
    assertFalse(tmsMilestoneRepository.existsExecutedTestByMilestoneId(901L));
    assertFalse(tmsMilestoneRepository.existsExecutedTestByMilestoneId(911L));
  }

  @Test
  void existsExecutedTestByMilestoneId_shouldSeeExecutionBeforeRetry() {
    // The only Passed result of 912 was retried to To Run
    assertTrue(tmsMilestoneRepository.existsExecutedTestByMilestoneId(912L));
  }

  @Test
  void patchMilestone_manualStatusChangeAfterRetriedExecution_shouldNotStartAgain()
      throws Exception {
    mockMvc.perform(patch(MILESTONE_URL + "/912")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"SCHEDULED\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.autoStartOnFirstExecution").value(false));

    // The retry passes: the first execution happened before the manual change
    mockMvc.perform(patch("/v1/project/superadmin_personal/launch/manual/912/test-case/execution/90912")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"PASSED\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    assertEquals(TmsMilestoneStatus.SCHEDULED, statusOf(912));
  }

  @Test
  void onTestExecuted_shouldStartScheduledMilestoneOfLaunch() {
    tmsMilestoneAutoStatusService.onTestExecuted(906L);

    assertEquals(TmsMilestoneStatus.TESTING, statusOf(906));
    assertEquals(TmsMilestoneStatus.SCHEDULED, statusOf(902));
  }

  @Test
  void createMilestone_withOptions_shouldStoreThemAndApplyThem() throws Exception {
    mockMvc.perform(post(MILESTONE_URL)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"name": "Auto status create", "type": "SPRINT", "status": "SCHEDULED",
                 "startDate": "2020-01-01T00:00:00Z", "endDate": "2099-01-01T00:00:00Z",
                 "autoStartOnStartDate": true, "autoCompleteAfterDeadline": true}
                """)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("TESTING"))
        .andExpect(jsonPath("$.autoStartOnStartDate").value(true))
        .andExpect(jsonPath("$.autoStartOnFirstExecution").value(false))
        .andExpect(jsonPath("$.autoCompleteAfterDeadline").value(true));
  }

  @Test
  void createMilestone_withoutOptions_shouldDefaultToFalseAndKeepStatus() throws Exception {
    mockMvc.perform(post(MILESTONE_URL)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"name": "Manual status create", "type": "SPRINT", "status": "SCHEDULED",
                 "startDate": "2020-01-01T00:00:00Z", "endDate": "2020-01-31T00:00:00Z"}
                """)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.autoStartOnStartDate").value(false))
        .andExpect(jsonPath("$.autoStartOnFirstExecution").value(false))
        .andExpect(jsonPath("$.autoCompleteAfterDeadline").value(false));
  }

  @Test
  void patchMilestone_withoutOptions_shouldKeepSavedOptions() throws Exception {
    mockMvc.perform(patch(MILESTONE_URL + "/902")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\": \"Renamed\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.autoStartOnStartDate").value(true));

    assertTrue(reload(902).isAutoStartOnStartDate());
  }

  @Test
  void patchMilestone_enablingOption_shouldApplyItOnSave() throws Exception {
    mockMvc.perform(patch(MILESTONE_URL + "/901")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"SCHEDULED\", \"autoStartOnStartDate\": true}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("TESTING"))
        .andExpect(jsonPath("$.autoStartOnStartDate").value(true));
  }

  @Test
  void patchMilestone_disablingOption_shouldKeepCurrentStatus() throws Exception {
    mockMvc.perform(patch(MILESTONE_URL + "/900")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"autoStartOnStartDate\": false}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.autoStartOnStartDate").value(false));
  }

  @Test
  void patchMilestone_manualStatusChange_shouldWinOverOptions() throws Exception {
    mockMvc.perform(patch(MILESTONE_URL + "/908")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"SCHEDULED\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.autoStartOnStartDate").value(false));

    // The start date event is spent: the job does not move the milestone back to Testing.
    tmsMilestoneAutoStatusService.applyToAll(Instant.now());
    assertEquals(TmsMilestoneStatus.SCHEDULED, statusOf(908));
  }

  @Test
  void patchMilestone_manualStatusChangeAfterAutoComplete_shouldNotBeCompletedAgain()
      throws Exception {
    tmsMilestoneAutoStatusService.applyToAll(Instant.now());
    assertEquals(TmsMilestoneStatus.COMPLETED, statusOf(903));

    mockMvc.perform(patch(MILESTONE_URL + "/903")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"TESTING\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("TESTING"))
        .andExpect(jsonPath("$.autoCompleteAfterDeadline").value(false));

    tmsMilestoneAutoStatusService.applyToAll(Instant.now());
    assertEquals(TmsMilestoneStatus.TESTING, statusOf(903));
  }

  @Test
  void patchMilestone_manualStatusChangeBeforeDeadline_shouldStillCompleteAfterDeadline()
      throws Exception {
    mockMvc.perform(patch(MILESTONE_URL + "/904")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"SCHEDULED\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.autoCompleteAfterDeadline").value(true));

    // Deadline 2099-01-01: its day is over on 2099-01-02 (UTC).
    tmsMilestoneAutoStatusService.applyToAll(Instant.parse("2099-01-02T00:05:00Z"));
    assertEquals(TmsMilestoneStatus.COMPLETED, statusOf(904));
  }

  @Test
  void patchMilestone_manualStatusChangeAfterFirstExecution_shouldNotStartAgain()
      throws Exception {
    mockMvc.perform(patch(MILESTONE_URL + "/905")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"COMPLETED\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.autoStartOnFirstExecution").value(false));

    mockMvc.perform(patch(MILESTONE_URL + "/905")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"SCHEDULED\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SCHEDULED"));

    tmsMilestoneAutoStatusService.applyToAll(Instant.now());
    assertEquals(TmsMilestoneStatus.SCHEDULED, statusOf(905));
  }

  @Test
  void patchExecution_inProgressWithComment_shouldSaveCommentAndKeepMilestoneScheduled()
      throws Exception {
    mockMvc.perform(patch("/v1/project/superadmin_personal/launch/manual/906/test-case/execution/90906")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"IN_PROGRESS\", \"executionComment\": {\"comment\": \"started\"}}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.executionComment.comment").value("started"));

    // In Progress is not an executed status
    assertEquals(TmsMilestoneStatus.SCHEDULED, statusOf(906));
  }

  @Test
  void patchExecution_skipped_shouldStartMilestone() throws Exception {
    mockMvc.perform(patch("/v1/project/superadmin_personal/launch/manual/906/test-case/execution/90906")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"SKIPPED\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    assertEquals(TmsMilestoneStatus.TESTING, statusOf(906));
  }
}
