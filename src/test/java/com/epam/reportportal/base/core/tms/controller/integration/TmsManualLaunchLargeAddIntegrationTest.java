package com.epam.reportportal.base.core.tms.controller.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchAddTestCasesToLaunchRQ;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies that bulk inserts reuse suites across partitions. Folder layout (case ids in request order):
 * <pre>
 * ROOT [910001-910600] [911501-911600]
 * +-- CHILD [910601-910900]
 * |   +-- GRANDCHILD [910901-911200]   (the partition boundary falls after 911000)
 * +-- SECOND_CHILD [911201-911500]     (created under ROOT from the first partition)
 * </pre>
 */
@Sql("/db/tms/tms-manual-launch/tms-manual-launch-fill.sql")
class TmsManualLaunchLargeAddIntegrationTest extends BaseMvcTest {

  private static final String LAUNCH_URL = "/v1/project/superadmin_personal/launch/manual";
  private static final long ROOT = 91001L;
  private static final long CHILD = 91002L;
  private static final long GRANDCHILD = 91003L;
  private static final long SECOND_CHILD = 91004L;
  private static final long FIRST_TEST_CASE_ID = 910001L;
  private static final long LAST_TEST_CASE_ID = 911600L;
  private static final int TEST_CASES = 1600;
  private static final long LAUNCH_WITHOUT_EXECUTIONS = 201L;

  private final JsonMapper mapper = JsonMapper.builder().build();

  @PersistenceContext
  private EntityManager entityManager;

  @BeforeEach
  void seed() {
    insertFolder(ROOT, null);
    insertFolder(CHILD, ROOT);
    insertFolder(GRANDCHILD, CHILD);
    insertFolder(SECOND_CHILD, ROOT);
    insertTestCases(ROOT, 910001L, 910600L);
    insertTestCases(CHILD, 910601L, 910900L);
    insertTestCases(GRANDCHILD, 910901L, 911200L);
    insertTestCases(SECOND_CHILD, 911201L, 911500L);
    insertTestCases(ROOT, 911501L, 911600L);
  }

  @Test
  void addFolderOverSeveralPartitionsWritesEveryItemAndExecution() throws Exception {
    var request = BatchAddTestCasesToLaunchRQ.builder().folderIds(List.of(ROOT)).build();

    mockMvc.perform(post(LAUNCH_URL + "/" + LAUNCH_WITHOUT_EXECUTIONS + "/test-case/batch")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(request))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.successCount").value(TEST_CASES))
        .andExpect(jsonPath("$.failureCount").value(0));

    assertLaunchContent(LAUNCH_WITHOUT_EXECUTIONS);
  }

  @Test
  void createLaunchFromFolderOverSeveralPartitionsPersistsLaunchAndContent() throws Exception {
    var request = CreateTmsManualLaunchRQ.builder()
        .name("Large launch")
        .folderIds(List.of(ROOT))
        .build();

    var result = mockMvc.perform(post(LAUNCH_URL)
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(request))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.executionStatistic.total").value(TEST_CASES))
        .andReturn();
    var launch = mapper.readValue(result.getResponse().getContentAsString(), TmsManualLaunchRS.class);
    assertLaunchContent(launch.getId());
    assertEquals(launch.getDisplayId(), entityManager.createNativeQuery(
            "SELECT display_id FROM launch WHERE id = :id AND display_id IS NOT NULL")
        .setParameter("id", launch.getId()).getSingleResult());
  }

