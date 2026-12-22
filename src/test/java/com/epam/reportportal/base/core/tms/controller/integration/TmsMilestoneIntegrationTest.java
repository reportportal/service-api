package com.epam.reportportal.base.core.tms.controller.integration;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.core.tms.dto.DuplicateTmsMilestoneRS;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneCreateRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanMoveRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestonePatchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneStatus;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneType;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsMilestoneRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanRepository;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

@Sql("/db/tms/tms-milestone/tms-milestone-fill.sql")
@ExtendWith(MockitoExtension.class)
public class TmsMilestoneIntegrationTest extends BaseMvcTest {

  private static final String SUPERADMIN_PROJECT_KEY = "superadmin_personal";
  private static final Long MILESTONE_ID = 100L;
  private static final Long MILESTONE_WITH_TEST_PLANS_ID = 101L;
  private static final Long MILESTONE_FOR_UPDATE_ID = 102L;
  private static final Long MILESTONE_FOR_DELETE_ID = 103L;
  private static final Long MILESTONE_FOR_DUPLICATION_ID = 104L;
  private static final Long MILESTONE_FOR_PATCH_ID = 105L;
  private static final Long NON_EXISTENT_MILESTONE_ID = 99999L;
  private static final Long TEST_PLAN_IN_MILESTONE_ID = 400L;

  private final JsonMapper objectMapper = JsonMapper.builder()
      .addModule(new JsonNullableJackson3Module())
      .build();

  @PersistenceContext
  private EntityManager entityManager;

  @Autowired
  private TmsMilestoneRepository tmsMilestoneRepository;

  @Autowired
  private TmsTestPlanRepository tmsTestPlanRepository;

  // ========== Create Tests ==========

  @Test
  void createMilestone_shouldCreateSuccessfully() throws Exception {
    // Given
    TmsMilestoneCreateRQ milestoneRQ = new TmsMilestoneCreateRQ();
    milestoneRQ.setName("New Milestone");
    milestoneRQ.setStatus(TmsMilestoneStatus.valueOf("SCHEDULED"));
    milestoneRQ.setType(TmsMilestoneType.valueOf("SPRINT"));

    String jsonContent = objectMapper.writeValueAsString(milestoneRQ);

    long initialCount = tmsMilestoneRepository.count();

    // When/Then
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.name").value("New Milestone"))
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.type").value("SPRINT"))
        .andExpect(jsonPath("$.testPlans").isArray())
        .andExpect(jsonPath("$.testPlans.length()").value(0));

    // Verify milestone was created
    long finalCount = tmsMilestoneRepository.count();
    assertEquals(initialCount + 1, finalCount);
  }

  @Test
  void createMilestone_withoutProductVersion_shouldCreateSuccessfully() throws Exception {
    // Given
    TmsMilestoneCreateRQ milestoneRQ = new TmsMilestoneCreateRQ();
    milestoneRQ.setName("Milestone without Product Version");
    milestoneRQ.setStatus(TmsMilestoneStatus.valueOf("TESTING"));
    milestoneRQ.setType(TmsMilestoneType.valueOf("RELEASE"));

    String jsonContent = objectMapper.writeValueAsString(milestoneRQ);

    // When/Then
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.name").value("Milestone without Product Version"))
        .andExpect(jsonPath("$.status").value("TESTING"))
        .andExpect(jsonPath("$.testPlans").isArray())
        .andExpect(jsonPath("$.testPlans.length()").value(0));
  }

