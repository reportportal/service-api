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

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.item.FinishTestItemHandler;
import com.epam.reportportal.base.core.launch.FinishLaunchHandler;
import com.epam.reportportal.base.core.launch.StopLaunchHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.reporting.FinishExecutionRQ;
import com.epam.reportportal.base.reporting.FinishTestItemRQ;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Parallel finishes inside one launch. Every finish runs in its own committed transaction on its own connection, so
 * the test runs without the test-managed transaction, on committed data it inserts with SQL and removes afterwards.
 * <p>
 * Checked: no finish fails (a deadlock would be SQLState 40P01), every item is counted exactly once whatever the
 * interleaving is, the counters of a parent are the sum of its children and the counters of the launch are the sum
 * of its root items.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class FinishConcurrencyIT extends BaseMvcTest {

  private static final long PROJECT_ID = 1L;
  private static final long LAUNCH_ID = 9_700_001L;
  private static final long FIRST_ITEM_ID = 97_000_000L;
  private static final long LAST_ITEM_ID = 97_999_999L;
  private static final String LAUNCH_NAME = "finish concurrency";
  private static final String LAUNCH_UUID = "fc-launch";
  private static final String DEADLOCK_DETECTED = "40P01";
  private static final int THREADS = 32;

  private static final String PASSED = "PASSED";
  private static final String FAILED = "FAILED";

  private static final String TOTAL = "statistics$executions$total";
  private static final String EXECUTIONS_PASSED = "statistics$executions$passed";
  private static final String EXECUTIONS_FAILED = "statistics$executions$failed";
  private static final String TO_INVESTIGATE = "statistics$defects$to_investigate$ti001";
  private static final String TO_INVESTIGATE_TOTAL = "statistics$defects$to_investigate$total";

  /**
   * What the counters must be, counted from the finished leaves themselves: one row per counted leaf and field name.
   * Takes the launch id once.
   */
  private static final String COUNTED_LEAVES = """
      WITH leaf AS (
        SELECT ti.item_id, ti.path, CAST(ti.type AS varchar) AS type, CAST(tir.status AS varchar) AS status,
               lower(CAST(ig.issue_group AS varchar)) AS issue_group, lower(it.locator) AS locator
        FROM test_item ti
        JOIN test_item_results tir ON tir.result_id = ti.item_id
        LEFT JOIN issue i ON i.issue_id = ti.item_id
        LEFT JOIN issue_type it ON it.id = i.issue_type
        LEFT JOIN issue_group ig ON ig.issue_group_id = it.issue_group_id
        WHERE ti.launch_id = ? AND NOT ti.has_children AND ti.has_stats AND ti.retry_of IS NULL
          AND tir.status <> 'IN_PROGRESS'
      ), counted AS (
        SELECT item_id, path, 'statistics$executions$total' AS name FROM leaf WHERE type = 'STEP'
        UNION ALL
        SELECT item_id, path,
               'statistics$executions$' || CASE status WHEN 'INTERRUPTED' THEN 'failed' ELSE lower(status) END
        FROM leaf WHERE type = 'STEP'
        UNION ALL
        SELECT item_id, path, 'statistics$defects$' || issue_group || '$total' FROM leaf WHERE locator IS NOT NULL
        UNION ALL
        SELECT item_id, path, 'statistics$defects$' || issue_group || '$' || locator FROM leaf
        WHERE locator IS NOT NULL
      )
      """;

  @Autowired
  private FinishTestItemHandler finishTestItemHandler;

  @Autowired
  private FinishLaunchHandler finishLaunchHandler;

  @Autowired
  private StopLaunchHandler stopLaunchHandler;

  @Autowired
  private JdbcTemplate jdbc;

  private final ReportPortalUser user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR,
      OrganizationRole.MANAGER, ProjectRole.EDITOR, PROJECT_ID);
  private final MembershipDetails membership = MembershipDetails.builder().withProjectId(PROJECT_ID)
      .withOrgId(1L).withOrgRole(OrganizationRole.MANAGER).withProjectRole(ProjectRole.EDITOR).build();

  private final List<Object[]> itemRows = new ArrayList<>();
  private final Map<Long, String> paths = new HashMap<>();
  private long nextItemId = FIRST_ITEM_ID;

  @BeforeEach
  void insertLaunch() {
    removeTestData();
    // the test instance may be shared by the test methods
    itemRows.clear();
    paths.clear();
    nextItemId = FIRST_ITEM_ID;
    jdbc.update("INSERT INTO launch (id, uuid, project_id, user_id, name, start_time, last_modified, mode, status)"
        + " VALUES (?, ?, ?, 1, ?, now(), now(), 'DEFAULT', 'IN_PROGRESS')", LAUNCH_ID, LAUNCH_UUID, PROJECT_ID,
        LAUNCH_NAME);
  }

  @AfterEach
  void removeTestData() {
    jdbc.update("DELETE FROM launch WHERE id = ?", LAUNCH_ID);
    jdbc.update("DELETE FROM test_item_deleted WHERE item_id BETWEEN ? AND ?", FIRST_ITEM_ID, LAST_ITEM_ID);
    jdbc.update("DELETE FROM activity WHERE project_id = ? AND object_id BETWEEN ? AND ?", PROJECT_ID,
        FIRST_ITEM_ID, LAST_ITEM_ID);
    jdbc.update("DELETE FROM activity WHERE project_id = ? AND object_id = ?", PROJECT_ID, LAUNCH_ID);
    jdbc.update("DELETE FROM launch_number WHERE project_id = ? AND launch_name = ?", PROJECT_ID, LAUNCH_NAME);
  }

  @Test
  void parallelFinishesOfOneLaunchAreCountedExactlyOnce() throws Exception {
    final int suites = 8;
    final int testsPerSuite = 8;
    final int stepsPerTest = 100;
    List<Runnable> finishes = new ArrayList<>();
    List<Long> notCounted = new ArrayList<>();
    int passed = 0;
    int failed = 0;
    for (int s = 0; s < suites; s++) {
      long suite = addItem("SUITE", null, true, true);
      for (int t = 0; t < testsPerSuite; t++) {
        long test = addItem("TEST", suite, true, true);
        for (int i = 0; i < stepsPerTest; i++) {
          long step = addItem("STEP", test, false, true);
          String status = i % 10 == 0 ? FAILED : PASSED;
          finishes.add(() -> finish(step, status));
          if (i % 25 == 3 || i % 50 == 20) {
            // a client retry of the same request: passed (3, 28, ...) and failed (20, 70) steps
            finishes.add(() -> finish(step, status));
          }
          if (FAILED.equals(status)) {
            failed++;
          } else {
            passed++;
          }
          if (i == 1) {
            long nestedStep = addItem("STEP", step, false, false);
            finishes.add(() -> finish(nestedStep, PASSED));
            notCounted.add(nestedStep);
          }
          if (i == 2) {
            long retry = addRetry(step, test);
            finishes.add(() -> finish(retry, FAILED));
            notCounted.add(retry);
          }
        }
        // a failed configuration method: a defect, but no execution
        long beforeMethod = addItem("BEFORE_METHOD", test, false, true);
        finishes.add(() -> finish(beforeMethod, FAILED));
      }
    }
    insertItems();
    Collections.shuffle(finishes, new Random(42));

    assertThat(runInParallel(finishes, THREADS)).isEmpty();

    int steps = suites * testsPerSuite * stepsPerTest;
    int defects = failed + suites * testsPerSuite;
    assertThat(itemsInProgress()).isEqualTo(suites + suites * testsPerSuite);
    assertThat(countersThatDifferFromLeaves()).isEmpty();
    assertThat(launchCounters()).isEqualTo(Map.of(TOTAL, steps, EXECUTIONS_PASSED, passed, EXECUTIONS_FAILED,
        failed, TO_INVESTIGATE, defects, TO_INVESTIGATE_TOTAL, defects));
    assertThat(leavesNotCountedOnce()).isEmpty();
    assertThat(parentsThatDifferFromChildren()).isEmpty();
    assertThat(launchCountersThatDifferFromRoots()).isEmpty();
    assertThat(statisticsRowsOf(notCounted)).isZero();
  }

  @Test
  void sameItemFinishedSeveralTimesInParallelIsCountedOnce() throws Exception {
    final int steps = 60;
    List<Runnable> finishes = new ArrayList<>();
    long suite = addItem("SUITE", null, true, true);
    long test = addItem("TEST", suite, true, true);
    for (int i = 0; i < steps; i++) {
      long step = addItem("STEP", test, false, true);
      String status = i % 2 == 0 ? FAILED : PASSED;
      for (int attempt = 0; attempt < 3; attempt++) {
        finishes.add(() -> finish(step, status));
      }
    }
    insertItems();

    assertThat(runInParallel(finishes, 12)).isEmpty();

    assertThat(countersThatDifferFromLeaves()).isEmpty();
    assertThat(launchCounters()).isEqualTo(Map.of(TOTAL, steps, EXECUTIONS_PASSED, steps / 2, EXECUTIONS_FAILED,
        steps / 2, TO_INVESTIGATE, steps / 2, TO_INVESTIGATE_TOTAL, steps / 2));
    assertThat(leavesNotCountedOnce()).isEmpty();
  }

  /**
   * A suite is finished while its steps are being finished. The suite interrupts the steps that are still in
   * progress; a step finish that waited for the lock then comes after the suite, as if it had been sent later: the
   * step gets the status of its own request and the counters move with it. Every step is counted once, under the
   * status and the issue it has in the end, and nothing deadlocks. See LateFinishConcurrencyIT for the details.
   */
  @Test
  void parentFinishedWhileChildrenFinish() throws Exception {
    final int suites = 60;
    final int stepsPerSuite = 8;
    List<Runnable> finishes = new ArrayList<>();
    for (int s = 0; s < suites; s++) {
      long suite = addItem("SUITE", null, true, true);
      for (int i = 0; i < stepsPerSuite; i++) {
        long step = addItem("STEP", suite, false, true);
        String status = i % 4 == 0 ? FAILED : PASSED;
        finishes.add(() -> finish(step, status));
        if (i == stepsPerSuite / 2 - 1) {
          finishes.add(() -> finish(suite, null));
        }
      }
    }
    insertItems();

    assertThat(runInParallel(finishes, THREADS)).isEmpty();

    assertThat(itemsInProgress()).isZero();
    assertThat(launchCounters()).containsEntry(TOTAL, suites * stepsPerSuite);
    assertThat(countersThatDifferFromLeaves()).isEmpty();
    assertThat(leavesNotCountedOnce()).isEmpty();
    assertThat(parentsThatDifferFromChildren()).isEmpty();
    assertThat(launchCountersThatDifferFromRoots()).isEmpty();
  }

  /**
   * The launch is finished while its steps are being finished: the launch finish interrupts what is in progress,
   * the later step finishes work on a launch that is not in progress any more.
   */
  @Test
  void launchFinishedWhileItemsFinish() throws Exception {
    finishItemsWhile(this::finishLaunch);

    assertThat(launchStatus()).isIn(PASSED, FAILED);
  }

  /**
   * The same with a launch that is stopped: the stop interrupts the items in progress with one statement and counts
   * them.
   */
  @Test
  void launchStoppedWhileItemsFinish() throws Exception {
    finishItemsWhile(this::stopLaunch);

    assertThat(launchStatus()).isIn(PASSED, FAILED, "STOPPED");
  }

  private void finishItemsWhile(Runnable launchOperation) throws Exception {
    final int suites = 4;
    final int stepsPerSuite = 32;
    List<Runnable> finishes = new ArrayList<>();
    for (int s = 0; s < suites; s++) {
      long suite = addItem("SUITE", null, true, true);
      for (int i = 0; i < stepsPerSuite; i++) {
        long step = addItem("STEP", suite, false, true);
        String status = i % 4 == 0 ? FAILED : PASSED;
        finishes.add(() -> finish(step, status));
      }
    }
    insertItems();
    Collections.shuffle(finishes, new Random(7));
    finishes.add(finishes.size() / 3, launchOperation);

    assertThat(runInParallel(finishes, 16)).isEmpty();

    assertThat(itemsInProgress()).isZero();
    assertThat(launchCounters()).containsEntry(TOTAL, suites * stepsPerSuite);
    assertThat(countersThatDifferFromLeaves()).isEmpty();
    assertThat(leavesNotCountedOnce()).isEmpty();
    assertThat(parentsThatDifferFromChildren()).isEmpty();
    assertThat(launchCountersThatDifferFromRoots()).isEmpty();
  }

  /**
   * Statements a finish sends while it holds the launch lock: every one of them makes the other finishes of the
   * launch wait.
   */
  @Test
  void leafFinishSendsFewStatementsUnderTheLock() {
    long suite = addItem("SUITE", null, true, true);
    long test = addItem("TEST", suite, true, true);
    long passedStep = addItem("STEP", test, false, true);
    long failedStep = addItem("STEP", test, false, true);
    long nestedStep = addItem("STEP", passedStep, false, false);
    insertItems();

    List<String> nested = statementsOfFinish(nestedStep, PASSED, 1);
    List<String> passed = statementsOfFinish(passedStep, PASSED, 1);
    List<String> failed = statementsOfFinish(failedStep, FAILED, 1);

    // This class runs with the finish without the lock of the launch switched off, which is the default
    // (NestedFinishConcurrencyIT switches it on). The row lock of a nested step is taken all the same; then the
    // state of the parent and the status of the item.
    assertThat(nested).as("%s", nested).noneMatch(s -> s.contains("SAVEPOINT"));
    assertThat(afterLock(nested)).as("%s", nested).hasSizeLessThanOrEqualTo(3)
        .anyMatch(s -> s.contains("from test_item_results") && s.contains("for no key update"))
        .anyMatch(s -> s.startsWith("update test_item_results set"))
        .noneMatch(s -> s.contains("statistics"));
    // state of the parent, the status of the item, the counters
    assertThat(afterLock(passed)).hasSizeLessThanOrEqualTo(3)
        .anyMatch(s -> s.contains("from test_item left outer join test_item_results"))
        .anyMatch(s -> s.startsWith("update test_item_results set"))
        .anyMatch(s -> s.contains("INSERT INTO launch_statistics") && s.contains("INSERT INTO statistics"));
    // the same and the issue: looked up, inserted
    assertThat(afterLock(failed)).hasSizeLessThanOrEqualTo(6)
        .anyMatch(s -> s.startsWith("insert into issue "))
        .anyMatch(s -> s.contains("INSERT INTO launch_statistics") && s.contains("INSERT INTO statistics"));
    assertThat(launchCounters()).isEqualTo(Map.of(TOTAL, 2, EXECUTIONS_PASSED, 1, EXECUTIONS_FAILED, 1,
        TO_INVESTIGATE, 1, TO_INVESTIGATE_TOTAL, 1));
  }

  private List<String> statementsOfFinish(long itemId, String status, int launchLocks) {
    try (SqlStatements statements = SqlStatements.capture()) {
      finish(itemId, status);
      assertThat(statements.count("pg_advisory_xact_lock")).as("lock statements in %s", statements.list())
          .isEqualTo(launchLocks);
      return statements.list();
    }
  }

  private static List<String> afterLock(List<String> statements) {
    return afterFirst(statements, "pg_advisory_xact_lock");
  }

  private static List<String> afterFirst(List<String> statements, String text) {
    for (int i = 0; i < statements.size(); i++) {
      if (statements.get(i).contains(text)) {
        return statements.subList(i + 1, statements.size());
      }
    }
    throw new AssertionError("No '" + text + "' statement in " + statements);
  }

  private void finish(long itemId, String status) {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid(LAUNCH_UUID);
    rq.setEndTime(Instant.now());
    rq.setStatus(status);
    finishTestItemHandler.finishTestItem(user, membership, uuid(itemId), rq);
  }

  private void finishLaunch() {
    FinishExecutionRQ rq = new FinishExecutionRQ();
    rq.setEndTime(Instant.now());
    finishLaunchHandler.finishLaunch(LAUNCH_UUID, rq, membership, user, "http://localhost");
  }

  private void stopLaunch() {
    FinishExecutionRQ rq = new FinishExecutionRQ();
    rq.setEndTime(Instant.now());
    stopLaunchHandler.stopLaunch(LAUNCH_ID, rq, membership, user, "http://localhost");
  }

  private String launchStatus() {
    return jdbc.queryForObject("SELECT CAST(status AS varchar) FROM launch WHERE id = ?", String.class,
        LAUNCH_ID);
  }

  /**
   * Runs the tasks on the given number of threads, all released at once, and returns a description of every task
   * that failed.
   */
  private List<String> runInParallel(List<Runnable> tasks, int threads) throws Exception {
    Queue<String> failures = new ConcurrentLinkedQueue<>();
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(threads);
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

  private long addItem(String type, Long parentId, boolean hasChildren, boolean hasStats) {
    long id = nextItemId++;
    String path = parentId == null ? String.valueOf(id) : paths.get(parentId) + "." + id;
    paths.put(id, path);
    itemRows.add(new Object[]{id, uuid(id), type + " " + id, type, path, hasChildren, false, hasStats, parentId,
        null, LAUNCH_ID});
    return id;
  }

  /**
   * Adds a retry of the item, as {@code RetryRepository} leaves it: out of the tree and out of the launch.
   */
  private long addRetry(long mainItemId, long parentId) {
    long id = nextItemId++;
    itemRows.stream().filter(row -> row[0].equals(mainItemId)).forEach(row -> row[6] = true);
    itemRows.add(new Object[]{id, uuid(id), "STEP " + id, "STEP", null, false, false, true, parentId, mainItemId,
        null});
    return id;
  }

  private void insertItems() {
    jdbc.batchUpdate("INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path,"
        + " has_children, has_retries, has_stats, parent_id, retry_of, launch_id, test_case_hash)"
        + " VALUES (?, ?, ?, CAST(? AS test_item_type_enum), now(), now(), CAST(? AS ltree), ?, ?, ?, ?, ?, ?, 1)",
        itemRows);
    jdbc.update("INSERT INTO test_item_results (result_id, status) SELECT item_id, 'IN_PROGRESS' FROM test_item"
        + " WHERE item_id BETWEEN ? AND ?", FIRST_ITEM_ID, LAST_ITEM_ID);
  }

  private static String uuid(long itemId) {
    return "fc-" + itemId;
  }

  private Integer itemsInProgress() {
    return jdbc.queryForObject("SELECT count(*) FROM test_item_results WHERE result_id BETWEEN ? AND ?"
        + " AND status = 'IN_PROGRESS'", Integer.class, FIRST_ITEM_ID, LAST_ITEM_ID);
  }

  private Map<String, Integer> launchCounters() {
    Map<String, Integer> counters = new HashMap<>();
    jdbc.query("SELECT sf.name, ls.s_counter FROM launch_statistics ls"
            + " JOIN statistics_field sf ON sf.sf_id = ls.statistics_field_id"
            + " WHERE ls.launch_id = ? AND ls.s_counter <> 0",
        rs -> {
          counters.put(rs.getString(1), rs.getInt(2));
        }, LAUNCH_ID);
    return counters;
  }

  /**
   * Compares the counters of every item of the launch and of the launch itself with a count of the finished leaves
   * below it.
   */
  private List<Map<String, Object>> countersThatDifferFromLeaves() {
    List<Map<String, Object>> differences = new ArrayList<>(jdbc.queryForList(COUNTED_LEAVES + """
        , expected AS (
          SELECT a.item_id, c.name, count(*) AS counter
          FROM counted c JOIN test_item a ON a.launch_id = ? AND c.path <@ a.path
          GROUP BY a.item_id, c.name
        ), actual AS (
          SELECT s.item_id, sf.name, s.s_counter AS counter
          FROM statistics s
          JOIN statistics_field sf ON sf.sf_id = s.statistics_field_id
          JOIN test_item ti ON ti.item_id = s.item_id
          WHERE ti.launch_id = ? AND s.s_counter <> 0
        )
        SELECT coalesce(e.item_id, a.item_id) AS item_id, coalesce(e.name, a.name) AS name,
               e.counter AS expected, a.counter AS actual
        FROM expected e FULL JOIN actual a ON a.item_id = e.item_id AND a.name = e.name
        WHERE e.counter IS DISTINCT FROM a.counter
        LIMIT 20
        """, LAUNCH_ID, LAUNCH_ID, LAUNCH_ID));
    differences.addAll(jdbc.queryForList(COUNTED_LEAVES + """
        , expected AS (
          SELECT name, count(*) AS counter FROM counted GROUP BY name
        ), actual AS (
          SELECT sf.name, ls.s_counter AS counter
          FROM launch_statistics ls JOIN statistics_field sf ON sf.sf_id = ls.statistics_field_id
          WHERE ls.launch_id = ? AND ls.s_counter <> 0
        )
        SELECT coalesce(e.name, a.name) AS launch_field, e.counter AS expected, a.counter AS actual
        FROM expected e FULL JOIN actual a ON a.name = e.name
        WHERE e.counter IS DISTINCT FROM a.counter
        """, LAUNCH_ID, LAUNCH_ID));
    return differences;
  }

  /**
   * Finished steps of the launch whose own "total" counter is not 1.
   */
  private List<Map<String, Object>> leavesNotCountedOnce() {
    return jdbc.queryForList("""
        SELECT ti.item_id, s.s_counter
        FROM test_item ti
        LEFT JOIN statistics s ON s.item_id = ti.item_id AND s.statistics_field_id =
            (SELECT sf_id FROM statistics_field WHERE name = 'statistics$executions$total')
        WHERE ti.launch_id = ? AND ti.type = 'STEP' AND NOT ti.has_children AND ti.has_stats
          AND coalesce(s.s_counter, 0) <> 1
        LIMIT 20
        """, LAUNCH_ID);
  }

  /**
   * Items with children whose counters are not the sum of the counters of their children.
   */
  private List<Map<String, Object>> parentsThatDifferFromChildren() {
    return jdbc.queryForList("""
        WITH own AS (
          SELECT ti.item_id, ti.parent_id, ti.has_children, s.statistics_field_id AS field, s.s_counter AS counter
          FROM statistics s JOIN test_item ti ON ti.item_id = s.item_id
          WHERE ti.launch_id = ? AND s.s_counter <> 0
        ), children AS (
          SELECT parent_id AS item_id, field, sum(counter) AS counter
          FROM own WHERE parent_id IS NOT NULL GROUP BY parent_id, field
        ), parents AS (
          SELECT item_id, field, counter FROM own WHERE has_children
        )
        SELECT coalesce(p.item_id, c.item_id) AS item_id, coalesce(p.field, c.field) AS field,
               p.counter AS parent, c.counter AS children
        FROM parents p FULL JOIN children c ON c.item_id = p.item_id AND c.field = p.field
        WHERE p.counter IS DISTINCT FROM c.counter
        LIMIT 20
        """, LAUNCH_ID);
  }

  /**
   * Fields of the launch whose counter is not the sum of the counters of the root items.
   */
  private List<Map<String, Object>> launchCountersThatDifferFromRoots() {
    return jdbc.queryForList("""
        WITH roots AS (
          SELECT s.statistics_field_id AS field, sum(s.s_counter) AS counter
          FROM statistics s JOIN test_item ti ON ti.item_id = s.item_id
          WHERE ti.launch_id = ? AND ti.parent_id IS NULL AND s.s_counter <> 0
          GROUP BY s.statistics_field_id
        ), launch AS (
          SELECT statistics_field_id AS field, s_counter AS counter
          FROM launch_statistics WHERE launch_id = ? AND s_counter <> 0
        )
        SELECT coalesce(r.field, l.field) AS field, r.counter AS roots, l.counter AS launch
        FROM roots r FULL JOIN launch l ON l.field = r.field
        WHERE r.counter IS DISTINCT FROM l.counter
        """, LAUNCH_ID, LAUNCH_ID);
  }

  private Integer statisticsRowsOf(List<Long> itemIds) {
    return jdbc.queryForObject("SELECT count(*) FROM statistics WHERE item_id = ANY(?)", Integer.class,
        (Object) itemIds.toArray(new Long[0]));
  }
}