  @Test
  void mixedScenariosKeepStepIdsTagsSnapshotsAndPaths() throws Exception {
    var request = BatchAddTestCasesToLaunchRQ.builder().testCaseIds(List.of(4L, 9L)).build();
    mockMvc.perform(post(LAUNCH_URL + "/" + LAUNCH_WITHOUT_EXECUTIONS + "/test-case/batch")
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(request))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.successCount").value(2));

    assertEquals(Map.of(4L, 1L, 9L, 3L), countByFolder("""
        SELECT e.test_case_id, count(*)
        FROM tms_test_case_execution e
        JOIN test_item parent ON parent.item_id = e.test_item_id
        JOIN test_item_results pr ON pr.result_id = parent.item_id
        JOIN item_attribute a ON a.item_id = parent.item_id AND a.key = 'tag' AND a.value = 'test4'
        JOIN tms_step_execution se ON se.test_case_execution_id = e.id AND se.launch_id = e.launch_id
        JOIN test_item step ON step.item_id = se.test_item_id AND step.parent_id = parent.item_id
        JOIN test_item_results sr ON sr.result_id = step.item_id
        WHERE e.launch_id = 201 AND e.test_case_snapshot->>'name' = e.name
          AND e.test_case_snapshot->>'displayId' = e.display_id
          AND parent.has_stats AND NOT step.has_stats AND parent.test_case_hash = step.test_case_hash
          AND pr.status = 'TO_RUN' AND sr.status = 'INFO'
          AND step.path = parent.path || text2ltree(CAST(step.item_id AS text))
          AND ((e.test_case_id = 4 AND se.tms_step_id IS NULL AND step.name = 'Execute test case 4 functionality')
            OR (e.test_case_id = 9 AND se.tms_step_id IN (1, 2, 3)))
        GROUP BY e.test_case_id
        """));
  }

  @ParameterizedTest
  @CsvSource({"16800, 0", "50000, 0", "16800, 5", "50000, 5"})
  @EnabledIfEnvironmentVariable(named = "TMS_LARGE_LAUNCH_TEST", matches = "true")
  void createFromHundredsOfFolders(int count, int stepsPerCase) throws Exception {
    entityManager.createNativeQuery("""
        INSERT INTO tms_test_folder (id, name, parent_id, project_id)
        SELECT g, 'Branch ' || g, 91001, 1 FROM generate_series(92001, 92500) g
        """).executeUpdate();
    insertTestCases(ROOT, LAST_TEST_CASE_ID + 1, FIRST_TEST_CASE_ID + count - 1);
    entityManager.createNativeQuery("""
        UPDATE tms_test_case SET test_folder_id = 92001 + mod(id, 500) WHERE id BETWEEN 911601 AND :lastId
        """).setParameter("lastId", FIRST_TEST_CASE_ID + count - 1).executeUpdate();
    if (stepsPerCase > 0) {
      entityManager.createNativeQuery("""
          INSERT INTO tms_manual_scenario (id, test_case_version_id, type)
          SELECT id, id, 'STEPS' FROM tms_test_case_version WHERE id BETWEEN 910001 AND :lastId
          """).setParameter("lastId", FIRST_TEST_CASE_ID + count - 1).executeUpdate();
      entityManager.createNativeQuery("""
          INSERT INTO tms_steps_manual_scenario (manual_scenario_id)
          SELECT id FROM tms_manual_scenario WHERE id BETWEEN 910001 AND :lastId
          """).setParameter("lastId", FIRST_TEST_CASE_ID + count - 1).executeUpdate();
      entityManager.createNativeQuery("""
          INSERT INTO tms_step (steps_manual_scenario_id, instructions, expected_result, number)
          SELECT id, 'Instruction ' || n, 'Result ' || n, n
          FROM tms_manual_scenario CROSS JOIN generate_series(1, :steps) n WHERE id BETWEEN 910001 AND :lastId
          """).setParameter("steps", stepsPerCase).setParameter("lastId", FIRST_TEST_CASE_ID + count - 1)
          .executeUpdate();
    }

    var request = CreateTmsManualLaunchRQ.builder().name("Scale test").folderIds(List.of(ROOT)).build();
    var start = System.nanoTime();
    var result = mockMvc.perform(post(LAUNCH_URL)
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(request))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.executionStatistic.total").value(count))
        .andReturn();
    var elapsed = (System.nanoTime() - start) / 1_000_000;
    System.out.printf("Manual launch: %d cases, %d steps per case, 504 folders, %d ms (MockMvc)%n",
        count, stepsPerCase, elapsed);
    var launchId = mapper.readValue(result.getResponse().getContentAsString(), TmsManualLaunchRS.class).getId();
    assertEquals(Map.of(504L, (long) count), countByFolder("""
        SELECT count(DISTINCT ti.parent_id), count(DISTINCT e.test_case_id)
        FROM tms_test_case_execution e JOIN test_item ti ON ti.item_id = e.test_item_id
        WHERE e.launch_id = %d
        """.formatted(launchId)));
    assertEquals((long) count * stepsPerCase, entityManager.createNativeQuery(
            "SELECT count(*) FROM tms_step_execution WHERE launch_id = :id")
        .setParameter("id", launchId).getSingleResult());
  }