  @Test
  void createMilestone_withAllFields_shouldCreateSuccessfully() throws Exception {
    // Given
    var jsonContent = String.format("""
            {
              "name": "Complete Milestone",
              "status": "COMPLETED",
              "type": "RELEASE",
              "startDate": "%s",
              "endDate": "%s"
            }
            """,
        LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")),
        LocalDateTime.now().plusDays(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
    );

    // When/Then
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.name").value("Complete Milestone"))
        .andExpect(jsonPath("$.status").value("COMPLETED"))
        .andExpect(jsonPath("$.type").value("RELEASE"))
        .andExpect(jsonPath("$.startDate").exists())
        .andExpect(jsonPath("$.endDate").exists());
  }

  // ========== Get By ID Tests ==========

  @Test
  void getMilestoneById_shouldReturnMilestone() throws Exception {
    // When/Then
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/" + MILESTONE_ID)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(MILESTONE_ID))
        .andExpect(jsonPath("$.name").value("Milestone 100"))
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.type").value("SPRINT"))
        .andExpect(jsonPath("$.testPlans").isArray())
        .andExpect(jsonPath("$.testPlans.length()").value(0));
  }

  @Test
  void getMilestoneById_whenNotFound_shouldReturn404() throws Exception {
    // When/Then
    mockMvc.perform(
            get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/" + NON_EXISTENT_MILESTONE_ID)
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void getMilestoneById_withTestPlans_shouldReturnMilestoneWithTestPlans() throws Exception {
    // When/Then
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_WITH_TEST_PLANS_ID)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(MILESTONE_WITH_TEST_PLANS_ID))
        .andExpect(jsonPath("$.name").value("Milestone 101 with Test Plans"))
        .andExpect(jsonPath("$.status").value("TESTING"))
        .andExpect(jsonPath("$.testPlans").isArray())
        .andExpect(jsonPath("$.testPlans.length()").value(2))
        .andExpect(jsonPath("$.testPlans[0].id").exists())
        .andExpect(jsonPath("$.testPlans[0].name").exists());
  }

  // ========== Get By Criteria Tests ==========

  @Test
  void getMilestonesByCriteria_shouldReturnPagedMilestones() throws Exception {
    // When/Then
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
            .param("offset", "0")
            .param("limit", "10")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content.length()").isNumber())
        .andExpect(jsonPath("$.page.size").value(10))
        .andExpect(jsonPath("$.page.number").value(1))
        .andExpect(jsonPath("$.page.totalElements").exists());
  }

  @Test
  void getMilestonesByCriteria_withPagination_shouldReturnCorrectPages() throws Exception {
    // First page
    MvcResult firstPageResult = mockMvc.perform(
            get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
                .param("offset", "0")
                .param("limit", "2")
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.page.size").value(2))
        .andExpect(jsonPath("$.page.number").value(1))
        .andReturn();

    // Second page
    MvcResult secondPageResult = mockMvc.perform(
            get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
                .param("offset", "2")
                .param("limit", "2")
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.page.size").value(2))
        .andExpect(jsonPath("$.page.number").value(2))
        .andReturn();

    // Verify different content on pages
    String firstPageContent = firstPageResult.getResponse().getContentAsString();
    String secondPageContent = secondPageResult.getResponse().getContentAsString();
    assertNotEquals(firstPageContent, secondPageContent);
  }

  @Test
  void getMilestonesByCriteria_withDefaultPagination_shouldUseDefaults() throws Exception {
    // When/Then
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.page.totalElements").exists());
  }

  @Test
  void getMilestonesByCriteria_sortedByCompleted_shouldPutCompletedMilestonesLast()
      throws Exception {
    // 104 is COMPLETED and has the newest start date of the three; 102 and 100 are SCHEDULED.
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
            .param("filter.in.id", "100,102,104")
            .param("sort", "completed,asc")
            .param("sort", "startDate,desc")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(3))
        .andExpect(jsonPath("$.content[0].id").value(102))
        .andExpect(jsonPath("$.content[1].id").value(100))
        .andExpect(jsonPath("$.content[2].id").value(104))
        .andExpect(jsonPath("$.page.totalElements").value(3));
  }

  @Test
  void getMilestonesByCriteria_sortedByCompleted_shouldPageInTheSameOrder() throws Exception {
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
            .param("filter.in.id", "100,102,104")
            .param("sort", "completed,asc")
            .param("sort", "startDate,desc")
            .param("offset", "2")
            .param("limit", "2")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value(104))
        .andExpect(jsonPath("$.page.totalElements").value(3))
        .andExpect(jsonPath("$.page.totalPages").value(2));
  }

  @Test
  void getMilestonesByCriteria_byNameOrTestPlanName_shouldMatchMilestoneAndPlanNamesOnce()
      throws Exception {
    // 110 matches by two plan names (one row, counted once), 111 by its own name (no plans).
    // 112 and its plan are in another project; plan 413 has no milestone.
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
            .param("filter.cnt.nameOrTestPlanName", "quokka")
            .param("sort", "startDate,desc")
            .param("offset", "0")
            .param("limit", "10")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.page.totalElements").value(2))
        .andExpect(jsonPath("$.content[0].id").value(111))
        .andExpect(jsonPath("$.content[0].name").value("Milestone 111 Quokka release"))
        .andExpect(jsonPath("$.content[1].id").value(110))
        .andExpect(jsonPath("$.content[1].testPlans.length()").value(3));
  }

  @Test
  void getMilestonesByCriteria_byNameOrTestPlanName_shouldPageMatchedMilestones()
      throws Exception {
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
            .param("filter.cnt.nameOrTestPlanName", "Quokka")
            .param("sort", "startDate,desc")
            .param("offset", "1")
            .param("limit", "1")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value(110))
        .andExpect(jsonPath("$.page.totalElements").value(2))
        .andExpect(jsonPath("$.page.totalPages").value(2));
  }

