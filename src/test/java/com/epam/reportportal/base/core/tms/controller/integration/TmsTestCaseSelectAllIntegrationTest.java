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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.GetAttributesByTestCaseIdsRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchAddTestCasesToLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchAddTestCasesToPlanRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCaseExecutionsRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDuplicateTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCaseAttributesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchRemoveTestCasesFromPlanRQ;
import com.epam.reportportal.base.core.tms.dto.batch.TmsBatchSelectionRQ;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/**
 * "Select all" in the batch actions of the Test Case Library. The selection sends the filter
 * parameters of the list; every action must apply to exactly the test cases the list shows with
 * these parameters, on every page, without the excluded ones. Folder layout:
 * <pre>
 * ROOT    [920001-920008 "Select all login"] [920009-920010 "Other case"]
 * +-- CHILD [920011-920014 "Select all login"]
 * OTHER   [920015-920016 "Select all login"]
 * </pre>
 * The list of ROOT with its subfolders searched by "Select all login" has 12 test cases, on 3
 * pages of 5; one of them is excluded. The tag "select-all-seed" is on 920001-920008 and 920011,
 * and 920008 has the priority LOW: the list of ROOT itself (as the library sends it) with this
 * tag and the priorities MEDIUM and HIGH has 7 test cases.
 */
@Sql("/db/tms/tms-manual-launch/tms-manual-launch-fill.sql")
class TmsTestCaseSelectAllIntegrationTest extends BaseMvcTest {

  private static final String PROJECT_URL = "/v1/project/superadmin_personal";
  private static final long MILESTONE_ID = 920001L;
  private static final String TEST_CASE_URL = PROJECT_URL + "/tms/test-case";
  private static final long ROOT = 92001L;
  private static final long CHILD = 92002L;
  private static final long OTHER = 92003L;
  private static final long EXCLUDED_ID = 920003L;
  private static final long TEST_PLAN_ID = 1L;
  private static final long LAUNCH_WITHOUT_EXECUTIONS = 201L;
  private static final Map<String, List<String>> LIST_FILTER = Map.of(
      "filter.eq.testFolderIdWithSubfolders", List.of(String.valueOf(ROOT)),
      "filter.cnt.name", List.of("Select all login"));
  private static final String SEEDED = " BETWEEN 920001 AND 920016";
  private static final String EXECUTIONS_OF_LAUNCH =
      "SELECT COUNT(*) FROM tms_test_case_execution WHERE launch_id = ";
  // The parameters the Test Plan page sends for a folder
  private static final Map<String, List<String>> PLAN_FILTER =
      Map.of("filter.eq.testFolderId", List.of(String.valueOf(ROOT)));
  // The parameters the executions of a launch send for a search
  private static final Map<String, List<String>> EXECUTION_FILTER =
      Map.of("filter.cnt.name", List.of("Select all login"));
  // The parameters the Test Case Library sends for a folder, a priority and a tag
  private static final Map<String, List<String>> LIBRARY_FILTER = Map.of(
      "filter.eq.testFolderId", List.of(String.valueOf(ROOT)),
      "filter.in.priority", List.of("MEDIUM,HIGH"),
      "filter.has.attributeKey", List.of("select-all-seed"));

  private final JsonMapper mapper = JsonMapper.builder().build();

  @PersistenceContext
  private EntityManager entityManager;

  @BeforeEach
  void seed() {
    insertFolder(ROOT, null);
    insertFolder(CHILD, ROOT);
    insertFolder(OTHER, null);
    insertTestCases(ROOT, 920001L, 920008L, "Select all login");
    insertTestCases(ROOT, 920009L, 920010L, "Other case");
    insertTestCases(CHILD, 920011L, 920014L, "Select all login");
    insertTestCases(OTHER, 920015L, 920016L, "Select all login");
    entityManager.createNativeQuery("INSERT INTO tms_attribute (id, key, value, project_id) "
        + "VALUES (92001, 'select-all-seed', NULL, 1)").executeUpdate();
    entityManager.createNativeQuery("INSERT INTO tms_test_case_attribute (test_case_id, "
        + "attribute_id) SELECT g, 92001 FROM generate_series(920001, 920008) g "
        + "UNION SELECT 920011, 92001").executeUpdate();
    entityManager.createNativeQuery("UPDATE tms_test_case SET priority = 'LOW' WHERE id = 920008")
        .executeUpdate();
  }