  @Test
  void patchLaunchWithIdsOverSeveralPartitionsPersistsChangedFieldsAndContent() throws Exception {
    var request = TmsManualLaunchRQ.builder()
        .name("Patched large launch")
        .testCaseIds(LongStream.rangeClosed(FIRST_TEST_CASE_ID, LAST_TEST_CASE_ID).boxed().toList())
        .build();

    mockMvc.perform(patch(LAUNCH_URL + "/" + LAUNCH_WITHOUT_EXECUTIONS)
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(request))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Patched large launch"));

    assertLaunchContent(LAUNCH_WITHOUT_EXECUTIONS);
  }

  private void assertLaunchContent(long launchId) {
    // The test transaction is never committed: write what the request left pending (as its commit
    // would) before reading the rows with SQL.
    entityManager.flush();
    entityManager.clear();

    // exactly one SUITE item per folder: the clear must not make the request create a second one
    assertEquals(Map.of(ROOT, 1L, CHILD, 1L, GRANDCHILD, 1L, SECOND_CHILD, 1L),
        countByFolder("SELECT tft.test_folder_id, COUNT(*) FROM tms_test_folder_test_item tft "
            + "WHERE tft.launch_id = " + launchId + " AND tft.test_folder_id BETWEEN " + ROOT
            + " AND " + SECOND_CHILD + " GROUP BY tft.test_folder_id"));

    // every test case has one TEST item, placed under the SUITE item of its own folder
    assertEquals(Map.of(ROOT, 700L, CHILD, 300L, GRANDCHILD, 300L, SECOND_CHILD, 300L),
        countByFolder("SELECT tft.test_folder_id, COUNT(*) FROM tms_test_case_execution e "
            + "JOIN test_item ti ON ti.item_id = e.test_item_id "
            + "JOIN tms_test_folder_test_item tft ON tft.test_item_id = ti.parent_id "
            + "WHERE e.launch_id = " + launchId + " AND e.test_case_id BETWEEN "
            + FIRST_TEST_CASE_ID + " AND " + LAST_TEST_CASE_ID + " GROUP BY tft.test_folder_id"));
  }

  private Map<Long, Long> countByFolder(String sql) {
    List<?> rows = entityManager.createNativeQuery(sql).getResultList();
    return rows.stream().map(row -> (Object[]) row).collect(Collectors.toMap(
        row -> ((Number) row[0]).longValue(), row -> ((Number) row[1]).longValue()));
  }

  private void insertFolder(long folderId, Long parentId) {
    entityManager.createNativeQuery("INSERT INTO tms_test_folder (id, name, parent_id, project_id) "
            + "VALUES (:id, :name, NULLIF(:parentId, 0), 1)")
        .setParameter("id", folderId)
        .setParameter("name", "Large folder " + folderId)
        .setParameter("parentId", parentId != null ? parentId : 0L)
        .executeUpdate();
  }

  /**
   * Inserts test cases with a default version; the version id is the test case id.
   */
  private void insertTestCases(long folderId, long fromId, long toId) {
    var series = " FROM generate_series(CAST(:fromId AS BIGINT), CAST(:toId AS BIGINT)) g";
    entityManager.createNativeQuery(
            "INSERT INTO tms_test_case (id, name, test_folder_id, priority, project_id, display_id) "
                + "SELECT g, 'Large case ' || g, :folderId, 'MEDIUM', 1, 'LG-' || g" + series)
        .setParameter("folderId", folderId)
        .setParameter("fromId", fromId)
        .setParameter("toId", toId)
        .executeUpdate();
    entityManager.createNativeQuery(
            "INSERT INTO tms_test_case_version (id, test_case_id, name, is_default, is_draft) "
                + "SELECT g, g, 'Default Version', true, false" + series)
        .setParameter("fromId", fromId)
        .setParameter("toId", toId)
        .executeUpdate();
  }
}