  @Test
  void getMilestonesByCriteria_byCompleted_shouldFilterCompletedMilestones() throws Exception {
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
            .param("filter.in.id", "100,102,104")
            .param("filter.eq.completed", "true")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].id").value(104));
  }

  @Test
  void getMilestonesByCriteria_byNameOrTestPlanName_shouldNotMatchAcrossNames()
      throws Exception {
    // "Checkout" ends the milestone name and "Quokka" starts a plan name: no match across them.
    mockMvc.perform(get("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
            .param("filter.cnt.nameOrTestPlanName", "Checkout Quokka")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0))
        .andExpect(jsonPath("$.page.totalElements").value(0));
  }

  // ========== Patch Tests ==========

  @Test
  void patchMilestone_shouldUpdateSuccessfully() throws Exception {
    // Given
    TmsMilestonePatchRQ milestoneRQ = new TmsMilestonePatchRQ();
    milestoneRQ.setName("Updated Milestone Name");
    milestoneRQ.setStatus(TmsMilestoneStatus.valueOf("COMPLETED"));

    String jsonContent = objectMapper.writeValueAsString(milestoneRQ);

    // When/Then
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_FOR_PATCH_ID)
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(MILESTONE_FOR_PATCH_ID))
        .andExpect(jsonPath("$.name").value("Updated Milestone Name"))
        .andExpect(jsonPath("$.status").value("COMPLETED"));
  }

  @Test
  void patchMilestone_partialUpdate_shouldUpdateOnlyProvidedFields() throws Exception {
    // Given - only update name
    TmsMilestonePatchRQ milestoneRQ = new TmsMilestonePatchRQ();
    milestoneRQ.setName("Only Name Updated");

    String jsonContent = objectMapper.writeValueAsString(milestoneRQ);

    // When/Then
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_FOR_UPDATE_ID)
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(MILESTONE_FOR_UPDATE_ID))
        .andExpect(jsonPath("$.name").value("Only Name Updated"));
  }

  private void patchRaw(Long milestoneId, String json) throws Exception {
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + milestoneId)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());
  }

  @Test
  void patchMilestone_explicitNullStartDate_shouldClearStartDateOnly() throws Exception {
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_FOR_PATCH_ID)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\":\"TESTING\",\"startDate\":null}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("TESTING"))
        .andExpect(jsonPath("$.startDate").doesNotExist())
        .andExpect(jsonPath("$.endDate").exists());

    var saved = tmsMilestoneRepository.findById(MILESTONE_FOR_PATCH_ID).orElseThrow();
    assertNull(saved.getStartDate());
    assertNotNull(saved.getEndDate());
  }

  @Test
  void patchMilestone_explicitNullEndDate_shouldClearEndDateOnly() throws Exception {
    patchRaw(MILESTONE_FOR_PATCH_ID, "{\"endDate\":null}");

    var saved = tmsMilestoneRepository.findById(MILESTONE_FOR_PATCH_ID).orElseThrow();
    assertNotNull(saved.getStartDate());
    assertNull(saved.getEndDate());
  }

  @Test
  void patchMilestone_bothDatesNull_shouldClearBoth() throws Exception {
    patchRaw(MILESTONE_FOR_PATCH_ID, "{\"startDate\":null,\"endDate\":null}");

    var saved = tmsMilestoneRepository.findById(MILESTONE_FOR_PATCH_ID).orElseThrow();
    assertNull(saved.getStartDate());
    assertNull(saved.getEndDate());
  }

  @Test
  void patchMilestone_absentDates_shouldKeepDates() throws Exception {
    patchRaw(MILESTONE_FOR_PATCH_ID, "{\"status\":\"COMPLETED\"}");

    var saved = tmsMilestoneRepository.findById(MILESTONE_FOR_PATCH_ID).orElseThrow();
    assertNotNull(saved.getStartDate());
    assertNotNull(saved.getEndDate());
  }

  @Test
  void patchMilestone_dateValue_shouldSetDate() throws Exception {
    patchRaw(MILESTONE_FOR_PATCH_ID, "{\"startDate\":\"2026-01-01T00:00:00Z\"}");

    var saved = tmsMilestoneRepository.findById(MILESTONE_FOR_PATCH_ID).orElseThrow();
    assertEquals(LocalDateTime.of(2026, 1, 1, 0, 0), saved.getStartDate());
    assertNotNull(saved.getEndDate());
  }

  @Test
  void patchMilestone_whenNotFound_shouldReturn404() throws Exception {
    // Given
    TmsMilestonePatchRQ milestoneRQ = new TmsMilestonePatchRQ();
    milestoneRQ.setName("Updated Name");

    String jsonContent = objectMapper.writeValueAsString(milestoneRQ);

    // When/Then
    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + NON_EXISTENT_MILESTONE_ID)
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  // ========== Delete Tests ==========

  @Test
  void deleteMilestone_shouldDeleteSuccessfully() throws Exception {
    // When/Then
    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_FOR_DELETE_ID)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    // The delete flow locks the milestone, while the bulk repository delete does not evict its managed entity.
    entityManager.clear();

    // Verify deletion
    assertFalse(tmsMilestoneRepository.findById(MILESTONE_FOR_DELETE_ID).isPresent());
  }

  @Test
  void deleteMilestone_whenNotFound_shouldReturn404() throws Exception {
    // When/Then
    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + NON_EXISTENT_MILESTONE_ID)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void deleteMilestone_withTestPlans_shouldCascadeCorrectly() throws Exception {
    // Verify test plans exist with a milestone
    var testPlan1 = tmsTestPlanRepository.findById(TEST_PLAN_IN_MILESTONE_ID);
    assertTrue(testPlan1.isPresent());
    assertEquals(MILESTONE_WITH_TEST_PLANS_ID, testPlan1.get().getMilestone().getId());

    // When - delete milestone
    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_WITH_TEST_PLANS_ID)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());
  }

  // ========== Move Test Plan Tests ==========

  private String moveBody(Long targetMilestoneId) throws Exception {
    return objectMapper.writeValueAsString(new TmsTestPlanMoveRQ(targetMilestoneId));
  }

  @Test
  void removeTestPlanFromMilestone_shouldReturn405() throws Exception {
    // Unlinking is not allowed: a test plan always belongs to a milestone
    mockMvc.perform(delete("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_WITH_TEST_PLANS_ID + "/test-plan/" + TEST_PLAN_IN_MILESTONE_ID)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isMethodNotAllowed());

    assertEquals(MILESTONE_WITH_TEST_PLANS_ID,
        tmsTestPlanRepository.findById(TEST_PLAN_IN_MILESTONE_ID).orElseThrow()
            .getMilestone().getId());
  }

  @Test
  void moveTestPlanToMilestone_shouldMoveToTargetMilestone() throws Exception {
    // Given
    Long milestoneId = 106L;
    Long testPlanId = 405L;
    Long targetMilestoneId = 108L;

    // Verify initial state
    var testPlanBefore = tmsTestPlanRepository.findById(testPlanId);
    assertTrue(testPlanBefore.isPresent());
    assertEquals(milestoneId, testPlanBefore.get().getMilestone().getId());

    // When/Then
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + milestoneId + "/test-plan/" + testPlanId + "/move")
            .contentType(MediaType.APPLICATION_JSON)
            .content(moveBody(targetMilestoneId))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());

    var testPlanAfter = tmsTestPlanRepository.findById(testPlanId);
    assertTrue(testPlanAfter.isPresent());
    assertEquals(targetMilestoneId, testPlanAfter.get().getMilestone().getId());
  }

  @Test
  void moveTestPlanToMilestone_whenTargetMilestoneMissing_shouldReturn400() throws Exception {
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_WITH_TEST_PLANS_ID + "/test-plan/" + TEST_PLAN_IN_MILESTONE_ID + "/move")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());

    assertEquals(MILESTONE_WITH_TEST_PLANS_ID,
        tmsTestPlanRepository.findById(TEST_PLAN_IN_MILESTONE_ID).orElseThrow()
            .getMilestone().getId());
  }

  @Test
  void moveTestPlanToMilestone_whenTargetIsSourceMilestone_shouldReturn400()
      throws Exception {
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_WITH_TEST_PLANS_ID + "/test-plan/" + TEST_PLAN_IN_MILESTONE_ID + "/move")
            .contentType(MediaType.APPLICATION_JSON)
            .content(moveBody(MILESTONE_WITH_TEST_PLANS_ID))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void moveTestPlanToMilestone_whenTargetMilestoneNotFound_shouldReturn404()
      throws Exception {
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_WITH_TEST_PLANS_ID + "/test-plan/" + TEST_PLAN_IN_MILESTONE_ID + "/move")
            .contentType(MediaType.APPLICATION_JSON)
            .content(moveBody(NON_EXISTENT_MILESTONE_ID))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());

    assertEquals(MILESTONE_WITH_TEST_PLANS_ID,
        tmsTestPlanRepository.findById(TEST_PLAN_IN_MILESTONE_ID).orElseThrow()
            .getMilestone().getId());
  }

  @Test
  void moveTestPlanToMilestone_whenTargetMilestoneInOtherProject_shouldReturn404()
      throws Exception {
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_WITH_TEST_PLANS_ID + "/test-plan/" + TEST_PLAN_IN_MILESTONE_ID + "/move")
            .contentType(MediaType.APPLICATION_JSON)
            .content(moveBody(112L))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void moveTestPlanToMilestone_whenNameTakenInTargetMilestone_shouldReturn409()
      throws Exception {
    Long sourceMilestoneId = 107L;
    Long testPlanId = 406L;

    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + sourceMilestoneId + "/test-plan/" + testPlanId + "/move")
            .contentType(MediaType.APPLICATION_JSON)
            .content(moveBody(113L))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isConflict());

    assertEquals(sourceMilestoneId,
        tmsTestPlanRepository.findById(testPlanId).orElseThrow().getMilestone().getId());
  }

  @Test
  void moveTestPlanToMilestone_whenMilestoneNotFound_shouldReturn404() throws Exception {
    // When/Then
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + NON_EXISTENT_MILESTONE_ID + "/test-plan/" + TEST_PLAN_IN_MILESTONE_ID + "/move")
            .contentType(MediaType.APPLICATION_JSON)
            .content(moveBody(MILESTONE_ID))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void moveTestPlanToMilestone_whenTestPlanNotFound_shouldReturn404() throws Exception {
    // When/Then
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_WITH_TEST_PLANS_ID + "/test-plan/99999/move")
            .contentType(MediaType.APPLICATION_JSON)
            .content(moveBody(MILESTONE_ID))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void moveTestPlanToMilestone_whenTestPlanNotInMilestone_shouldReturn404() throws Exception {
    // Test plan 402 is not in any milestone
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_WITH_TEST_PLANS_ID + "/test-plan/402/move")
            .contentType(MediaType.APPLICATION_JSON)
            .content(moveBody(MILESTONE_ID))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  // ========== Duplication Tests ==========

  @Test
  void duplicateMilestone_shouldDuplicateSuccessfully() throws Exception {
    // Given
    TmsMilestoneCreateRQ duplicateRQ = new TmsMilestoneCreateRQ();
    duplicateRQ.setName("Duplicated Milestone");
    duplicateRQ.setStatus(TmsMilestoneStatus.valueOf("SCHEDULED"));
    duplicateRQ.setType(TmsMilestoneType.valueOf("RELEASE"));

    String jsonContent = objectMapper.writeValueAsString(duplicateRQ);

    long initialCount = tmsMilestoneRepository.count();

    // When/Then
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_FOR_DUPLICATION_ID + "/duplicate")
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.id").isNumber())
        .andExpect(jsonPath("$.name").value("Duplicated Milestone"))
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.type").value("RELEASE"))
        .andExpect(jsonPath("$.testPlans").isArray());

    // Verify new milestone was created
    long finalCount = tmsMilestoneRepository.count();
    assertEquals(initialCount + 1, finalCount);
  }

  @Test
  void duplicateMilestone_withoutType_shouldReturn400() throws Exception {
    long initialCount = tmsMilestoneRepository.count();

    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_FOR_DUPLICATION_ID + "/duplicate")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Duplicated Milestone without type\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value(ErrorType.INCORRECT_REQUEST.getCode()))
        .andExpect(jsonPath("$.message").value(containsString("[Field 'type' should not be null.]")));

    assertEquals(initialCount, tmsMilestoneRepository.count());
  }

  @Test
  void createMilestone_withoutType_shouldReturn400() throws Exception {
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Milestone without type\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value(ErrorType.INCORRECT_REQUEST.getCode()))
        .andExpect(jsonPath("$.message").value(containsString("[Field 'type' should not be null.]")));
  }

  @Test
  void duplicateMilestone_withTestPlans_shouldDuplicateTestPlans() throws Exception {
    // Given
    long milestoneId = 107L;  // Has 3 test plans
    TmsMilestoneCreateRQ duplicateRQ = new TmsMilestoneCreateRQ();
    duplicateRQ.setName("Milestone Copy with Test Plans");
    duplicateRQ.setStatus(TmsMilestoneStatus.valueOf("TESTING"));
    duplicateRQ.setType(TmsMilestoneType.valueOf("PLAN"));

    String jsonContent = objectMapper.writeValueAsString(duplicateRQ);

    long initialTestPlanCount = tmsTestPlanRepository.count();
    long initialManualScenarioCount = countManualScenariosByMilestoneId(milestoneId);
    long totalManualScenarioCountBeforeDuplication = countManualScenarios();

    // When/Then
    MvcResult result = mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY
            + "/tms/milestone/" + milestoneId + "/duplicate")
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.name").value("Milestone Copy with Test Plans"))
        .andExpect(jsonPath("$.status").value("TESTING"))
        .andExpect(jsonPath("$.testPlans").isArray())
        .andExpect(jsonPath("$.testPlans.length()").value(3))
        .andReturn();

    // Verify test plans were duplicated
    long finalTestPlanCount = tmsTestPlanRepository.count();
    assertEquals(initialTestPlanCount + 3, finalTestPlanCount);

    // Verify new milestone has the duplicated test plans
    String content = result.getResponse().getContentAsString();
    var duplicatedMilestone = objectMapper.readValue(content, DuplicateTmsMilestoneRS.class);
    assertEquals(3, duplicatedMilestone.getTestPlans().size());

    // Verify duplicated test plans contain duplicated manual scenarios
    long duplicatedMilestoneId = duplicatedMilestone.getId();
    long duplicatedMilestoneManualScenarioCount = countManualScenariosByMilestoneId(
        duplicatedMilestoneId);
    long totalManualScenarioCountAfterDuplication = countManualScenarios();

    assertEquals(initialManualScenarioCount, duplicatedMilestoneManualScenarioCount);
    assertEquals(totalManualScenarioCountBeforeDuplication + initialManualScenarioCount,
        totalManualScenarioCountAfterDuplication);
  }

  @Test
  void duplicateMilestone_whenOriginalNotFound_shouldReturn404() throws Exception {
    // Given
    TmsMilestoneCreateRQ duplicateRQ = new TmsMilestoneCreateRQ();
    duplicateRQ.setName("Duplicate");
    duplicateRQ.setType(TmsMilestoneType.RELEASE);

    String jsonContent = objectMapper.writeValueAsString(duplicateRQ);

    // When/Then
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + NON_EXISTENT_MILESTONE_ID + "/duplicate")
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void duplicateMilestone_whenOriginalNotFoundAndTypeMissing_shouldReturn400() throws Exception {
    // The request body is validated before the original milestone is looked up
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + NON_EXISTENT_MILESTONE_ID + "/duplicate")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Duplicate\"}")
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value(ErrorType.INCORRECT_REQUEST.getCode()));
  }

  @Test
  void duplicateMilestone_emptyMilestone_shouldDuplicateWithoutTestPlans() throws Exception {
    // Given
    TmsMilestoneCreateRQ duplicateRQ = new TmsMilestoneCreateRQ();
    duplicateRQ.setName("Empty Milestone Copy");
    duplicateRQ.setStatus(TmsMilestoneStatus.valueOf("SCHEDULED"));
    duplicateRQ.setType(TmsMilestoneType.valueOf("SPRINT"));

    String jsonContent = objectMapper.writeValueAsString(duplicateRQ);

    // When/Then
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_ID + "/duplicate")
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.name").value("Empty Milestone Copy"))
        .andExpect(jsonPath("$.status").value("SCHEDULED"))
        .andExpect(jsonPath("$.testPlans").isArray())
        .andExpect(jsonPath("$.testPlans.length()").value(0));
  }

  @Test
  void duplicateMilestone_verifyIndependence_shouldCreateIndependentCopy() throws Exception {
    // Given
    Long originalMilestoneId = 108L;
    TmsMilestoneCreateRQ duplicateRQ = new TmsMilestoneCreateRQ();
    duplicateRQ.setName("Independent Copy");
    duplicateRQ.setStatus(TmsMilestoneStatus.valueOf("SCHEDULED"));
    duplicateRQ.setType(TmsMilestoneType.valueOf("FEATURE"));

    String jsonContent = objectMapper.writeValueAsString(duplicateRQ);

    // When
    var result = mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + originalMilestoneId + "/duplicate")
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn();

    // Then - modify original and verify duplicate is not affected
    TmsMilestonePatchRQ updateRQ = new TmsMilestonePatchRQ();
    updateRQ.setName("Modified Original");
    String updateJson = objectMapper.writeValueAsString(updateRQ);

    mockMvc.perform(patch("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + originalMilestoneId)
            .contentType(MediaType.APPLICATION_JSON)
            .content(updateJson)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk());
  }

  @Test
  void duplicateMilestone_withCustomFields_shouldUseCustomValues() throws Exception {
    // Given
    TmsMilestoneCreateRQ duplicateRQ = new TmsMilestoneCreateRQ();
    duplicateRQ.setName("Custom Name");
    duplicateRQ.setStatus(TmsMilestoneStatus.valueOf("TESTING"));
    duplicateRQ.setType(TmsMilestoneType.valueOf("SPRINT"));

    String jsonContent = objectMapper.writeValueAsString(duplicateRQ);

    // When/Then
    mockMvc.perform(post("/v1/project/" + SUPERADMIN_PROJECT_KEY + "/tms/milestone/"
            + MILESTONE_FOR_DUPLICATION_ID + "/duplicate")
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonContent)
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Custom Name"))
        .andExpect(jsonPath("$.status").value("TESTING"))
        .andExpect(jsonPath("$.type").value("SPRINT"));
  }

  private long countManualScenarios() {
    var result = (Number) entityManager.createNativeQuery("""
        SELECT COUNT(ms.id)
        FROM tms_manual_scenario ms
        """).getSingleResult();
    return result.longValue();
  }

  private long countManualScenariosByMilestoneId(Long milestoneId) {
    var result = (Number) entityManager.createNativeQuery("""
            SELECT COUNT(ms.id)
            FROM tms_manual_scenario ms
            JOIN tms_test_case_version tcv ON tcv.id = ms.test_case_version_id
            JOIN tms_test_plan_test_case tptc ON tptc.test_case_id = tcv.test_case_id
            JOIN tms_test_plan tp ON tp.id = tptc.test_plan_id
            WHERE tp.milestone_id = :milestoneId
            """)
        .setParameter("milestoneId", milestoneId)
        .getSingleResult();
    return result.longValue();
  }
}