  private static TmsBatchSelectionRQ selectAll() {
    return selectAll(LIST_FILTER);
  }

  private static TmsBatchSelectionRQ selectAll(Map<String, List<String>> filter) {
    return TmsBatchSelectionRQ.builder()
        .selectAll(true)
        .filter(filter)
        .excludedIds(List.of(EXCLUDED_ID))
        .build();
  }

  private long expectedCount() throws Exception {
    return expectedCount(LIST_FILTER, 12L, 3);
  }

  private long expectedCount(Map<String, List<String>> filter, long total, int pages)
      throws Exception {
    return expectedCount(TEST_CASE_URL, filter, total, pages);
  }

  /**
   * The items a batch action must change: the total of the list request with the same
   * parameters, checked on its first page, without the excluded item.
   */
  private long expectedCount(String listUrl, Map<String, List<String>> filter, long total,
      int pages) throws Exception {
    var request = get(listUrl).param("limit", "5");
    filter.forEach((name, values) -> request.param(name, values.toArray(String[]::new)));
    mockMvc.perform(request.with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.totalPages").value(pages))
        .andExpect(jsonPath("$.page.totalElements").value(total));
    return total - 1;
  }

  private ResultActions perform(MockHttpServletRequestBuilder request, Object body)
      throws Exception {
    return mockMvc.perform(request.contentType(APPLICATION_JSON)
        .content(mapper.writeValueAsString(body))
        .with(token(oAuthHelper.getSuperadminToken())));
  }

  static Stream<Arguments> listFilters() {
    return Stream.of(
        Arguments.of("subfolders and search", LIST_FILTER, 12L, 3,
            List.of(EXCLUDED_ID, 920009L, 920010L, 920015L, 920016L)),
        Arguments.of("folder, priority and tag of the library", LIBRARY_FILTER, 7L, 2,
            List.of(EXCLUDED_ID, 920008L, 920009L, 920010L, 920011L, 920012L, 920013L, 920014L,
                920015L, 920016L)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("listFilters")
  void deleteWithSelectionShouldDeleteTheListWithoutTheExcludedTestCase(String name,
      Map<String, List<String>> filter, long total, int pages, List<Long> survivingIds)
      throws Exception {
    var expected = expectedCount(filter, total, pages);

    perform(delete(TEST_CASE_URL + "/batch"),
        BatchDeleteTestCasesRQ.builder().selection(selectAll(filter)).build())
        .andExpect(status().isNoContent());

    flushAndClear();
    // Exactly the test cases outside the list and the excluded one are left
    assertEquals(16L - expected, survivingIds.size());
    assertEquals(survivingIds, ids("SELECT id FROM tms_test_case WHERE id" + SEEDED
        + " ORDER BY id"));
  }

  @Test
  void patchWithSelectionShouldChangeThePriorityOfTheList() throws Exception {
    var expected = expectedCount();

    perform(patch(TEST_CASE_URL + "/batch"),
        BatchPatchTestCasesRQ.builder().selection(selectAll()).priority("HIGH").build())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.testCaseIds.length()").value(expected));

    flushAndClear();
    assertEquals(expected, count("SELECT COUNT(*) FROM tms_test_case WHERE priority = 'HIGH' "
        + "AND id" + SEEDED));
  }

  @Test
  void patchTagsWithSelectionShouldTagTheListAndReturnItsTags() throws Exception {
    var expected = expectedCount();

    perform(patch(TEST_CASE_URL + "/attributes/batch"), BatchPatchTestCaseAttributesRQ.builder()
        .selection(selectAll())
        .attributeKeysToAdd(Set.of("select-all-tag"))
        .build())
        .andExpect(status().isOk());

    flushAndClear();
    assertEquals(expected, count("SELECT COUNT(*) FROM tms_test_case_attribute tca "
        + "JOIN tms_attribute a ON a.id = tca.attribute_id WHERE a.key = 'select-all-tag' "
        + "AND tca.test_case_id" + SEEDED));
    perform(post(TEST_CASE_URL + "/attribute"),
        GetAttributesByTestCaseIdsRQ.builder().selection(selectAll()).build())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].key").value("select-all-tag"));
  }

  @Test
  void duplicateWithSelectionShouldCopyTheList() throws Exception {
    var expected = expectedCount();

    perform(post(TEST_CASE_URL + "/batch/duplicate"), BatchDuplicateTestCasesRQ.builder()
        .selection(selectAll())
        .testFolderId(OTHER)
        .build())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.testCases.length()").value(expected));
  }

  @Test
  void addToTestPlanWithSelectionShouldAddTheList() throws Exception {
    var expected = expectedCount();

    perform(post(PROJECT_URL + "/tms/test-plan/" + TEST_PLAN_ID + "/test-case/batch"),
        BatchAddTestCasesToPlanRQ.builder().selection(selectAll()).build())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.successCount").value(expected));

    flushAndClear();
    assertEquals(expected, count("SELECT COUNT(*) FROM tms_test_plan_test_case "
        + "WHERE test_plan_id = " + TEST_PLAN_ID + " AND test_case_id" + SEEDED));
  }

  @Test
  void createTestPlanWithSelectionShouldAddTheList() throws Exception {
    var expected = expectedCount();
    var request = createTestPlanRequest("Select all plan");
    request.setSelection(selectAll());

    var body = perform(post(PROJECT_URL + "/tms/test-plan"), request)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.addTestCasesStatistic.successCount").value(expected))
        .andExpect(jsonPath("$.addTestCasesStatistic.failureCount").value(0))
        .andReturn().getResponse().getContentAsString();

    flushAndClear();
    var testPlanId = mapper.readTree(body).get("id").asLong();
    assertEquals(List.of(920001L, 920002L, 920004L, 920005L, 920006L, 920007L, 920008L, 920011L,
            920012L, 920013L, 920014L),
        ids("SELECT test_case_id FROM tms_test_plan_test_case WHERE test_plan_id = "
            + testPlanId + " ORDER BY test_case_id"));
  }

  static Stream<Arguments> invalidCreateTestPlanSelections() {
    return Stream.of(
        Arguments.of("nothing matches", null, TmsBatchSelectionRQ.builder().selectAll(true)
            .filter(Map.of("filter.cnt.name", List.of("No such test case"))).build()),
        Arguments.of("IDs and a selection", List.of(920001L), selectAll()),
        Arguments.of("selectAll false", null,
            TmsBatchSelectionRQ.builder().filter(LIST_FILTER).build()));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidCreateTestPlanSelections")
  void createTestPlanWithInvalidSelectionShouldReturnBadRequestAndCreateNothing(String name,
      List<Long> testCaseIds, TmsBatchSelectionRQ selection) throws Exception {
    var request = createTestPlanRequest("Invalid select all plan " + name);
    request.setTestCaseIds(testCaseIds);
    request.setSelection(selection);

    perform(post(PROJECT_URL + "/tms/test-plan"), request).andExpect(status().isBadRequest());

    flushAndClear();
    assertThat(count("SELECT COUNT(*) FROM tms_test_plan WHERE name = '"
        + request.getName() + "'")).as(name).isZero();
  }

  private static CreateTmsTestPlanRQ createTestPlanRequest(String name) {
    var request = new CreateTmsTestPlanRQ();
    request.setName(name);
    request.setMilestoneId(MILESTONE_ID);
    return request;
  }

  @Test
  void addToLaunchWithSelectionShouldAddTheList() throws Exception {
    var expected = expectedCount();

    perform(post(PROJECT_URL + "/launch/manual/" + LAUNCH_WITHOUT_EXECUTIONS + "/test-case/batch"),
        BatchAddTestCasesToLaunchRQ.builder().selection(selectAll()).build())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.successCount").value(expected));

    flushAndClear();
    assertEquals(expected, count("SELECT COUNT(*) FROM tms_test_case_execution WHERE launch_id = "
        + LAUNCH_WITHOUT_EXECUTIONS + " AND test_case_id" + SEEDED));
  }

  @Test
  void createLaunchWithSelectionShouldAddTheListAndNotTheWholePlan() throws Exception {
    var expected = expectedCount();

    var body = perform(post(PROJECT_URL + "/launch/manual"), CreateTmsManualLaunchRQ.builder()
        .name("Select all launch")
        .selection(selectAll())
        .build())
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();

    flushAndClear();
    var launchId = mapper.readTree(body).get("id").asLong();
    assertEquals(expected, count("SELECT COUNT(*) FROM tms_test_case_execution WHERE launch_id = "
        + launchId));
  }

  /**
   * Puts the seeded test cases into the test plan, so the list of the plan for ROOT (as the Test
   * Plan page sends it) has the 10 test cases of ROOT itself, on 2 pages of 5.
   */
  private long expectedTestPlanCount() throws Exception {
    entityManager.createNativeQuery("INSERT INTO tms_test_plan_test_case (test_plan_id, "
            + "test_case_id) SELECT " + TEST_PLAN_ID + ", g FROM generate_series(920001, 920016) g")
        .executeUpdate();
    return expectedCount(PROJECT_URL + "/tms/test-plan/" + TEST_PLAN_ID + "/test-case",
        PLAN_FILTER, 10L, 2);
  }

  private static TmsBatchSelectionRQ selectAllOfTestPlan(boolean uncoveredOnly) {
    var selection = selectAll(PLAN_FILTER);
    selection.setTestPlanId(TEST_PLAN_ID);
    selection.setUncoveredOnly(uncoveredOnly);
    return selection;
  }

  @Test
  void removeFromTestPlanWithSelectionShouldRemoveTheListOfThePlan() throws Exception {
    var expected = expectedTestPlanCount();

    perform(delete(PROJECT_URL + "/tms/test-plan/" + TEST_PLAN_ID + "/test-case/batch"),
        BatchRemoveTestCasesFromPlanRQ.builder().selection(selectAll(PLAN_FILTER)).build())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.successCount").value(expected));

    flushAndClear();
    assertEquals(16L - expected, count("SELECT COUNT(*) FROM tms_test_plan_test_case "
        + "WHERE test_plan_id = " + TEST_PLAN_ID + " AND test_case_id" + SEEDED));
  }

  @Test
  void addToLaunchFromTestPlanWithUncoveredOnlyShouldSkipCoveredTestCases() throws Exception {
    var expected = expectedTestPlanCount();
    var firstLaunchId = createLaunchOfTestPlan(selectAllOfTestPlan(false));
    assertEquals(expected, count(EXECUTIONS_OF_LAUNCH + firstLaunchId));
    // Two test cases pass in the launch of the plan: they are covered now
    entityManager.createNativeQuery("UPDATE test_item_results SET status = 'PASSED' "
        + "WHERE result_id IN (SELECT test_item_id FROM tms_test_case_execution "
        + "WHERE launch_id = " + firstLaunchId + " AND test_case_id IN (920001, 920002))")
        .executeUpdate();

    var secondLaunchId = createLaunchOfTestPlan(selectAllOfTestPlan(true));

    assertEquals(expected - 2, count(EXECUTIONS_OF_LAUNCH + secondLaunchId));
  }

  private long createLaunchOfTestPlan(TmsBatchSelectionRQ selection) throws Exception {
    var testPlan = new TmsManualLaunchTestPlanRQ();
    testPlan.setId(TEST_PLAN_ID);
    var body = perform(post(PROJECT_URL + "/launch/manual"), CreateTmsManualLaunchRQ.builder()
        .name("Select all plan launch")
        .testPlan(testPlan)
        .selection(selection)
        .build())
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    flushAndClear();
    return mapper.readTree(body).get("id").asLong();
  }

  @Test
  void deleteExecutionsWithSelectionShouldDeleteTheListOfTheLaunch() throws Exception {
    var launchUrl = PROJECT_URL + "/launch/manual/" + LAUNCH_WITHOUT_EXECUTIONS;
    perform(post(launchUrl + "/test-case/batch"),
        BatchAddTestCasesToLaunchRQ.builder().selection(selectAll()).build())
        .andExpect(status().isOk());
    flushAndClear();
    var expected = expectedCount(launchUrl + "/test-case/execution", EXECUTION_FILTER, 11L, 3);
    var excludedExecutionId = count("SELECT id FROM tms_test_case_execution WHERE launch_id = "
        + LAUNCH_WITHOUT_EXECUTIONS + " AND test_case_id = 920001");
    var selection = selectAll(EXECUTION_FILTER);
    selection.setExcludedIds(List.of(excludedExecutionId));

    perform(delete(launchUrl + "/test-case/execution"),
        BatchDeleteTestCaseExecutionsRQ.builder().selection(selection).build())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.successCount").value(expected));

    flushAndClear();
    assertEquals(excludedExecutionId, count("SELECT id FROM tms_test_case_execution "
        + "WHERE launch_id = " + LAUNCH_WITHOUT_EXECUTIONS + " AND test_case_id" + SEEDED));
  }

  static Stream<Arguments> invalidSelections() {
    var selection = selectAll();
    return Stream.of(
        Arguments.of("nothing matches", BatchDeleteTestCasesRQ.builder()
            .selection(TmsBatchSelectionRQ.builder().selectAll(true)
                .filter(Map.of("filter.cnt.name", List.of("No such test case"))).build())
            .build()),
        Arguments.of("not a filter parameter", BatchDeleteTestCasesRQ.builder()
            .selection(TmsBatchSelectionRQ.builder().selectAll(true)
                .filter(Map.of("testFolderId", List.of(String.valueOf(ROOT)))).build())
            .build()),
        Arguments.of("filter without a value", BatchDeleteTestCasesRQ.builder()
            .selection(TmsBatchSelectionRQ.builder().selectAll(true)
                .filter(Map.of("filter.eq.testFolderId", List.of())).build())
            .build()),
        Arguments.of("unknown criteria", BatchDeleteTestCasesRQ.builder()
            .selection(TmsBatchSelectionRQ.builder().selectAll(true)
                .filter(Map.of("filter.eq.noSuchCriteria", List.of("1"))).build())
            .build()),
        Arguments.of("IDs and a selection", BatchDeleteTestCasesRQ.builder()
            .testCaseIds(List.of(920001L))
            .selection(selection)
            .build()),
        Arguments.of("selectAll false", BatchDeleteTestCasesRQ.builder()
            .selection(TmsBatchSelectionRQ.builder().filter(LIST_FILTER).build())
            .build()));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidSelections")
  void deleteWithInvalidSelectionShouldReturnBadRequestAndDeleteNothing(String name,
      BatchDeleteTestCasesRQ request) throws Exception {
    perform(delete(TEST_CASE_URL + "/batch"), request).andExpect(status().isBadRequest());

    flushAndClear();
    assertThat(count("SELECT COUNT(*) FROM tms_test_case WHERE id" + SEEDED)).as(name)
        .isEqualTo(16L);
  }

  /**
   * The test transaction is never committed: write what the request left pending (as its commit
   * would) before reading the rows with SQL.
   */
  private void flushAndClear() {
    entityManager.flush();
    entityManager.clear();
  }

  private long count(String sql) {
    return ((Number) entityManager.createNativeQuery(sql).getSingleResult()).longValue();
  }

  private List<Long> ids(String sql) {
    List<?> rows = entityManager.createNativeQuery(sql).getResultList();
    return rows.stream().map(row -> ((Number) row).longValue()).toList();
  }

  private void insertFolder(long folderId, Long parentId) {
    entityManager.createNativeQuery("INSERT INTO tms_test_folder (id, name, parent_id, project_id) "
            + "VALUES (:id, :name, NULLIF(:parentId, 0), 1)")
        .setParameter("id", folderId)
        .setParameter("name", "Select all folder " + folderId)
        .setParameter("parentId", parentId != null ? parentId : 0L)
        .executeUpdate();
  }

  /**
   * Inserts test cases with a default version; the version id is the test case id.
   */
  private void insertTestCases(long folderId, long fromId, long toId, String name) {
    var series = " FROM generate_series(CAST(:fromId AS BIGINT), CAST(:toId AS BIGINT)) g";
    entityManager.createNativeQuery("INSERT INTO tms_test_case (id, name, test_folder_id, "
            + "priority, project_id, display_id) SELECT g, :name || ' ' || g, :folderId, "
            + "'MEDIUM', 1, 'SA-' || g" + series)
        .setParameter("name", name)
        .setParameter("folderId", folderId)
        .setParameter("fromId", fromId)
        .setParameter("toId", toId)
        .executeUpdate();
    entityManager.createNativeQuery("INSERT INTO tms_test_case_version (id, test_case_id, name, "
            + "is_default, is_draft) SELECT g, g, 'Default Version', true, false" + series)
        .setParameter("fromId", fromId)
        .setParameter("toId", toId)
        .executeUpdate();
  }
}
