/*
 * Copyright 2026 EPAM Systems
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.reportportal.base.core.tms.controller.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRQ;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanTestCaseRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlan;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/**
 * Creating a test plan with its test cases in one operation (Add to Test Plan, "Create new test
 * plan").
 */
@Sql("/db/tms/tms-test-plan/tms-test-plan-fill.sql")
class TmsTestPlanCreateWithTestCasesIntegrationTest extends BaseMvcTest {

  private static final String CREATE_URL = "/v1/project/superadmin_personal/tms/test-plan";
  private static final long MILESTONE_ID = 400L;
  private static final long ROOT_FOLDER_ID = 95001L;
  private static final long CHILD_FOLDER_ID = 95002L;
  private static final long EMPTY_FOLDER_ID = 95003L;
  private static final long FOREIGN_FOLDER_ID = 95004L;
  private static final long FOREIGN_MILESTONE_ID = 95005L;
  private static final long UNKNOWN_ID = 99999L;

  private final JsonMapper objectMapper = JsonMapper.builder().build();

  @PersistenceContext
  private EntityManager entityManager;
  @Autowired
  private TmsTestPlanRepository testPlanRepository;
  @Autowired
  private TmsTestPlanTestCaseRepository tmsTestPlanTestCaseRepository;

  @Test
  void createTestPlanWithTestCasesAndFolderIntegrationTest() throws Exception {
    // root folder: 950001, 950002; its child: 950003
    seedFolder(1L, ROOT_FOLDER_ID, null, 950001L, 2);
    seedFolder(1L, CHILD_FOLDER_ID, ROOT_FOLDER_ID, 950003L, 1);
    // 10 is repeated and 950001 is also in the folder: each test case is added once
    var request = request("Created with test cases", List.of(10L, 11L, 10L, 950001L),
        List.of(ROOT_FOLDER_ID));

    create(request)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Created with test cases"))
        .andExpect(jsonPath("$.milestoneId").value(MILESTONE_ID))
        .andExpect(jsonPath("$.executionStatistic.total").value(5))
        .andExpect(jsonPath("$.addTestCasesStatistic.successCount").value(5))
        .andExpect(jsonPath("$.addTestCasesStatistic.failureCount").value(0));

    var testPlan = findTestPlan(request.getName()).orElseThrow();
    assertEquals(MILESTONE_ID, testPlan.getMilestone().getId());
    assertEquals(Set.of(10L, 11L, 950001L, 950002L, 950003L),
        new HashSet<>(tmsTestPlanTestCaseRepository.findTestCaseIdsByTestPlanId(testPlan.getId())));
  }

  @Test
  void createTestPlanWithoutTestCasesKeepsResponseIntegrationTest() throws Exception {
    create(request("Created without test cases", null, null))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").exists())
        .andExpect(jsonPath("$.addTestCasesStatistic").doesNotExist());

    assertTrue(findTestPlan("Created without test cases").isPresent());
  }

  @Test
  void createTestPlanWithTestCasesCreatesNothingWhenOnePartFailsIntegrationTest()
      throws Exception {
    seedFolder(1L, EMPTY_FOLDER_ID, null, 0L, 0);
    seedFolder(2L, FOREIGN_FOLDER_ID, null, 950101L, 1);
    var unknownMilestone = request("Unknown milestone", List.of(10L), null);
    unknownMilestone.setMilestoneId(UNKNOWN_ID);
    var failures = List.of(
        new Failure(request("Unknown test case", List.of(10L, UNKNOWN_ID), null),
            HttpStatus.NOT_FOUND),
        new Failure(request("Unknown folder", List.of(10L), List.of(UNKNOWN_ID)),
            HttpStatus.NOT_FOUND),
        new Failure(request("Foreign folder", null, List.of(FOREIGN_FOLDER_ID)),
            HttpStatus.NOT_FOUND),
        new Failure(request("Empty folder", null, List.of(EMPTY_FOLDER_ID)),
            HttpStatus.BAD_REQUEST),
        new Failure(unknownMilestone, HttpStatus.NOT_FOUND));

    for (var failure : failures) {
      create(failure.request()).andExpect(status().is(failure.status().value()));
      assertTrue(findTestPlan(failure.request().getName()).isEmpty(),
          failure.request().getName());
    }
  }

  @Test
  void createTestPlanWithoutMilestoneReturnsBadRequestAndCreatesNothingIntegrationTest()
      throws Exception {
    var withoutMilestone = request("Without milestone", List.of(10L), null);
    withoutMilestone.setMilestoneId(null);

    create(withoutMilestone).andExpect(status().isBadRequest());

    assertTrue(findTestPlan("Without milestone").isEmpty());
  }

  @Test
  void createTestPlanWithMilestoneOfAnotherProjectReturnsNotFoundIntegrationTest()
      throws Exception {
    entityManager.createNativeQuery("INSERT INTO tms_milestone (id, name, status, start_date, "
            + "end_date, type, project_id, display_id) VALUES (" + FOREIGN_MILESTONE_ID
            + ", 'Foreign milestone', 'SCHEDULED', '2026-01-01 00:00:00', "
            + "'2026-01-31 00:00:00', 'RELEASE', 2, 'M-" + FOREIGN_MILESTONE_ID + "')")
        .executeUpdate();
    var foreignMilestone = request("Foreign milestone", null, null);
    foreignMilestone.setMilestoneId(FOREIGN_MILESTONE_ID);

    create(foreignMilestone).andExpect(status().isNotFound());

    assertTrue(findTestPlan("Foreign milestone").isEmpty());
  }

  private record Failure(CreateTmsTestPlanRQ request, HttpStatus status) {

  }

  private ResultActions create(CreateTmsTestPlanRQ request) throws Exception {
    return mockMvc.perform(post(CREATE_URL)
        .contentType(MediaType.APPLICATION_JSON)
        .content(objectMapper.writeValueAsString(request))
        .with(token(oAuthHelper.getSuperadminToken())));
  }

  private static CreateTmsTestPlanRQ request(String name, List<Long> testCaseIds,
      List<Long> folderIds) {
    var request = new CreateTmsTestPlanRQ();
    request.setName(name);
    request.setMilestoneId(MILESTONE_ID);
    request.setTestCaseIds(testCaseIds);
    request.setFolderIds(folderIds);
    return request;
  }

  private Optional<TmsTestPlan> findTestPlan(String name) {
    return testPlanRepository.findAll().stream()
        .filter(testPlan -> name.equals(testPlan.getName()))
        .findFirst();
  }

  private void seedFolder(long projectId, long folderId, Long parentId, long firstTestCaseId,
      int testCases) {
    entityManager.createNativeQuery("INSERT INTO tms_test_folder (id, name, parent_id, project_id) "
            + "VALUES (:id, :name, NULLIF(:parentId, 0), :projectId)")
        .setParameter("id", folderId)
        .setParameter("name", "Folder " + folderId)
        .setParameter("parentId", parentId == null ? 0L : parentId)
        .setParameter("projectId", projectId)
        .executeUpdate();
    entityManager.createNativeQuery("INSERT INTO tms_test_case "
            + "(id, name, test_folder_id, priority, project_id, display_id) "
            + "SELECT g, 'Folder case ' || g, :folderId, 'MEDIUM', :projectId, 'CP-' || g "
            + "FROM generate_series(CAST(:fromId AS BIGINT), CAST(:toId AS BIGINT)) g")
        .setParameter("folderId", folderId)
        .setParameter("projectId", projectId)
        .setParameter("fromId", firstTestCaseId)
        .setParameter("toId", firstTestCaseId + testCases - 1)
        .executeUpdate();
  }
}
