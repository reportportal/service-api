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
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adds more than one partition (1000) of test cases to a manual launch in one request, so the persistence context is
 * flushed and cleared in the middle of the request, and checks that the clear neither duplicates a SUITE item nor
 * detaches a TEST item from its folder's SUITE. Folder layout (test case ids in brackets, added in id order):
 * <pre>
 * ROOT [910001-910600] [911501-911600]
 * +-- CHILD [910601-910900]
 * |   +-- GRANDCHILD [910901-911200]   (the partition boundary falls after 911000)
 * +-- SECOND_CHILD [911201-911500]     (created after the clear, under ROOT created before it)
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
    var launchId = mapper.readValue(result.getResponse().getContentAsString(),
        TmsManualLaunchRS.class).getId();

    assertLaunchContent(launchId);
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
