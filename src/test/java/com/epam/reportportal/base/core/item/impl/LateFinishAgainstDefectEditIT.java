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

package com.epam.reportportal.base.core.item.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.epam.reportportal.base.ws.BaseMvcTest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A late finish of a finished step at the same time as a change of its defect: a bulk edit of the defect type and a
 * link of a ticket, each for the step and its siblings in one request. The finish reads the step before it waits for
 * the lock of the launch and reads it again under the lock; the edit takes the lock first and reads after it. So the
 * one that gets the lock second works on what the first has committed, and <b>the race ends as the same two requests
 * sent one after the other</b>: the last writer decides the status and the defect type, the counters are a recount
 * of the rows, nothing deadlocks.
 * <p>
 * All requests go through MockMvc, with open-in-view as in production. There is no test-managed transaction; the
 * data is inserted with SQL, committed, and removed afterwards.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class LateFinishAgainstDefectEditIT extends BaseMvcTest {

  private static final long LAUNCH_ID = 9_500_001L;
  private static final long FIRST_ITEM_ID = 95_000_000L;
  private static final long LAST_ITEM_ID = 95_999_999L;
  private static final String LAUNCH_NAME = "late finish against defect edit";
  private static final String LAUNCH_UUID = "lfd-launch";
  private static final String DEADLOCK_DETECTED = "40P01";

  private static final String FAILED = "FAILED";
  private static final String PASSED = "PASSED";
  private static final String TO_INVESTIGATE = "ti001";
  private static final String PRODUCT_BUG = "pb001";
  private static final String AUTOMATION_BUG = "ab001";
  private static final String TICKET = "LFD-1";

  /**
   * One row per finished leaf, counted item (its ancestors and itself) and field name. Takes the first and the last
   * id.
   */
  private static final String EXPECTED_COUNTERS = """
      WITH leaf AS (
        SELECT ti.item_id, ti.path, ti.launch_id, lower(CAST(tir.status AS varchar)) AS status,
               lower(CAST(ig.issue_group AS varchar)) AS issue_group, lower(it.locator) AS locator
        FROM test_item ti
        JOIN test_item_results tir ON tir.result_id = ti.item_id
        LEFT JOIN issue i ON i.issue_id = ti.item_id
        LEFT JOIN issue_type it ON it.id = i.issue_type
        LEFT JOIN issue_group ig ON ig.issue_group_id = it.issue_group_id
        WHERE ti.item_id BETWEEN ? AND ? AND ti.launch_id IS NOT NULL AND NOT ti.has_children
          AND tir.status <> 'IN_PROGRESS'
      ), counted AS (
        SELECT path, launch_id, 'statistics$executions$total' AS name FROM leaf
        UNION ALL
        SELECT path, launch_id, 'statistics$executions$' || status FROM leaf
        UNION ALL
        SELECT path, launch_id, 'statistics$defects$' || issue_group || '$total' FROM leaf WHERE locator IS NOT NULL
        UNION ALL
        SELECT path, launch_id, 'statistics$defects$' || issue_group || '$' || locator FROM leaf
        WHERE locator IS NOT NULL
      ), expected_item AS (
        SELECT a.item_id, c.name, count(*) AS counter
        FROM counted c JOIN test_item a ON a.launch_id = c.launch_id AND c.path <@ a.path
        GROUP BY a.item_id, c.name
      ), expected_launch AS (
        SELECT launch_id, name, count(*) AS counter FROM counted GROUP BY launch_id, name
      )
      """;

  /**
   * The late finish of the step.
   */
  enum Finish {
    AS_PASSED(PASSED, null), AS_FAILED(FAILED, null), AS_FAILED_WITH_AUTOMATION_BUG(FAILED, AUTOMATION_BUG);

    private final String status;
    private final String issueType;

    Finish(String status, String issueType) {
      this.status = status;
      this.issueType = issueType;
    }
  }

  /**
   * The change of the defect, for the step and its sibling in one request.
   */
  enum Change {
    EDIT_TO_PRODUCT_BUG, LINK_TICKET
  }

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private DataSource dataSource;

  private final List<Object[]> itemRows = new ArrayList<>();
  private final List<Object[]> resultRows = new ArrayList<>();
  private final Map<Long, String> paths = new HashMap<>();
  private final List<Connection> helpers = new ArrayList<>();
  private long nextItemId = FIRST_ITEM_ID;
  private ExecutorService background;

  @BeforeEach
  void prepare() throws Exception {
    removeTestData();
    background = Executors.newCachedThreadPool();
    newLaunch();
  }

  @AfterEach
  void removeTestData() throws Exception {
    for (Connection helper : helpers) {
      helper.rollback();
      helper.close();
    }
    helpers.clear();
    if (background != null) {
      background.shutdownNow();
      background.awaitTermination(1, TimeUnit.MINUTES);
    }
    removeLaunch();
  }

  private void removeLaunch() {
    jdbc.update("DELETE FROM launch WHERE id = ?", LAUNCH_ID);
    jdbc.update("DELETE FROM test_item_deleted WHERE item_id BETWEEN ? AND ?", FIRST_ITEM_ID, LAST_ITEM_ID);
    jdbc.update("DELETE FROM ticket WHERE ticket_id LIKE 'LFD-%'");
    jdbc.update("DELETE FROM launch_number WHERE launch_name = ?", LAUNCH_NAME);
  }

  /**
   * Replaces the launch of the test with an empty one. The item ids go on, so two launches of one test share none.
   */
  private void newLaunch() {
    removeLaunch();
    itemRows.clear();
    resultRows.clear();
    paths.clear();
    jdbc.update("INSERT INTO launch (id, uuid, project_id, user_id, name, start_time, last_modified, mode, status)"
        + " VALUES (?, ?, 1, 1, ?, now(), now(), 'DEFAULT', 'IN_PROGRESS')", LAUNCH_ID, LAUNCH_UUID, LAUNCH_NAME);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // fixed order
  // ---------------------------------------------------------------------------------------------------------------

  static Stream<Arguments> pairs() {
    Stream.Builder<Arguments> cases = Stream.builder();
    for (Finish finish : Finish.values()) {
      for (Change change : Change.values()) {
        cases.add(Arguments.of(finish, change, true));
        cases.add(Arguments.of(finish, change, false));
      }
    }
    return cases.build();
  }

  /**
   * Both requests wait for the lock of the launch and get it in a known order. Everything they leave, their answers
   * included, is what the same two requests leave when the second is sent after the first has returned. That
   * covers the rules of the serial order: a late PASSED removes the defect; a late FAILED without an issue sets
   * "To Investigate" again; an edit of a step that has just become PASSED is refused as a whole.
   */
  @ParameterizedTest(name = "{0} and {1}, finish first = {2}")
  @MethodSource("pairs")
  void raceEndsAsTheTwoRequestsSentOneAfterTheOther(Finish finish, Change change, boolean finishFirst)
      throws Exception {
    Map<String, Object> raced = finishAndChange(finish, change, finishFirst, true);
    Map<String, Object> serial = finishAndChange(finish, change, finishFirst, false);

    assertThat(raced).isEqualTo(serial);
    assertThat(raced).containsEntry("finish answer", 200)
        .containsEntry("counters that differ from a recount", List.of());
    assertThat((Integer) raced.get("change answer")).isLessThan(500);
    if (finishFirst && change == Change.EDIT_TO_PRODUCT_BUG && finish != Finish.AS_PASSED) {
      // the edit is the last writer
      assertThat(raced).containsEntry("step issue", PRODUCT_BUG).containsEntry("change answer", 200);
    }
    if (!finishFirst) {
      // the finish is the last writer
      assertThat(raced).containsEntry("step status", finish.status).containsEntry("step issue",
          PASSED.equals(finish.status) ? "none" : finish.issueType != null ? finish.issueType : TO_INVESTIGATE);
    }
  }

  private Map<String, Object> finishAndChange(Finish finish, Change change, boolean finishFirst, boolean raced)
      throws Exception {
    newLaunch();
    long suite = addSuite();
    long step = addFailedStep(suite);
    long sibling = addFailedStep(suite);
    insertItems();
    Supplier<Integer> finishRequest = () -> finish(step, finish).getStatus();
    Supplier<Integer> changeRequest = () -> change(change, step, sibling).getStatus();
    Supplier<Integer> first = finishFirst ? finishRequest : changeRequest;
    Supplier<Integer> second = finishFirst ? changeRequest : finishRequest;

    int firstAnswer;
    int secondAnswer;
    if (raced) {
      // the lock of the launch is given in the order it was asked for
      Connection holder = lockLaunch();
      Future<Integer> firstDone = background.submit(first::get);
      awaitWaitingForTheLaunch(1);
      Future<Integer> secondDone = background.submit(second::get);
      awaitWaitingForTheLaunch(2);
      holder.commit();
      firstAnswer = firstDone.get(1, TimeUnit.MINUTES);
      secondAnswer = secondDone.get(1, TimeUnit.MINUTES);
    } else {
      firstAnswer = first.get();
      secondAnswer = second.get();
    }

    Map<String, Object> state = new LinkedHashMap<>();
    state.put("finish answer", finishFirst ? firstAnswer : secondAnswer);
    state.put("change answer", finishFirst ? secondAnswer : firstAnswer);
    state.put("step status", statusOf(step));
    state.put("step issue", issueTypeOf(step));
    state.put("step tickets", ticketsOf(step));
    state.put("sibling status", statusOf(sibling));
    state.put("sibling issue", issueTypeOf(sibling));
    state.put("sibling tickets", ticketsOf(sibling));
    state.put("launch counters", launchCounters());
    state.put("counters that differ from a recount", countersThatDifferFromLeaves());
    return state;
  }

  // ---------------------------------------------------------------------------------------------------------------
  // random order
  // ---------------------------------------------------------------------------------------------------------------

  /**
   * Every finished step of a suite gets a late finish while bulk edits and links go over the same steps, each
   * request with the steps in another order. No request fails with a server error (a deadlock would be one), a
   * finish always succeeds, a passed step has no defect and every counter is a recount of the rows.
   */
  @Test
  void lateFinishesWhileTheSameStepsAreEditedAndLinked() throws Exception {
    for (int round = 0; round < 4; round++) {
      newLaunch();
      long suite = addSuite();
      List<Long> steps = new ArrayList<>();
      for (int i = 0; i < 36; i++) {
        steps.add(addFailedStep(suite));
      }
      insertItems();
      Random random = new Random(round);
      Queue<String> wrongAnswers = new ConcurrentLinkedQueue<>();
      List<Runnable> tasks = new ArrayList<>();
      for (int i = 0; i < steps.size(); i++) {
        long step = steps.get(i);
        Finish finish = Finish.values()[i % Finish.values().length];
        tasks.add(() -> {
          MockHttpServletResponse response = finish(step, finish);
          if (response.getStatus() != 200) {
            wrongAnswers.add("finish of " + step + ": " + describe(response));
          }
        });
      }
      for (int i = 0; i < 12; i++) {
        List<Long> shuffled = new ArrayList<>(steps);
        Collections.shuffle(shuffled, random);
        Long[] ids = shuffled.subList(0, 12).toArray(new Long[0]);
        Change change = Change.values()[i % Change.values().length];
        tasks.add(() -> {
          MockHttpServletResponse response = change(change, ids);
          // refused as a whole when one of the steps has become PASSED meanwhile: the rule of the serial order
          if (response.getStatus() >= 500) {
            wrongAnswers.add(change + ": " + describe(response));
          }
        });
      }
      Collections.shuffle(tasks, random);

      assertThat(runInParallel(tasks)).as("round %s", round).isEmpty();

      assertThat(wrongAnswers).as("round %s", round).isEmpty();
      assertThat(passedStepsWithAnIssue()).as("round %s: passed steps with an issue", round).isEmpty();
      assertThat(jdbc.queryForObject("SELECT count(*) FROM test_item_results WHERE result_id = ANY(?)"
          + " AND status NOT IN ('PASSED', 'FAILED')", Integer.class, (Object) steps.toArray(new Long[0]))).isZero();
      assertThat(countersThatDifferFromLeaves()).as("round %s", round).isEmpty();
    }
  }

  private List<Long> passedStepsWithAnIssue() {
    return jdbc.queryForList("SELECT tir.result_id FROM test_item_results tir JOIN issue i"
        + " ON i.issue_id = tir.result_id WHERE tir.result_id BETWEEN ? AND ? AND tir.status = 'PASSED'", Long.class,
        FIRST_ITEM_ID, LAST_ITEM_ID);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // requests
  // ---------------------------------------------------------------------------------------------------------------

  private MockHttpServletResponse finish(long itemId, Finish finish) {
    String issue = finish.issueType == null ? "" : ",\"issue\":{\"issueType\":\"" + finish.issueType + "\"}";
    return send(SUPERADMIN_PROJECT_BASE_URL + "/item/" + uuid(itemId),
        "{\"launchUuid\":\"" + LAUNCH_UUID + "\",\"status\":\"" + finish.status + "\",\"endTime\":\""
            + Instant.now() + "\"" + issue + "}");
  }

  private MockHttpServletResponse change(Change change, Long... itemIds) {
    if (change == Change.LINK_TICKET) {
      return send(SUPERADMIN_PROJECT_BASE_URL + "/item/issue/link",
          "{\"testItemIds\":" + List.of(itemIds) + ",\"issues\":[{\"ticketId\":\"" + TICKET
              + "\",\"btsUrl\":\"http://bts.example.com\",\"btsProject\":\"LFD\",\"url\":\"http://bts.example.com/"
              + TICKET + "\"}]}");
    }
    return send(SUPERADMIN_PROJECT_BASE_URL + "/item", Arrays.stream(itemIds)
        .map(id -> "{\"testItemId\":" + id + ",\"issue\":{\"issueType\":\"" + PRODUCT_BUG
            + "\",\"autoAnalyzed\":false,\"ignoreAnalyzer\":false}}")
        .collect(Collectors.joining(",", "{\"issues\":[", "]}")));
  }

  private MockHttpServletResponse send(String url, String body) {
    try {
      return mockMvc.perform(put(url).with(token(oAuthHelper.getSuperadminToken())).contentType(APPLICATION_JSON)
          .content(body)).andReturn().getResponse();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static String describe(MockHttpServletResponse response) {
    try {
      return response.getStatus() + " " + response.getContentAsString();
    } catch (Exception e) {
      return String.valueOf(response.getStatus());
    }
  }

  private Connection lockLaunch() throws SQLException {
    Connection connection = dataSource.getConnection();
    helpers.add(connection);
    connection.setAutoCommit(false);
    try (PreparedStatement statement = connection.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
      statement.setLong(1, LAUNCH_ID);
      statement.execute();
    }
    return connection;
  }

  private void awaitWaitingForTheLaunch(int expected) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    Integer waiting = null;
    while (System.nanoTime() < deadline) {
      waiting = jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted"
          + " AND classid = 0 AND objid = ?", Integer.class, LAUNCH_ID);
      if (waiting != null && waiting == expected) {
        return;
      }
      Thread.sleep(20);
    }
    throw new AssertionError("Sessions waiting for the lock of the launch: " + waiting + ", expected " + expected);
  }

  /**
   * Runs the tasks on 16 threads, all released at once, and returns a description of every task that failed.
   */
  private List<String> runInParallel(List<Runnable> tasks) throws Exception {
    Queue<String> failures = new ConcurrentLinkedQueue<>();
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(16);
    try {
      List<Future<?>> futures = new ArrayList<>();
      for (Runnable task : tasks) {
        futures.add(executor.submit(() -> {
          try {
            start.await();
            task.run();
          } catch (Throwable e) {
            failures.add(describe(e));
          }
        }));
      }
      start.countDown();
      for (Future<?> future : futures) {
        future.get(10, TimeUnit.MINUTES);
      }
    } finally {
      executor.shutdownNow();
    }
    return List.copyOf(failures);
  }

  private static String describe(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && DEADLOCK_DETECTED.equals(sql.getSQLState())) {
        return "DEADLOCK: " + sql.getMessage();
      }
    }
    return failure.toString();
  }

  // ---------------------------------------------------------------------------------------------------------------
  // rows
  // ---------------------------------------------------------------------------------------------------------------

  private long addSuite() {
    long id = nextItemId++;
    paths.put(id, String.valueOf(id));
    itemRows.add(new Object[]{id, uuid(id), "SUITE " + id, "SUITE", String.valueOf(id), true, null});
    resultRows.add(new Object[]{id, FAILED, null});
    return id;
  }

  /**
   * A step as its suite has left it: failed, with a "To Investigate" issue and the "interrupted" attribute.
   */
  private long addFailedStep(long suite) {
    long id = nextItemId++;
    String path = paths.get(suite) + "." + id;
    paths.put(id, path);
    itemRows.add(new Object[]{id, uuid(id), "STEP " + id, "STEP", path, false, suite});
    resultRows.add(new Object[]{id, FAILED, TO_INVESTIGATE});
    return id;
  }

  /**
   * Inserts the items with their issues and the counters that belong to them.
   */
  private void insertItems() {
    jdbc.batchUpdate("INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path, has_children,"
        + " parent_id, launch_id, has_retries, has_stats, test_case_hash)"
        + " VALUES (?, ?, ?, CAST(? AS test_item_type_enum), now(), now(), CAST(? AS ltree), ?, ?, " + LAUNCH_ID
        + ", false, true, 1)", itemRows);
    jdbc.batchUpdate("INSERT INTO test_item_results (result_id, status) VALUES (?, CAST(? AS status_enum))",
        resultRows.stream().map(row -> new Object[]{row[0], row[1]}).toList());
    jdbc.batchUpdate("INSERT INTO issue (issue_id, issue_type) SELECT ?, id FROM issue_type WHERE locator = ?",
        resultRows.stream().filter(row -> row[2] != null).map(row -> new Object[]{row[0], row[2]}).toList());
    jdbc.batchUpdate("INSERT INTO item_attribute (key, value, item_id, system) VALUES ('status', 'interrupted', ?,"
        + " false)", resultRows.stream().filter(row -> row[2] != null).map(row -> new Object[]{row[0]}).toList());
    jdbc.update(EXPECTED_COUNTERS + "INSERT INTO statistics (item_id, statistics_field_id, s_counter)"
        + " SELECT e.item_id, sf.sf_id, e.counter FROM expected_item e JOIN statistics_field sf ON sf.name = e.name",
        FIRST_ITEM_ID, LAST_ITEM_ID);
    jdbc.update(EXPECTED_COUNTERS + "INSERT INTO launch_statistics (launch_id, statistics_field_id, s_counter)"
        + " SELECT e.launch_id, sf.sf_id, e.counter FROM expected_launch e JOIN statistics_field sf"
        + " ON sf.name = e.name", FIRST_ITEM_ID, LAST_ITEM_ID);
    assertThat(countersThatDifferFromLeaves()).as("test data").isEmpty();
  }

  private static String uuid(long itemId) {
    return "lfd-" + itemId;
  }

  private String statusOf(long itemId) {
    return jdbc.queryForObject("SELECT CAST(status AS varchar) FROM test_item_results WHERE result_id = ?",
        String.class, itemId);
  }

  private String issueTypeOf(long itemId) {
    return jdbc.queryForList("SELECT lower(it.locator) FROM issue i JOIN issue_type it ON it.id = i.issue_type"
        + " WHERE i.issue_id = ?", String.class, itemId).stream().findFirst().orElse("none");
  }

  private List<String> ticketsOf(long itemId) {
    return jdbc.queryForList("SELECT t.ticket_id FROM issue_ticket it JOIN ticket t ON t.id = it.ticket_id"
        + " WHERE it.issue_id = ?", String.class, itemId);
  }

  private Map<String, Integer> launchCounters() {
    Map<String, Integer> counters = new java.util.TreeMap<>();
    jdbc.query("SELECT sf.name, ls.s_counter FROM launch_statistics ls"
        + " JOIN statistics_field sf ON sf.sf_id = ls.statistics_field_id"
        + " WHERE ls.launch_id = ? AND ls.s_counter <> 0", rs -> {
          counters.put(rs.getString(1), rs.getInt(2));
        }, LAUNCH_ID);
    return counters;
  }

  /**
   * Compares the counters of the items and of the launch with a recount of the finished leaves. Without the ids,
   * which differ from launch to launch.
   */
  private List<String> countersThatDifferFromLeaves() {
    List<Map<String, Object>> differences = new ArrayList<>(jdbc.queryForList(EXPECTED_COUNTERS + """
        , actual AS (
          SELECT s.item_id, sf.name, s.s_counter AS counter
          FROM statistics s JOIN statistics_field sf ON sf.sf_id = s.statistics_field_id
          WHERE s.item_id BETWEEN ? AND ? AND s.s_counter <> 0
        )
        SELECT 'item' AS owner, coalesce(e.name, a.name) AS name, e.counter AS expected, a.counter AS actual
        FROM expected_item e FULL JOIN actual a ON a.item_id = e.item_id AND a.name = e.name
        WHERE e.counter IS DISTINCT FROM a.counter
        ORDER BY 2
        LIMIT 10
        """, FIRST_ITEM_ID, LAST_ITEM_ID, FIRST_ITEM_ID, LAST_ITEM_ID));
    differences.addAll(jdbc.queryForList(EXPECTED_COUNTERS + """
        , actual AS (
          SELECT ls.launch_id, sf.name, ls.s_counter AS counter
          FROM launch_statistics ls JOIN statistics_field sf ON sf.sf_id = ls.statistics_field_id
          WHERE ls.launch_id = ? AND ls.s_counter <> 0
        )
        SELECT 'launch' AS owner, coalesce(e.name, a.name) AS name, e.counter AS expected, a.counter AS actual
        FROM expected_launch e FULL JOIN actual a ON a.launch_id = e.launch_id AND a.name = e.name
        WHERE e.counter IS DISTINCT FROM a.counter
        ORDER BY 2
        """, FIRST_ITEM_ID, LAST_ITEM_ID, LAUNCH_ID));
    return differences.stream().map(row -> row.get("owner") + " " + row.get("name") + " expected "
        + row.get("expected") + " actual " + row.get("actual")).toList();
  }
}
