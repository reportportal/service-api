package com.epam.reportportal.base.core.tms.controller.integration;

import static org.assertj.core.api.Assertions.assertThat;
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
import com.epam.reportportal.base.reporting.ItemAttributesRQ;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adds more than one partition (1000) of test cases to a manual launch in one request, so the
 * persistence context is flushed and cleared in the middle of the request, and checks every row
 * the request writes. Folder layout (test case ids in brackets, added in id order):
 * <pre>
 * ROOT [910001-910600] [911501-911600]
 * +-- CHILD [910601-910900]
 * |   +-- GRANDCHILD [910901-911200]   (the partition boundary falls after 911000)
 * +-- SECOND_CHILD [911201-911500]     (created after the clear, under ROOT created before it)
 * </pre>
 * Every test case has a STEPS scenario with two steps.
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
  private static final int STEPS_PER_TEST_CASE = 2;
  private static final long LAUNCH_WITHOUT_EXECUTIONS = 201L;

  private final JsonMapper mapper = JsonMapper.builder().build();

  @PersistenceContext
  private EntityManager entityManager;

  private ScheduledExecutorService stackSampler;

  /** CI diagnostics: where the test thread is, every 2 minutes once the test passes 1 minute. */
  @BeforeEach
  void sampleStacks() {
    var testThread = Thread.currentThread();
    stackSampler = Executors.newSingleThreadScheduledExecutor();
    stackSampler.scheduleAtFixedRate(() -> {
      var dump = new StringBuilder("DIAG STACK of ").append(testThread.getName()).append('\n');
      for (var frame : testThread.getStackTrace()) {
        dump.append("DIAG   at ").append(frame).append('\n');
      }
      System.out.print(dump);
    }, Long.getLong("diag.stackDelaySeconds", 60), 120, TimeUnit.SECONDS);
  }

  @AfterEach
  void stopSampling() {
    stackSampler.shutdownNow();
  }

  @BeforeEach
  void seed() {
    // CI diagnostics: log the plan of every statement slower than the threshold to the server log
    var threshold = System.getProperty("diag.explainMillis", "200");
    entityManager.createNativeQuery("LOAD 'auto_explain'").executeUpdate();
    entityManager.createNativeQuery("SET auto_explain.log_min_duration = " + threshold)
        .executeUpdate();
    entityManager.createNativeQuery("SET auto_explain.log_nested_statements = on").executeUpdate();
    System.out.println("DIAG auto_explain on, threshold " + threshold + " ms");
    insertFolder(ROOT, null);
    insertFolder(CHILD, ROOT);
    insertFolder(GRANDCHILD, CHILD);
    insertFolder(SECOND_CHILD, ROOT);
    insertTestCases(ROOT, 910001L, 910600L);
    insertTestCases(CHILD, 910601L, 910900L);
    insertTestCases(GRANDCHILD, 910901L, 911200L);
    insertTestCases(SECOND_CHILD, 911201L, 911500L);
    insertTestCases(ROOT, 911501L, 911600L);
    analyzeTables("after seed");
  }

  /** CI diagnostics: tables this class fills or reads, analyzed so plans see their real size. */
  private static final List<String> DIAG_TABLES = List.of("tms_test_folder", "tms_test_case",
      "tms_test_case_version", "tms_manual_scenario", "tms_steps_manual_scenario", "tms_step",
      "tms_step_attachment", "tms_attachment", "tms_test_case_attribute", "launch", "test_item",
      "tms_test_folder_test_item", "tms_test_case_execution", "tms_step_execution");

  private void analyzeTables(String when) {
    if (Boolean.parseBoolean(System.getProperty("diag.analyze", "true"))) {
      entityManager.flush();
      entityManager.createNativeQuery("ANALYZE " + String.join(", ", DIAG_TABLES))
          .executeUpdate();
    }
    @SuppressWarnings("unchecked")
    List<Object[]> stats = entityManager.createNativeQuery(
        "SELECT relname, reltuples, relpages FROM pg_class WHERE relname IN ("
            + DIAG_TABLES.stream().map(name -> "'" + name + "'").collect(Collectors.joining(", "))
            + ") ORDER BY relname").getResultList();
    stats.forEach(row -> System.out.println("DIAG STATS " + when + " " + Arrays.toString(row)));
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
        .description("Created from a large folder")
        .folderIds(List.of(ROOT))
        .attributes(List.of(new ItemAttributesRQ("team", "qa")))
        .build();

    var result = mockMvc.perform(post(LAUNCH_URL)
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(request))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Large launch"))
        .andExpect(jsonPath("$.executionStatistic.total").value(TEST_CASES))
        .andReturn();
    var launchId = mapper.readValue(result.getResponse().getContentAsString(),
        TmsManualLaunchRS.class).getId();

    flushAndClear();
    var launch = queryRow("SELECT name, description, launch_type, status FROM launch WHERE id = "
        + launchId);
    assertEquals(List.of("Large launch", "Created from a large folder", "MANUAL", "IN_PROGRESS"),
        launch.stream().map(String::valueOf).toList());
    assertEquals(List.of("team:qa"), queryStrings("SELECT key || ':' || value FROM launch_attribute "
        + "WHERE launch_id = " + launchId + " AND NOT system"));
    assertLaunchContent(launchId);
  }

  @Test
  void patchLaunchWithIdsOverSeveralPartitionsPersistsChangedFieldsAndContent() throws Exception {
    var request = TmsManualLaunchRQ.builder()
        .name("Patched large launch")
        .description("Patched with many test cases")
        .attributes(List.of(new ItemAttributesRQ("build", "42")))
        .testCaseIds(LongStream.rangeClosed(FIRST_TEST_CASE_ID, LAST_TEST_CASE_ID).boxed().toList())
        .build();

    mockMvc.perform(patch(LAUNCH_URL + "/" + LAUNCH_WITHOUT_EXECUTIONS)
            .contentType(APPLICATION_JSON)
            .content(mapper.writeValueAsString(request))
            .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Patched large launch"));

    flushAndClear();
    var launch = queryRow("SELECT name, description FROM launch WHERE id = "
        + LAUNCH_WITHOUT_EXECUTIONS);
    assertEquals(List.of("Patched large launch", "Patched with many test cases"),
        launch.stream().map(String::valueOf).toList());
    assertEquals(List.of("build:42"), queryStrings("SELECT key || ':' || value FROM launch_attribute "
        + "WHERE launch_id = " + LAUNCH_WITHOUT_EXECUTIONS + " AND NOT system"));
    assertLaunchContent(LAUNCH_WITHOUT_EXECUTIONS);
  }

  private void assertLaunchContent(long launchId) {
    flushAndClear();
    analyzeTables("before asserts");
    var range = " BETWEEN " + FIRST_TEST_CASE_ID + " AND " + LAST_TEST_CASE_ID;

    // one execution with its own TEST item per test case
    assertEquals(List.of((long) TEST_CASES, (long) TEST_CASES, (long) TEST_CASES), queryRow(
        "SELECT COUNT(*), COUNT(DISTINCT e.test_case_id), COUNT(DISTINCT e.test_item_id) "
            + "FROM tms_test_case_execution e WHERE e.launch_id = " + launchId
            + " AND e.test_case_id" + range).stream().map(v -> ((Number) v).longValue()).toList());

    // exactly one SUITE item per folder (none duplicated by the clear), all with children
    var suiteByFolder = querySuites(launchId);
    assertThat(suiteByFolder.keySet()).containsExactlyInAnyOrder(ROOT, CHILD, GRANDCHILD,
        SECOND_CHILD);
    assertEquals(4L, count("SELECT COUNT(*) FROM tms_test_folder_test_item WHERE launch_id = "
        + launchId + " AND test_folder_id IN (" + ROOT + "," + CHILD + "," + GRANDCHILD + ","
        + SECOND_CHILD + ")"));
    var root = suiteByFolder.get(ROOT);
    var child = suiteByFolder.get(CHILD);
    var grandchild = suiteByFolder.get(GRANDCHILD);
    assertEquals(List.of("SUITE", "true", "null", String.valueOf(root)), suiteRow(root));
    assertEquals(List.of("SUITE", "true", String.valueOf(root), root + "." + child),
        suiteRow(child));
    assertEquals(List.of("SUITE", "true", String.valueOf(child),
        root + "." + child + "." + grandchild), suiteRow(grandchild));
    var secondChild = suiteByFolder.get(SECOND_CHILD);
    assertEquals(List.of("SUITE", "true", String.valueOf(root), root + "." + secondChild),
        suiteRow(secondChild));

    // every TEST item sits under the SUITE item of its test case's folder, with the right path
    assertEquals(0L, count("SELECT COUNT(*) FROM tms_test_case_execution e "
        + "JOIN test_item ti ON ti.item_id = e.test_item_id "
        + "JOIN tms_test_case tc ON tc.id = e.test_case_id "
        + "JOIN tms_test_folder_test_item tft ON tft.test_item_id = ti.parent_id "
        + "WHERE e.launch_id = " + launchId + " AND e.test_case_id" + range
        + " AND (tft.test_folder_id <> tc.test_folder_id OR NOT ti.has_stats "
        + "OR ti.launch_id <> e.launch_id "
        + "OR CAST(ti.path AS text) <> CAST((SELECT p.path FROM test_item p "
        + "WHERE p.item_id = ti.parent_id) AS text) || '.' || ti.item_id)"));
    assertEquals((long) TEST_CASES, count("SELECT COUNT(*) FROM tms_test_case_execution e "
        + "JOIN test_item ti ON ti.item_id = e.test_item_id "
        + "JOIN tms_test_folder_test_item tft ON tft.test_item_id = ti.parent_id "
        + "WHERE e.launch_id = " + launchId + " AND e.test_case_id" + range));
    assertEquals(Map.of(ROOT, 700L, CHILD, 300L, GRANDCHILD, 300L, SECOND_CHILD, 300L),
        suiteByFolder.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
            entry -> count("SELECT COUNT(*) FROM test_item WHERE type = 'STEP' AND has_stats "
                + "AND parent_id = "
                + entry.getValue()))));

    // two nested steps per TEST item, each with a step execution linked to its tms_step
    var nestedSteps = "SELECT s.item_id FROM test_item s JOIN tms_test_case_execution e "
        + "ON e.test_item_id = s.parent_id WHERE e.launch_id = " + launchId
        + " AND e.test_case_id" + range + " AND NOT s.has_stats AND s.launch_id = " + launchId;
    assertEquals((long) TEST_CASES * STEPS_PER_TEST_CASE,
        count("SELECT COUNT(*) FROM (" + nestedSteps + ") steps"));
    assertEquals(List.of((long) TEST_CASES * STEPS_PER_TEST_CASE,
            (long) TEST_CASES * STEPS_PER_TEST_CASE, (long) TEST_CASES * STEPS_PER_TEST_CASE),
        queryRow("SELECT COUNT(*), COUNT(DISTINCT se.test_item_id), COUNT(DISTINCT se.tms_step_id) "
            + "FROM tms_step_execution se JOIN tms_test_case_execution e "
            + "ON e.id = se.test_case_execution_id JOIN tms_step st ON st.id = se.tms_step_id "
            + "WHERE se.launch_id = " + launchId + " AND e.test_case_id" + range
            + " AND st.steps_manual_scenario_id = e.test_case_id"
            + " AND se.test_item_id IN (" + nestedSteps + ")")
            .stream().map(v -> ((Number) v).longValue()).toList());
    // every item of the request has a result row
    assertEquals(0L, count("SELECT COUNT(*) FROM test_item ti LEFT JOIN test_item_results r "
        + "ON r.result_id = ti.item_id WHERE ti.launch_id = " + launchId
        + " AND r.result_id IS NULL"));
  }

  /**
   * The test transaction is never committed: write what the request left pending (as its commit
   * would) before reading the rows with SQL.
   */
  private void flushAndClear() {
    entityManager.flush();
    entityManager.clear();
  }

  private Map<Long, Long> querySuites(long launchId) {
    List<?> rows = entityManager.createNativeQuery("SELECT tft.test_folder_id, ti.item_id "
            + "FROM tms_test_folder_test_item tft JOIN test_item ti ON ti.item_id = tft.test_item_id "
            + "WHERE tft.launch_id = " + launchId + " AND tft.test_folder_id BETWEEN " + ROOT
            + " AND " + SECOND_CHILD)
        .getResultList();
    return rows.stream().map(row -> (Object[]) row).collect(Collectors.toMap(
        row -> ((Number) row[0]).longValue(), row -> ((Number) row[1]).longValue()));
  }

  private List<String> suiteRow(long itemId) {
    return queryRow("SELECT type, has_children, parent_id, CAST(path AS text) FROM test_item "
        + "WHERE item_id = " + itemId).stream().map(String::valueOf).toList();
  }

  private List<Object> queryRow(String sql) {
    var row = entityManager.createNativeQuery(sql).getSingleResult();
    // Arrays.asList: values may be null (parent_id of the root SUITE item)
    return row instanceof Object[] values ? Arrays.asList(values) : Arrays.asList(row);
  }

  private List<String> queryStrings(String sql) {
    List<?> rows = entityManager.createNativeQuery(sql).getResultList();
    return rows.stream().map(String::valueOf).toList();
  }

  private long count(String sql) {
    return ((Number) entityManager.createNativeQuery(sql).getSingleResult()).longValue();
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
   * Inserts test cases with a default version and a STEPS scenario of two steps; the version,
   * scenario and steps scenario ids are the test case id, the step ids are 10 * id + 1 and + 2.
   */
  private void insertTestCases(long folderId, long fromId, long toId) {
    var series = " FROM generate_series(CAST(:fromId AS BIGINT), CAST(:toId AS BIGINT)) g";
    for (var sql : List.of(
        "INSERT INTO tms_test_case (id, name, test_folder_id, priority, project_id, display_id) "
            + "SELECT g, 'Large case ' || g, :folderId, 'MEDIUM', 1, 'LG-' || g" + series,
        "INSERT INTO tms_test_case_version (id, test_case_id, name, is_default, is_draft) "
            + "SELECT g, g, 'Default Version', true, false" + series,
        "INSERT INTO tms_manual_scenario (id, test_case_version_id, type, execution_estimation_time) "
            + "SELECT g, g, 'STEPS', 60" + series,
        "INSERT INTO tms_steps_manual_scenario (manual_scenario_id) SELECT g" + series,
        "INSERT INTO tms_step (id, steps_manual_scenario_id, instructions, expected_result, number) "
            + "SELECT g * 10 + n, g, 'Step ' || n, 'Result ' || n, n" + series
            + " CROSS JOIN generate_series(1, 2) n")) {
      var query = entityManager.createNativeQuery(sql)
          .setParameter("fromId", fromId)
          .setParameter("toId", toId);
      if (sql.contains(":folderId")) {
        query.setParameter("folderId", folderId);
      }
      query.executeUpdate();
    }
  }
}
