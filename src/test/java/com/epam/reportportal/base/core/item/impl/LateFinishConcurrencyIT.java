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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.item.FinishTestItemHandler;
import com.epam.reportportal.base.core.item.UpdateTestItemHandler;
import com.epam.reportportal.base.core.item.impl.status.ItemFinishLock;
import com.epam.reportportal.base.core.launch.FinishLaunchHandler;
import com.epam.reportportal.base.core.launch.StopLaunchHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.model.item.UpdateTestItemRQ;
import com.epam.reportportal.base.reporting.FinishExecutionRQ;
import com.epam.reportportal.base.reporting.FinishTestItemRQ;
import com.epam.reportportal.base.reporting.Issue;
import com.epam.reportportal.base.ws.BaseMvcTest;
import com.rabbitmq.http.client.domain.ExchangeInfo;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A step is finished at the same time as something else finishes it: its suite, its launch, a stop of the launch, a
 * retry that replaces it, a second finish of the step itself. The finish of the step reads the step before it waits
 * for the lock of the launch, so without a second look under the lock it works on a state that is gone.
 * <p>
 * The rule the tests check: <b>the race ends in the state the same requests leave when they are sent one after the
 * other</b>. The first group fixes the order of a race (a helper connection holds a row the first transaction needs,
 * the second one waits for the lock of the launch behind it) and compares everything with the result of the same two
 * requests sent serially. The second group runs many finishes at random and checks what holds in every order:
 * the counters are a recount of the rows, a passed step has no issue, a step that was finished by its own request has
 * no "interrupted" attribute.
 * <p>
 * Every finish runs in its own committed transaction, so the tests run without the test-managed transaction, on
 * committed data they insert with SQL and remove afterwards.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class LateFinishConcurrencyIT extends BaseMvcTest {

  private static final long PROJECT_ID = 1L;
  private static final long LAUNCH_ID = 9_900_001L;
  private static final long FIRST_ITEM_ID = 99_000_000L;
  private static final long LAST_ITEM_ID = 99_999_999L;
  private static final String LAUNCH_NAME = "late finish concurrency";
  private static final String LAUNCH_UUID = "lf-launch";
  private static final String DEADLOCK_DETECTED = "40P01";
  private static final int THREADS = 16;

  private static final String PASSED = "PASSED";
  private static final String FAILED = "FAILED";
  private static final String SKIPPED = "SKIPPED";
  private static final String INTERRUPTED = "INTERRUPTED";
  private static final String PRODUCT_BUG = "pb001";
  private static final String TO_INVESTIGATE = "ti001";
  private static final String LAUNCH_LOCK = "pg_advisory_xact_lock";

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

  /**
   * What finishes the step before its own finish gets the lock.
   */
  enum First {
    SUITE_WITHOUT_STATUS, SUITE_FAILED, SUITE_PASSED, LAUNCH_FINISH, LAUNCH_STOP
  }

  /**
   * The finish request of the step.
   */
  enum Late {
    PASSED_STEP(PASSED, null), FAILED_STEP(FAILED, null), FAILED_WITH_PRODUCT_BUG(FAILED, PRODUCT_BUG),
    SKIPPED_STEP(SKIPPED, null);

    private final String status;
    private final String issueType;

    Late(String status, String issueType) {
      this.status = status;
      this.issueType = issueType;
    }
  }

  @Autowired
  private FinishTestItemHandler finishTestItemHandler;

  @Autowired
  private FinishLaunchHandler finishLaunchHandler;

  @Autowired
  private StopLaunchHandler stopLaunchHandler;

  @Autowired
  private TestItemRepository testItemRepository;

  @Autowired
  private UpdateTestItemHandler updateTestItemHandler;

  @Autowired
  @Qualifier("eventListenerExecutor")
  private TaskExecutor eventListenerExecutor;

  @Autowired
  @Qualifier("itemIndexExecutor")
  private TaskExecutor itemIndexExecutor;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private DataSource dataSource;

  @Autowired
  private PlatformTransactionManager transactionManager;

  private final ReportPortalUser user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR,
      OrganizationRole.MANAGER, ProjectRole.EDITOR, PROJECT_ID);
  private final MembershipDetails membership = MembershipDetails.builder().withProjectId(PROJECT_ID)
      .withOrgId(1L).withOrgRole(OrganizationRole.MANAGER).withProjectRole(ProjectRole.EDITOR).build();

  private final List<Object[]> itemRows = new ArrayList<>();
  private final Map<Long, String> paths = new HashMap<>();
  private final List<Connection> helpers = new ArrayList<>();
  private long nextItemId = FIRST_ITEM_ID;
  private ExecutorService background;
  private long lastStep;

  @BeforeEach
  void insertLaunch() throws Exception {
    removeTestData();
    background = Executors.newCachedThreadPool();
    newLaunch();
  }

  @AfterEach
  void removeTestData() throws Exception {
    System.clearProperty(ItemFinishLock.ENABLED_PROPERTY);
    for (Connection helper : helpers) {
      helper.rollback();
      helper.close();
    }
    helpers.clear();
    if (background != null) {
      background.shutdownNow();
      background.awaitTermination(1, TimeUnit.MINUTES);
    }
    // index updates and event listeners of the test still read its rows
    awaitIndexTasks();
    removeLaunch();
  }

  private void removeLaunch() {
    jdbc.update("DELETE FROM launch WHERE id = ?", LAUNCH_ID);
    jdbc.update("DELETE FROM test_item_deleted WHERE item_id BETWEEN ? AND ?", FIRST_ITEM_ID, LAST_ITEM_ID);
    jdbc.update("DELETE FROM activity WHERE project_id = ? AND object_id BETWEEN ? AND ?", PROJECT_ID,
        FIRST_ITEM_ID, LAST_ITEM_ID);
    jdbc.update("DELETE FROM activity WHERE project_id = ? AND object_id = ?", PROJECT_ID, LAUNCH_ID);
    jdbc.update("DELETE FROM launch_number WHERE project_id = ? AND launch_name = ?", PROJECT_ID, LAUNCH_NAME);
  }

  /**
   * Replaces the launch of the test with an empty one in progress. The item ids go on, so the rows of two launches of
   * one test never share an id.
   */
  private void newLaunch() {
    removeLaunch();
    itemRows.clear();
    paths.clear();
    jdbc.update("INSERT INTO launch (id, uuid, project_id, user_id, name, start_time, last_modified, mode, status)"
        + " VALUES (?, ?, ?, 1, ?, now(), now(), 'DEFAULT', 'IN_PROGRESS')", LAUNCH_ID, LAUNCH_UUID, PROJECT_ID,
        LAUNCH_NAME);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // fixed order: the race against the same requests sent one after the other
  // ---------------------------------------------------------------------------------------------------------------

  static Stream<Arguments> lateFinishes() {
    Stream.Builder<Arguments> cases = Stream.builder();
    for (First first : First.values()) {
      for (Late late : Late.values()) {
        cases.add(Arguments.of(first, late, false));
        cases.add(Arguments.of(first, late, true));
      }
    }
    return cases.build();
  }

  /**
   * The suite or the launch is finished, or the launch is stopped, and has interrupted the step but is not committed
   * yet when the finish of the step arrives. The step finish has read the step in progress and waits for the lock of
   * the launch. It must end as a finish that is sent after the other request has returned: the step gets the status
   * of its own request, the counters move with it, the issue follows the status, the "interrupted" attribute goes.
   * The suite and the launch keep the status the first request gave them (they are not recalculated by a late step
   * finish, EPMRPP-88359).
   */
  @ParameterizedTest(name = "{0}, then {1}, nested finish without launch lock = {2}")
  @MethodSource("lateFinishes")
  void stepFinishThatWaitedEndsAsTheSameRequestsSentSerially(First first, Late late, boolean nestedFlag)
      throws Exception {
    switchNestedFinishWithoutLaunchLock(nestedFlag);

    Map<String, Object> raced = lateFinish(first, late, true, false);
    Map<String, Object> serial = lateFinish(first, late, false, false);

    assertThat(raced).isEqualTo(serial);
    assertThat(raced).containsEntry("step status", late.status).containsEntry("step interrupted attributes", 0)
        .containsEntry("counters that differ from a recount", List.of());
    if (late == Late.PASSED_STEP) {
      assertThat(raced).containsEntry("step issue", "none")
          .containsEntry("step counters", Map.of("statistics$executions$passed", 1, "statistics$executions$total", 1));
    }
    if (late == Late.FAILED_WITH_PRODUCT_BUG) {
      assertThat(raced).containsEntry("step issue", PRODUCT_BUG);
    }
  }

  /**
   * The same for a step that has no parent, against the finish and the stop of the launch.
   */
  @ParameterizedTest
  @EnumSource(value = First.class, names = {"LAUNCH_FINISH", "LAUNCH_STOP"})
  void rootStepFinishThatWaitedEndsAsTheSameRequestsSentSerially(First first) throws Exception {
    for (Late late : Late.values()) {
      Map<String, Object> raced = lateFinish(first, late, true, true);
      Map<String, Object> serial = lateFinish(first, late, false, true);

      assertThat(raced).as("%s then %s", first, late).isEqualTo(serial);
      assertThat(raced).as("%s then %s", first, late).containsEntry("step status", late.status)
          .containsEntry("counters that differ from a recount", List.of());
    }
  }

  /**
   * Runs the first request and the finish of the step, raced in a fixed order or one after the other, in a new
   * launch: a suite with the step and with a second step nobody finishes (or, for a root step, the step next to that
   * suite). Returns everything the two requests may have written.
   */
  private Map<String, Object> lateFinish(First first, Late late, boolean raced, boolean rootStep) throws Exception {
    newLaunch();
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", rootStep ? null : suite, false, true);
    long silentStep = addItem("STEP", suite, false, true);
    insertItems();
    Runnable firstRequest = () -> run(first, suite);

    if (raced) {
      // The first request takes the lock of the launch and then stops at the results row of the step.
      Connection helper = lockResultsRow(step);
      Future<?> firstDone = inBackground(firstRequest);
      awaitWaitingBackends(1);
      Future<?> lateDone = inBackground(() -> finish(step, late));
      awaitWaitingBackends(2);
      assertThat(statusOf(step)).isEqualTo("IN_PROGRESS");
      helper.commit();
      firstDone.get(1, TimeUnit.MINUTES);
      lateDone.get(1, TimeUnit.MINUTES);
    } else {
      firstRequest.run();
      finish(step, late);
    }

    Map<String, Object> state = new LinkedHashMap<>();
    state.put("step status", statusOf(step));
    state.put("step issue", issueOf(step));
    state.put("step interrupted attributes", interruptedAttributes(step));
    state.put("step counters", countersOf(step));
    state.put("silent step status", statusOf(silentStep));
    state.put("silent step issue", issueOf(silentStep));
    state.put("suite status", statusOf(suite));
    state.put("suite counters", countersOf(suite));
    state.put("launch status", launchStatus());
    state.put("launch counters", launchCounters());
    state.put("counters that differ from a recount", countersThatDifferFromLeaves());
    return state;
  }

  private void run(First first, long suite) {
    switch (first) {
      case SUITE_WITHOUT_STATUS -> finish(suite, (String) null);
      case SUITE_FAILED -> finish(suite, FAILED);
      case SUITE_PASSED -> finish(suite, PASSED);
      case LAUNCH_FINISH -> finishLaunch();
      case LAUNCH_STOP -> stopLaunch();
      default -> throw new IllegalArgumentException(first.name());
    }
  }

  /**
   * A retry replaces the step while the finish of the step waits for the lock: the new try is finished with
   * {@code retryOf}, which takes the step out of the launch ({@code retry_of} set, no launch, no path) without
   * touching its status. The step finish must see that: no issue for a retry, no counters, and the item row is not
   * written back as it was read.
   */
  @ParameterizedTest(name = "description in the finish request = {0}")
  @ValueSource(booleans = {true, false})
  void stepReplacedByARetryWhileItsFinishWaitsStaysARetry(boolean withDescription) throws Exception {
    Map<String, Object> raced = retryAgainstFinish(true, withDescription);
    Map<String, Object> serial = retryAgainstFinish(false, withDescription);

    assertThat(raced).isEqualTo(serial);
    assertThat(raced).containsEntry("step is a retry of the new try", true).containsEntry("step launch", "none")
        .containsEntry("step path", "none").containsEntry("step issue", "none")
        .containsEntry("step counters", Map.of()).containsEntry("counters that differ from a recount", List.of());
  }

  private Map<String, Object> retryAgainstFinish(boolean raced, boolean withDescription) throws Exception {
    newLaunch();
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    long newTry = addItem("STEP", suite, false, true);
    insertItems();
    Runnable retry = () -> finishAsRetryOf(newTry, step);
    Runnable stepFinish = () -> finishTestItemHandler.finishTestItem(user, membership, uuid(step),
        finishRq(FAILED, null, withDescription ? "finished late" : null));

    if (raced) {
      // the finish of the new try holds the lock of the launch and stops where it takes the step out of the launch
      Connection helper = lockItemRow(step);
      Future<?> retryDone = inBackground(retry);
      awaitWaitingBackends(1);
      Future<?> stepDone = inBackground(stepFinish);
      awaitWaitingBackends(2);
      helper.commit();
      retryDone.get(1, TimeUnit.MINUTES);
      stepDone.get(1, TimeUnit.MINUTES);
    } else {
      retry.run();
      stepFinish.run();
    }

    Map<String, Object> state = new LinkedHashMap<>();
    state.put("step status", statusOf(step));
    state.put("step is a retry of the new try", Long.valueOf(newTry).equals(
        jdbc.queryForObject("SELECT retry_of FROM test_item WHERE item_id = ?", Long.class, step)));
    state.put("step launch", String.valueOf(orNone(
        jdbc.queryForObject("SELECT launch_id FROM test_item WHERE item_id = ?", Long.class, step))));
    state.put("step path", String.valueOf(orNone(
        jdbc.queryForObject("SELECT CAST(path AS varchar) FROM test_item WHERE item_id = ?", String.class, step))));
    state.put("step issue", issueOf(step));
    state.put("step counters", countersOf(step));
    state.put("new try status", statusOf(newTry));
    state.put("suite counters", countersOf(suite));
    state.put("launch counters", launchCounters());
    state.put("counters that differ from a recount", countersThatDifferFromLeaves());
    return state;
  }

  private static Object orNone(Object value) {
    return value == null ? "none" : value;
  }

  /**
   * Two tries of one test are in progress. The older one is finished as a retry, which makes the newer one the main
   * item with retries ({@code has_retries}), while the finish of the newer one waits for the lock. Status,
   * {@code retry_of} and launch of the newer try stay as they were read; its finish must still not write the item
   * row back as it was read, or the older try is hidden.
   */
  @Test
  void stepThatGotRetriesWhileItsFinishWaitsKeepsThem() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long olderTry = addItem("STEP", suite, false, true);
    long newerTry = addItem("STEP", suite, false, true);
    insertItems();
    jdbc.update("UPDATE test_item SET unique_id = 'same test', start_time = now() - interval '1 minute'"
        + " WHERE item_id = ?", olderTry);
    jdbc.update("UPDATE test_item SET unique_id = 'same test' WHERE item_id = ?", newerTry);

    // the finish of the older try holds the lock of the launch and stops where it marks the newer one
    Connection helper = lockItemRow(newerTry);
    Future<?> retryDone = inBackground(() -> {
      FinishTestItemRQ rq = finishRq(FAILED, null, null);
      rq.setRetry(true);
      finishTestItemHandler.finishTestItem(user, membership, uuid(olderTry), rq);
    });
    awaitWaitingBackends(1);
    Future<?> newerDone = inBackground(() -> finishTestItemHandler.finishTestItem(user, membership, uuid(newerTry),
        finishRq(PASSED, null, "finished while it got a retry")));
    awaitWaitingBackends(2);
    helper.commit();
    retryDone.get(1, TimeUnit.MINUTES);
    newerDone.get(1, TimeUnit.MINUTES);

    assertThat(jdbc.queryForObject("SELECT retry_of FROM test_item WHERE item_id = ?", Long.class, olderTry))
        .isEqualTo(newerTry);
    assertThat(jdbc.queryForObject("SELECT has_retries FROM test_item WHERE item_id = ?", Boolean.class, newerTry))
        .isTrue();
    assertThat(statusOf(newerTry)).isEqualTo(PASSED);
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  /**
   * An attribute of the step is deleted and the step is interrupted while its finish waits for the lock. The finish
   * reads the step again; the attribute it has in memory and that is gone must not break that.
   */
  @Test
  void attributeDeletedWhileTheFinishWaitsDoesNotBreakIt() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    insertItems();
    jdbc.update("INSERT INTO item_attribute (key, value, item_id, system) VALUES ('k', 'v', ?, false)", step);

    Connection launchLock = lockLaunch();
    Future<?> stepDone = inBackground(() -> finish(step, Late.PASSED_STEP));
    awaitWaitingBackends(1);
    // what a stop of the launch and an edit of the item leave, written by the holder of the lock
    try (PreparedStatement statement = launchLock.prepareStatement(
        "WITH a AS (DELETE FROM item_attribute WHERE item_id = ?)"
            + " UPDATE test_item_results SET status = 'INTERRUPTED' WHERE result_id = ?")) {
      statement.setLong(1, step);
      statement.setLong(2, step);
      statement.execute();
    }
    launchLock.commit();
    stepDone.get(1, TimeUnit.MINUTES);

    assertThat(statusOf(step)).isEqualTo(PASSED);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM item_attribute WHERE item_id = ?", Integer.class, step))
        .isZero();
    assertThat(countersOf(step)).isEqualTo(
        Map.of("statistics$executions$passed", 1, "statistics$executions$total", 1));
  }

  /**
   * The finish runs inside a wider transaction that has changed the item before (the way the TMS execution calls it)
   * and loses the race against the suite. The change of the wider transaction is written before the item is read
   * again, so it is kept.
   */
  @Test
  void changeOfAWiderTransactionIsKeptWhenTheItemIsReadAgain() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    insertItems();

    // the suite has interrupted the step and stops at its own item row
    Connection helper = lockItemRow(suite);
    Future<?> suiteDone = inBackground(() -> finish(suite, (String) null));
    awaitWaitingBackends(1);
    Future<?> stepDone = inBackground(() -> new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
      TestItem item = testItemRepository.findById(step).orElseThrow();
      item.setDescription("set by the wider transaction");
      finish(step, Late.PASSED_STEP);
    }));
    awaitWaitingBackends(2);
    helper.commit();
    suiteDone.get(1, TimeUnit.MINUTES);
    stepDone.get(1, TimeUnit.MINUTES);

    assertThat(jdbc.queryForObject("SELECT description FROM test_item WHERE item_id = ?", String.class, step))
        .isEqualTo("set by the wider transaction");
    assertThat(statusOf(step)).isEqualTo(PASSED);
    assertThat(interruptedAttributes(step)).isZero();
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  /**
   * Two late finishes of a step the suite has finished (interrupted, or failed with an issue): both have read it
   * finished, with the "interrupted" attribute, and wait for the lock. The second one works on what the first has
   * committed: both succeed and the result is the one of the two requests sent one after the other.
   */
  @ParameterizedTest(name = "suite finished as {0}: {1} then {2}")
  @MethodSource("pairsOfLateFinishes")
  void secondOfTwoLateFinishesWorksOnWhatTheFirstCommitted(String suiteStatus, Late firstFinish, Late secondFinish)
      throws Exception {
    Map<String, Object> raced = twoLateFinishes(suiteStatus, firstFinish, secondFinish, true);
    Map<String, Object> serial = twoLateFinishes(suiteStatus, firstFinish, secondFinish, false);

    assertThat(raced).isEqualTo(serial);
    assertThat(raced).containsEntry("step status", secondFinish.status)
        .containsEntry("step interrupted attributes", 0)
        .containsEntry("counters that differ from a recount", List.of());
  }

  static Stream<Arguments> pairsOfLateFinishes() {
    Stream.Builder<Arguments> cases = Stream.builder();
    // interrupted without an issue, and failed with a "To Investigate" issue both finishes have read
    for (String suiteStatus : new String[]{null, FAILED}) {
      cases.add(Arguments.of(suiteStatus, Late.FAILED_WITH_PRODUCT_BUG, Late.PASSED_STEP));
      cases.add(Arguments.of(suiteStatus, Late.PASSED_STEP, Late.FAILED_WITH_PRODUCT_BUG));
      cases.add(Arguments.of(suiteStatus, Late.PASSED_STEP, Late.PASSED_STEP));
      cases.add(Arguments.of(suiteStatus, Late.FAILED_STEP, Late.SKIPPED_STEP));
      cases.add(Arguments.of(suiteStatus, Late.FAILED_WITH_PRODUCT_BUG, Late.FAILED_STEP));
    }
    return cases.build();
  }

  private Map<String, Object> twoLateFinishes(String suiteStatus, Late firstFinish, Late secondFinish, boolean raced)
      throws Exception {
    newLaunch();
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    insertItems();
    finish(suite, suiteStatus);
    assertThat(statusOf(step)).isEqualTo(suiteStatus == null ? INTERRUPTED : suiteStatus);

    if (raced) {
      // the lock of the launch is given in the order it was asked for
      Connection launchLock = lockLaunch();
      Future<?> firstDone = inBackground(() -> finish(step, firstFinish));
      awaitWaitingBackends(1);
      Future<?> secondDone = inBackground(() -> finish(step, secondFinish));
      awaitWaitingBackends(2);
      launchLock.commit();
      firstDone.get(1, TimeUnit.MINUTES);
      secondDone.get(1, TimeUnit.MINUTES);
    } else {
      finish(step, firstFinish);
      finish(step, secondFinish);
    }

    Map<String, Object> state = new LinkedHashMap<>();
    state.put("step status", statusOf(step));
    state.put("step issue", issueOf(step));
    state.put("step interrupted attributes", interruptedAttributes(step));
    state.put("step counters", countersOf(step));
    state.put("suite counters", countersOf(suite));
    state.put("launch counters", launchCounters());
    state.put("counters that differ from a recount", countersThatDifferFromLeaves());
    return state;
  }

  /**
   * The step was finished by its suite (failed, with an issue) and is then reopened, as a rerun of the launch does,
   * while a late finish of the step waits for the lock. The finish has read the step finished; it must work on the
   * step as it is now, in progress and without the issue it has read.
   */
  @Test
  void stepReopenedWhileItsLateFinishWaitsIsFinishedAsAStepInProgress() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    insertItems();
    finish(suite, FAILED);
    assertThat(issueOf(step)).isEqualTo(TO_INVESTIGATE);

    Connection launchLock = lockLaunch();
    Future<?> stepDone = inBackground(() -> finish(step, Late.PASSED_STEP));
    awaitWaitingBackends(1);
    // what the rerun leaves of a finished step, written by the holder of the lock
    for (String sql : List.of("DELETE FROM issue WHERE issue_id = ?", "DELETE FROM item_attribute WHERE item_id = ?",
        "DELETE FROM statistics WHERE item_id IN (?, " + suite + ")",
        "UPDATE test_item_results SET status = 'IN_PROGRESS' WHERE result_id = ?")) {
      try (PreparedStatement statement = launchLock.prepareStatement(sql)) {
        statement.setLong(1, step);
        statement.execute();
      }
    }
    try (PreparedStatement statement = launchLock.prepareStatement(
        "DELETE FROM launch_statistics WHERE launch_id = ?")) {
      statement.setLong(1, LAUNCH_ID);
      statement.execute();
    }
    launchLock.commit();
    stepDone.get(1, TimeUnit.MINUTES);

    assertThat(statusOf(step)).isEqualTo(PASSED);
    assertThat(issueOf(step)).isEqualTo("none");
    assertThat(countersOf(step)).isEqualTo(
        Map.of("statistics$executions$passed", 1, "statistics$executions$total", 1));
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  /**
   * Three requests for one step. The suite interrupts it; finish B has read it in progress before that and gets the
   * lock next; finish A reads it after the suite has committed (interrupted, with the attribute) and gets the lock
   * after B. A must work on what B has committed: it must not fail on the attribute B has removed and must not leave
   * the issue of B on a passed step.
   * <p>
   * B is held while it has the lock: it gives the step an issue of the type "product bug", and a helper connection
   * holds the row of that issue type until A has read the step and asked for the lock.
   */
  @Test
  void finishThatReadTheStepInterruptedWorksOnWhatAnotherFinishCommitted() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    insertItems();
    Connection issueTypeRow = helper("SELECT 1 FROM issue_type WHERE locator = 'pb001' AND id > ? FOR UPDATE", 0);

    Connection resultsRow = lockResultsRow(step);
    Future<?> suiteDone = inBackground(() -> finish(suite, (String) null));
    awaitWaitingBackends(1);
    Future<?> finishB = inBackground(() -> finish(step, Late.FAILED_WITH_PRODUCT_BUG));
    awaitWaitingBackends(2);
    resultsRow.commit();
    suiteDone.get(1, TimeUnit.MINUTES);
    awaitWaitingBackends(1);
    assertThat(statusOf(step)).as("B has the lock and waits for the row of the issue type").isEqualTo(INTERRUPTED);
    Future<?> finishA = inBackground(() -> finish(step, Late.PASSED_STEP));
    awaitWaitingBackends(2);
    issueTypeRow.commit();
    finishB.get(1, TimeUnit.MINUTES);
    finishA.get(1, TimeUnit.MINUTES);

    assertThat(statusOf(step)).isEqualTo(PASSED);
    assertThat(issueOf(step)).isEqualTo("none");
    assertThat(interruptedAttributes(step)).isZero();
    assertThat(countersOf(step)).isEqualTo(
        Map.of("statistics$executions$passed", 1, "statistics$executions$total", 1));
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  // ---------------------------------------------------------------------------------------------------------------
  // the analyzer index: after the commit, not under the lock
  // ---------------------------------------------------------------------------------------------------------------

  /**
   * A finish that changes a finished step updates the analyzer index: it asks RabbitMQ management for the list of
   * analyzers, removes the step from the index and indexes it again. None of that may happen in the transaction,
   * which holds the lock of the launch: every call must see the new status of the step as committed, and no call is
   * made by the thread of the request.
   */
  @ParameterizedTest
  @CsvSource({"SUITE_WITHOUT_STATUS, FAILED_STEP", "SUITE_WITHOUT_STATUS, FAILED_WITH_PRODUCT_BUG",
      "SUITE_WITHOUT_STATUS, SKIPPED_STEP", "SUITE_FAILED, PASSED_STEP", "SUITE_FAILED, SKIPPED_STEP"})
  void analyzerIsCalledAfterTheCommitByAnotherThread(First first, Late late) throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    insertItems();
    run(first, suite);
    awaitIndexTasks();
    Queue<String> calls = recordAnalyzerCalls(step);

    finish(step, late);
    awaitIndexTasks();

    assertThat(calls).isNotEmpty().allSatisfy(call -> assertThat(call).isEqualTo(
        "other thread, " + (late.issueType == null ? late.status : late.issueType)));
  }

  /**
   * The same for a step the suite has left with the status the late finish asks for: no status strategy runs, the
   * finish itself removes the old issue of the step from the index.
   */
  @Test
  void analyzerIsCalledAfterTheCommitWhenTheStatusStays() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    insertItems();
    finish(suite, FAILED);
    assertThat(statusOf(step)).isEqualTo(FAILED);
    awaitIndexTasks();
    Queue<String> calls = recordAnalyzerCalls(step);

    finish(step, Late.FAILED_WITH_PRODUCT_BUG);
    awaitIndexTasks();

    assertThat(issueOf(step)).isEqualTo(PRODUCT_BUG);
    assertThat(calls).isNotEmpty().allSatisfy(call -> assertThat(call).isEqualTo("other thread, " + PRODUCT_BUG));
  }

  /**
   * What reaches the analyzer for a step with an error log, with one analyzer attached. A late FAILED finish: the
   * step is removed once (the finish and its status strategy do not both remove it) and indexed after that. A late
   * PASSED finish of a step with an issue: removed, not indexed. Nothing is sent by the thread of the request.
   */
  @ParameterizedTest
  @CsvSource({"SUITE_WITHOUT_STATUS, FAILED_STEP, true", "SUITE_FAILED, FAILED_WITH_PRODUCT_BUG, true",
      "SUITE_FAILED, PASSED_STEP, false"})
  void stepIsRemovedFromTheIndexAndThenIndexedAfterTheCommit(First first, Late late, boolean indexed)
      throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    insertItems();
    jdbc.update("INSERT INTO log (id, uuid, log_time, log_message, item_id, last_modified, log_level, project_id)"
        + " VALUES (?, ?, now(), 'java.lang.AssertionError: late', ?, now(), 40000, ?)", step, "lf-log-" + step, step,
        PROJECT_ID);
    run(first, suite);
    awaitIndexTasks();
    ExchangeInfo analyzer = new ExchangeInfo();
    analyzer.setName("analyzer");
    analyzer.setArguments(Map.of("analyzer", "analyzer", "analyzer_index", true, "analyzer_priority", 1));
    when(rabbitClient.getExchanges(anyString())).thenReturn(List.of(analyzer));
    Queue<String> sent = new ConcurrentLinkedQueue<>();
    Thread request = Thread.currentThread();
    doAnswer(call -> sent.add((Thread.currentThread() == request ? "request: " : "") + call.getArgument(1)))
        .when(analyzerRabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class));

    finish(step, late);
    awaitIndexTasks();

    List<String> routes = new ArrayList<>(sent);
    assertThat(routes).filteredOn("item_remove"::equals).hasSize(1);
    assertThat(routes).noneMatch(route -> route.startsWith("request: "));
    if (indexed) {
      assertThat(routes.subList(routes.indexOf("item_remove"), routes.size())).contains("index");
    } else {
      assertThat(routes).doesNotContain("index");
    }
  }

  /**
   * A late SKIPPED finish in a launch without the attribute "skippedIssue": the status strategy drops the issue of
   * the step and asks for its removal from the index, then the finish gives the step the issue of the request and
   * {@code IssueResolvedEvent} indexes it, in another task. Here the removal is the slower of the two: its message
   * is held until the event has sent its index. The step has an issue, so it must not end removed: the last message
   * for it is an index.
   */
  @Test
  void removalSlowerThanTheIndexOfTheEventDoesNotLeaveTheStepOutOfTheIndex() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    insertItems();
    jdbc.update("INSERT INTO log (id, uuid, log_time, log_message, item_id, last_modified, log_level, project_id)"
        + " VALUES (?, ?, now(), 'java.lang.AssertionError: late', ?, now(), 40000, ?)", step, "lf-log-" + step, step,
        PROJECT_ID);
    finish(suite, FAILED);
    awaitIndexTasks();
    ExchangeInfo analyzer = new ExchangeInfo();
    analyzer.setName("analyzer");
    analyzer.setArguments(Map.of("analyzer", "analyzer", "analyzer_index", true, "analyzer_priority", 1));
    when(rabbitClient.getExchanges(anyString())).thenReturn(List.of(analyzer));
    Queue<String> sent = new ConcurrentLinkedQueue<>();
    CountDownLatch indexSent = new CountDownLatch(1);
    doAnswer(call -> {
      String route = call.getArgument(1);
      if ("item_remove".equals(route)) {
        indexSent.await(10, TimeUnit.SECONDS);
      }
      sent.add(route);
      if ("index".equals(route)) {
        indexSent.countDown();
      }
      return null;
    }).when(analyzerRabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class));

    finish(step, Late.SKIPPED_STEP);
    awaitIndexTasks();

    assertThat(statusOf(step)).isEqualTo(SKIPPED);
    assertThat(issueOf(step)).isEqualTo(TO_INVESTIGATE);
    List<String> routes = new ArrayList<>(sent);
    assertThat(routes).contains("item_remove");
    assertThat(routes.get(routes.size() - 1)).isEqualTo("index");
  }

  /**
   * A finish whose transaction is rolled back has changed nothing, so the index must not be touched.
   */
  @Test
  void analyzerIsNotCalledWhenTheFinishIsRolledBack() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    insertItems();
    finish(suite, (String) null);
    awaitIndexTasks();
    Queue<String> calls = recordAnalyzerCalls(step);

    new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
      finish(step, Late.FAILED_STEP);
      transaction.setRollbackOnly();
    });
    awaitIndexTasks();

    assertThat(statusOf(step)).isEqualTo(INTERRUPTED);
    assertThat(calls).isEmpty();
  }

  /**
   * The index is updated after the commit, so an analyzer that is not available cannot fail a finish any more: the
   * failure is logged and the step is finished. Before, the late finish answered 500 and was rolled back.
   */
  @ParameterizedTest
  @CsvSource({"SUITE_WITHOUT_STATUS, FAILED_STEP", "SUITE_WITHOUT_STATUS, SKIPPED_STEP", "SUITE_FAILED, FAILED_STEP",
      "SUITE_FAILED, PASSED_STEP"})
  void finishDoesNotFailWithTheAnalyzerDown(First first, Late late) throws Exception {
    when(rabbitClient.getExchanges(anyString())).thenThrow(
        new IllegalStateException("analyzer exchanges not available"));

    String serial = outcomeOfLateFinish(first, late, false);
    String statusAfterSerial = statusOf(lastStep);
    String raced = outcomeOfLateFinish(first, late, true);
    String statusAfterRace = statusOf(lastStep);
    String normal = outcomeOfLateFinish(null, late, false);
    awaitIndexTasks();

    verify(rabbitClient, atLeastOnce()).getExchanges(anyString());
    assertThat(List.of(serial, raced, normal)).containsOnly("ok");
    assertThat(List.of(statusAfterSerial, statusAfterRace)).containsOnly(late.status);
  }

  /**
   * The status edit of the UI goes through the same strategies: with the analyzer down it answered 500, now the edit
   * is stored and the failure is logged.
   */
  @Test
  void statusEditDoesNotFailWithTheAnalyzerDown() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    insertItems();
    finish(step, FAILED);
    finish(suite, (String) null);
    awaitIndexTasks();
    when(rabbitClient.getExchanges(anyString())).thenThrow(
        new IllegalStateException("analyzer exchanges not available"));
    UpdateTestItemRQ rq = new UpdateTestItemRQ();
    rq.setStatus(PASSED);

    String outcome = outcome(() -> new TransactionTemplate(transactionManager).executeWithoutResult(
        transaction -> updateTestItemHandler.updateTestItem(membership, step, rq, user)));
    awaitIndexTasks();

    assertThat(outcome).isEqualTo("ok");
    assertThat(statusOf(step)).isEqualTo(PASSED);
    assertThat(issueOf(step)).isEqualTo("none");
    verify(rabbitClient, atLeastOnce()).getExchanges(anyString());
  }

  /**
   * Records every request for the list of analyzers: which thread sends it, and what another connection sees of the
   * step at that moment, that is what is committed: the issue type if the step has an issue with a type other than
   * "To Investigate", the status otherwise.
   */
  private Queue<String> recordAnalyzerCalls(long step) {
    Queue<String> calls = new ConcurrentLinkedQueue<>();
    Thread request = Thread.currentThread();
    when(rabbitClient.getExchanges(anyString())).thenAnswer(call -> {
      String committed;
      try (Connection connection = dataSource.getConnection();
          PreparedStatement statement = connection.prepareStatement(
              "SELECT COALESCE(NULLIF(lower(it.locator), 'ti001'), CAST(tir.status AS varchar))"
                  + " FROM test_item_results tir LEFT JOIN issue i ON i.issue_id = tir.result_id"
                  + " LEFT JOIN issue_type it ON it.id = i.issue_type WHERE tir.result_id = ?")) {
        statement.setLong(1, step);
        try (ResultSet row = statement.executeQuery()) {
          row.next();
          committed = row.getString(1);
        }
      }
      calls.add((Thread.currentThread() == request ? "thread of the request, " : "other thread, ") + committed);
      return List.of();
    });
    return calls;
  }

  /**
   * Waits until the executor that updates the index after a commit and the executor of the item events (it indexes
   * for {@code IssueResolvedEvent}) have nothing to do.
   */
  private void awaitIndexTasks() throws InterruptedException {
    awaitIdle(itemIndexExecutor);
    awaitIdle(eventListenerExecutor);
    awaitIdle(itemIndexExecutor);
  }

  private static void awaitIdle(TaskExecutor executor) throws InterruptedException {
    ThreadPoolExecutor pool = ((ThreadPoolTaskExecutor) executor).getThreadPoolExecutor();
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    int idle = 0;
    while (idle < 3) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The executor of the index updates is still busy");
      }
      idle = pool.getActiveCount() == 0 && pool.getQueue().isEmpty() ? idle + 1 : 0;
      Thread.sleep(10);
    }
  }

  private String outcomeOfLateFinish(First first, Late late, boolean raced) throws Exception {
    newLaunch();
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    lastStep = step;
    insertItems();
    if (first == null) {
      return outcome(() -> finish(step, late));
    }
    if (!raced) {
      run(first, suite);
      return outcome(() -> finish(step, late));
    }
    Connection helper = lockResultsRow(step);
    Future<?> firstDone = inBackground(() -> run(first, suite));
    awaitWaitingBackends(1);
    Future<String> lateDone = CompletableFuture.supplyAsync(() -> outcome(() -> finish(step, late)), background);
    awaitWaitingBackends(2);
    helper.commit();
    firstDone.get(1, TimeUnit.MINUTES);
    return lateDone.get(1, TimeUnit.MINUTES);
  }

  private static String outcome(Runnable task) {
    try {
      task.run();
      return "ok";
    } catch (RuntimeException e) {
      return e.getClass().getSimpleName() + ": " + e.getMessage();
    }
  }

  // ---------------------------------------------------------------------------------------------------------------
  // statements of the normal finish
  // ---------------------------------------------------------------------------------------------------------------

  /**
   * The second look at the step must cost the normal finish nothing: a step in progress that nobody else has touched
   * sends exactly the statements it sent before, in all and while it holds the lock of the launch. The state of the
   * step is read by the statement that reads the state of the parent anyway. A step without a parent had no such
   * statement: it sends one more.
   */
  @Test
  void normalFinishSendsNoMoreStatementsThanBefore() {
    long suite = addItem("SUITE", null, true, true);
    long passedStep = addItem("STEP", suite, false, true);
    long failedStep = addItem("STEP", suite, false, true);
    long failedWithIssue = addItem("STEP", suite, false, true);
    long skippedStep = addItem("STEP", suite, false, true);
    long rootStep = addItem("STEP", null, false, true);
    insertItems();

    List<String> passed = statementsOf(() -> finish(passedStep, Late.PASSED_STEP));
    List<String> failed = statementsOf(() -> finish(failedStep, Late.FAILED_STEP));
    List<String> withIssue = statementsOf(() -> finish(failedWithIssue, Late.FAILED_WITH_PRODUCT_BUG));
    List<String> skipped = statementsOf(() -> finish(skippedStep, Late.SKIPPED_STEP));
    List<String> root = statementsOf(() -> finish(rootStep, Late.PASSED_STEP));

    assertStatements("passed", passed, PASSED_STATEMENTS, PASSED_UNDER_LOCK);
    assertStatements("failed", failed, FAILED_STATEMENTS, FAILED_UNDER_LOCK);
    assertStatements("failed with an issue", withIssue, FAILED_WITH_ISSUE_STATEMENTS, FAILED_WITH_ISSUE_UNDER_LOCK);
    assertStatements("skipped", skipped, SKIPPED_STATEMENTS, SKIPPED_UNDER_LOCK);
    assertStatements("root", root, ROOT_STATEMENTS, ROOT_UNDER_LOCK);
    for (List<String> list : List.of(passed, failed, withIssue, skipped, root)) {
      assertThat(list.stream().filter(s -> s.contains(LAUNCH_LOCK))).as("%s", list).hasSize(1);
    }
  }

  /**
   * What the second look costs a late finish: a step its suite has interrupted is finished as PASSED afterwards.
   * Such a step is read again under the lock of the launch. The price is the same with and without attributes of its
   * own: the attributes come with one statement.
   */
  @ParameterizedTest(name = "attributes of the step = {0}")
  @ValueSource(ints = {0, 3})
  void lateFinishOfAFinishedStepReadsItAgainWithAFixedNumberOfStatements(int attributes) {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    insertItems();
    for (int i = 0; i < attributes; i++) {
      jdbc.update("INSERT INTO item_attribute (key, value, item_id, system) VALUES (?, 'v', ?, false)", "k" + i,
          step);
    }
    finish(suite, (String) null);

    List<String> late = statementsOf(() -> finish(step, Late.PASSED_STEP));

    assertStatements("late finish, " + attributes + " attributes", late, LATE_STATEMENTS, LATE_UNDER_LOCK);
    assertThat(statusOf(step)).isEqualTo(PASSED);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM item_attribute WHERE item_id = ?", Integer.class, step))
        .isEqualTo(attributes);
  }

  // 16 / 10 before the fix: the item and its parameters are read once more, two statements under the lock.
  private static final int LATE_STATEMENTS = 18;
  private static final int LATE_UNDER_LOCK = 12;

  // Measured on the code before the fix (perf/opt e87990046), all statements / after the lock of the launch.
  private static final int PASSED_STATEMENTS = 9;
  private static final int PASSED_UNDER_LOCK = 3;
  private static final int FAILED_STATEMENTS = 12;
  private static final int FAILED_UNDER_LOCK = 5;
  private static final int FAILED_WITH_ISSUE_STATEMENTS = 12;
  private static final int FAILED_WITH_ISSUE_UNDER_LOCK = 5;
  private static final int SKIPPED_STATEMENTS = 12;
  private static final int SKIPPED_UNDER_LOCK = 5;
  // A step without a parent: 8 / 2 before the fix. It read no parent, so the second look is a statement more.
  private static final int ROOT_STATEMENTS = 9;
  private static final int ROOT_UNDER_LOCK = 3;

  private static void assertStatements(String name, List<String> statements, int all, int underLock) {
    assertThat(statements).as("%s: %s", name, statements).hasSize(all);
    assertThat(afterLock(statements)).as("%s, under the lock: %s", name, statements).hasSize(underLock);
  }

  private static List<String> afterLock(List<String> statements) {
    for (int i = 0; i < statements.size(); i++) {
      if (statements.get(i).contains(LAUNCH_LOCK)) {
        return statements.subList(i + 1, statements.size());
      }
    }
    throw new AssertionError("No lock of the launch in " + statements);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // random order
  // ---------------------------------------------------------------------------------------------------------------

  /**
   * Suites are finished, without a status, as FAILED and as PASSED, while their steps are finished as passed, failed
   * (with and without an issue in the request) and skipped.
   */
  @Test
  void suitesFinishedWhileTheirStepsFinish() throws Exception {
    for (int round = 0; round < 3; round++) {
      newLaunch();
      final int suites = 30;
      final int stepsPerSuite = 8;
      Map<Long, Late> requested = new HashMap<>();
      List<Runnable> tasks = new ArrayList<>();
      String[] suiteStatuses = {null, FAILED, PASSED};
      for (int s = 0; s < suites; s++) {
        long suite = addItem("SUITE", null, true, true);
        String suiteStatus = suiteStatuses[s % suiteStatuses.length];
        for (int i = 0; i < stepsPerSuite; i++) {
          long step = addItem("STEP", suite, false, true);
          Late late = Late.values()[(s + i) % Late.values().length];
          requested.put(step, late);
          tasks.add(() -> finish(step, late));
          if (i == stepsPerSuite / 2 - 1) {
            tasks.add(() -> finish(suite, suiteStatus));
          }
        }
      }
      insertItems();

      assertThat(runInParallel(tasks, THREADS)).as("round %s", round).isEmpty();

      assertEveryStepIsAsItsOwnFinishLeftIt(requested, "round " + round);
    }
  }

  /**
   * The launch is finished while its steps are being finished.
   */
  @Test
  void launchFinishedWhileItsStepsFinish() throws Exception {
    stepsFinishWhile(this::finishLaunch);
  }

  /**
   * The launch is stopped while its steps are being finished.
   */
  @Test
  void launchStoppedWhileItsStepsFinish() throws Exception {
    stepsFinishWhile(this::stopLaunch);
  }

  private void stepsFinishWhile(Runnable launchOperation) throws Exception {
    for (int round = 0; round < 12; round++) {
      newLaunch();
      final int suites = 4;
      final int stepsPerSuite = 16;
      Map<Long, Late> requested = new HashMap<>();
      List<Runnable> tasks = new ArrayList<>();
      for (int s = 0; s < suites; s++) {
        long suite = addItem("SUITE", null, true, true);
        for (int i = 0; i < stepsPerSuite; i++) {
          long step = addItem("STEP", suite, false, true);
          Late late = Late.values()[(s + i) % Late.values().length];
          requested.put(step, late);
          tasks.add(() -> finish(step, late));
        }
      }
      insertItems();
      Collections.shuffle(tasks, new Random(round));
      tasks.add(tasks.size() / 3, launchOperation);

      assertThat(runInParallel(tasks, THREADS)).as("round %s", round).isEmpty();

      assertEveryStepIsAsItsOwnFinishLeftIt(requested, "round " + round);
    }
  }

  /**
   * Each step is finished by two requests with different statuses at the same time, as a client does that repeats a
   * request with another result. One of the two is the last; the step, its issue and the counters must agree with
   * each other whichever it is.
   */
  @Test
  void twoFinishesOfOneStepWithDifferentStatuses() throws Exception {
    for (int round = 0; round < 3; round++) {
      newLaunch();
      List<Long> steps = new ArrayList<>();
      List<Runnable> tasks = new ArrayList<>();
      long suite = addItem("SUITE", null, true, true);
      for (int i = 0; i < 80; i++) {
        long step = addItem("STEP", suite, false, true);
        steps.add(step);
        Late one = Late.values()[i % Late.values().length];
        Late other = Late.values()[(i + 1 + i / 4 % 3) % Late.values().length];
        tasks.add(() -> finish(step, one));
        tasks.add(() -> finish(step, other));
      }
      insertItems();

      assertThat(runInParallel(tasks, THREADS)).as("round %s", round).isEmpty();

      assertStepsIssuesAndCountersAgree(steps, "round " + round);
    }
  }

  /**
   * The same while the suite of the steps is finished: a step may be interrupted by the suite and then finished by
   * two requests that both have read it interrupted.
   */
  @Test
  void twoFinishesOfOneStepWhileTheSuiteIsFinished() throws Exception {
    for (int round = 0; round < 3; round++) {
      newLaunch();
      List<Long> steps = new ArrayList<>();
      List<Runnable> tasks = new ArrayList<>();
      for (int s = 0; s < 20; s++) {
        long suite = addItem("SUITE", null, true, true);
        tasks.add(() -> finish(suite, (String) null));
        for (int i = 0; i < 6; i++) {
          long step = addItem("STEP", suite, false, true);
          steps.add(step);
          Late one = Late.values()[(s + i) % Late.values().length];
          Late other = Late.values()[(s + i + 1 + i % 3) % Late.values().length];
          tasks.add(() -> finish(step, one));
          tasks.add(() -> finish(step, other));
        }
      }
      insertItems();

      assertThat(runInParallel(tasks, THREADS)).as("round %s", round).isEmpty();

      assertStepsIssuesAndCountersAgree(steps, "round " + round);
    }
  }

  /**
   * Steps are finished while a new try of each of them is finished as its retry. Whichever comes first, the step ends
   * as a retry outside the launch, is not counted, and the counters are a recount of what is left in the launch.
   */
  @Test
  void retriesFinishedWhileTheStepsTheyReplaceFinish() throws Exception {
    for (int round = 0; round < 3; round++) {
      newLaunch();
      Map<Long, Long> newTryByStep = new HashMap<>();
      List<Runnable> tasks = new ArrayList<>();
      for (int s = 0; s < 8; s++) {
        long suite = addItem("SUITE", null, true, true);
        for (int i = 0; i < 10; i++) {
          long step = addItem("STEP", suite, false, true);
          long newTry = addItem("STEP", suite, false, true);
          newTryByStep.put(step, newTry);
          String status = i % 2 == 0 ? FAILED : PASSED;
          String description = i % 3 == 0 ? null : "finished while it was replaced";
          tasks.add(() -> finishTestItemHandler.finishTestItem(user, membership, uuid(step),
              finishRq(status, null, description)));
          tasks.add(() -> finishAsRetryOf(newTry, step));
        }
      }
      insertItems();

      assertThat(runInParallel(tasks, THREADS)).as("round %s", round).isEmpty();

      List<Map<String, Object>> notRetries = jdbc.queryForList("SELECT item_id, retry_of, launch_id,"
          + " CAST(path AS varchar) AS path FROM test_item WHERE item_id = ANY(?)"
          + " AND (retry_of IS NULL OR launch_id IS NOT NULL OR path IS NOT NULL)",
          (Object) newTryByStep.keySet().toArray(new Long[0]));
      assertThat(notRetries).as("round %s: replaced steps that are not retries", round).isEmpty();
      newTryByStep.forEach((step, newTry) -> assertThat(
          jdbc.queryForObject("SELECT retry_of FROM test_item WHERE item_id = ?", Long.class, step)).isEqualTo(
          newTry));
      assertThat(jdbc.queryForObject("SELECT count(*) FROM statistics WHERE item_id = ANY(?)", Integer.class,
          (Object) newTryByStep.keySet().toArray(new Long[0]))).as("round %s: counters of retries", round).isZero();
      assertThat(countersThatDifferFromLeaves()).as("round %s", round).isEmpty();
      assertThat(launchCounters()).as("round %s", round).containsEntry("statistics$executions$total", 80)
          .containsEntry("statistics$executions$passed", 80);
    }
  }

  /**
   * After a race in which every step was finished by its own request: the step has the status of that request, the
   * issue that status and the request give, no "interrupted" attribute; and every counter is a recount of the rows.
   */
  private void assertEveryStepIsAsItsOwnFinishLeftIt(Map<Long, Late> requested, String round) {
    Map<Long, String> statuses = new HashMap<>();
    Map<Long, String> issues = new HashMap<>();
    readStepsAndIssues(statuses, issues);
    List<String> wrong = new ArrayList<>();
    requested.forEach((step, late) -> {
      String expectedIssue = PASSED.equals(late.status) ? "none"
          : late.issueType != null ? late.issueType : TO_INVESTIGATE;
      if (!late.status.equals(statuses.get(step)) || !expectedIssue.equals(issues.get(step))) {
        wrong.add(step + " requested " + late + " is " + statuses.get(step) + " with issue " + issues.get(step));
      }
    });
    assertThat(wrong).as("%s: steps that differ from their own finish request", round).isEmpty();
    assertThat(stepsWithInterruptedAttribute()).as("%s: steps with the interrupted attribute", round).isEmpty();
    assertCountersAreARecount(round);
  }

  /**
   * After a race with several finishes of one step: the status is a final one, a passed step has no issue, a failed
   * or skipped one has exactly its issue, no "interrupted" attribute is left and every counter is a recount.
   */
  private void assertStepsIssuesAndCountersAgree(List<Long> steps, String round) {
    Map<Long, String> statuses = new HashMap<>();
    Map<Long, String> issues = new HashMap<>();
    readStepsAndIssues(statuses, issues);
    List<String> wrong = new ArrayList<>();
    for (Long step : steps) {
      String status = statuses.get(step);
      boolean hasIssue = !"none".equals(issues.get(step));
      if (!List.of(PASSED, FAILED, SKIPPED).contains(status) || PASSED.equals(status) == hasIssue) {
        wrong.add(step + " is " + status + " with issue " + issues.get(step));
      }
    }
    assertThat(wrong).as("%s: steps whose issue does not fit their status", round).isEmpty();
    assertThat(stepsWithInterruptedAttribute()).as("%s: steps with the interrupted attribute", round).isEmpty();
    assertCountersAreARecount(round);
  }

  private void assertCountersAreARecount(String round) {
    assertThat(countersThatDifferFromLeaves()).as("%s: counters that differ from a recount", round).isEmpty();
    assertThat(leavesNotCountedOnce()).as("%s: steps not counted once", round).isEmpty();
  }

  private void readStepsAndIssues(Map<Long, String> statuses, Map<Long, String> issues) {
    jdbc.query("SELECT ti.item_id, CAST(tir.status AS varchar), it.locator FROM test_item ti"
        + " JOIN test_item_results tir ON tir.result_id = ti.item_id"
        + " LEFT JOIN issue i ON i.issue_id = ti.item_id LEFT JOIN issue_type it ON it.id = i.issue_type"
        + " WHERE ti.item_id BETWEEN ? AND ? AND NOT ti.has_children", rs -> {
          statuses.put(rs.getLong(1), rs.getString(2));
          issues.put(rs.getLong(1), rs.getString(3) == null ? "none" : rs.getString(3).toLowerCase());
        }, FIRST_ITEM_ID, LAST_ITEM_ID);
  }

  private List<Long> stepsWithInterruptedAttribute() {
    return jdbc.queryForList("SELECT ia.item_id FROM item_attribute ia JOIN test_item ti ON ti.item_id = ia.item_id"
        + " WHERE ti.item_id BETWEEN ? AND ? AND NOT ti.has_children AND ia.key = 'status'"
        + " AND ia.value = 'interrupted'", Long.class, FIRST_ITEM_ID, LAST_ITEM_ID);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // requests
  // ---------------------------------------------------------------------------------------------------------------

  private void switchNestedFinishWithoutLaunchLock(boolean on) {
    // read from the environment on every call; cleared after the test
    System.setProperty(ItemFinishLock.ENABLED_PROPERTY, String.valueOf(on));
  }

  private void finish(long itemId, Late late) {
    finishTestItemHandler.finishTestItem(user, membership, uuid(itemId), finishRq(late.status, late.issueType, null));
  }

  private void finish(long itemId, String status) {
    finishTestItemHandler.finishTestItem(user, membership, uuid(itemId), finishRq(status, null, null));
  }

  private void finishAsRetryOf(long newTry, long previousTry) {
    FinishTestItemRQ rq = finishRq(PASSED, null, null);
    rq.setRetry(true);
    rq.setRetryOf(uuid(previousTry));
    finishTestItemHandler.finishTestItem(user, membership, uuid(newTry), rq);
  }

  private static FinishTestItemRQ finishRq(String status, String issueType, String description) {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid(LAUNCH_UUID);
    rq.setEndTime(Instant.now());
    rq.setStatus(status);
    rq.setDescription(description);
    if (issueType != null) {
      Issue issue = new Issue();
      issue.setIssueType(issueType);
      rq.setIssue(issue);
    }
    return rq;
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

  private static List<String> statementsOf(Runnable task) {
    try (SqlStatements statements = SqlStatements.capture()) {
      task.run();
      return statements.list();
    }
  }

  private Future<?> inBackground(Runnable task) {
    return CompletableFuture.runAsync(task, background);
  }

  /**
   * Opens a transaction that holds the results row of the item. A finish of the parent or of the launch and a stop
   * take the lock of the launch first and then wait for this row.
   */
  private Connection lockResultsRow(long itemId) throws SQLException {
    return helper("SELECT 1 FROM test_item_results WHERE result_id = ? FOR NO KEY UPDATE", itemId);
  }

  /**
   * Opens a transaction that holds the {@code test_item} row of the item, as an edit of the item would.
   */
  private Connection lockItemRow(long itemId) throws SQLException {
    return helper("SELECT 1 FROM test_item WHERE item_id = ? FOR NO KEY UPDATE", itemId);
  }

  /**
   * Opens a transaction that holds the lock of the launch.
   */
  private Connection lockLaunch() throws SQLException {
    return helper("SELECT pg_advisory_xact_lock(?)", LAUNCH_ID);
  }

  private Connection helper(String sql, long id) throws SQLException {
    Connection connection = dataSource.getConnection();
    helpers.add(connection);
    connection.setAutoCommit(false);
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setLong(1, id);
      statement.execute();
    }
    return connection;
  }

  /**
   * Waits until exactly so many sessions wait for a lock: the parked transactions have reached their point.
   */
  private void awaitWaitingBackends(int expected) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    Integer waiting = null;
    while (System.nanoTime() < deadline) {
      waiting = jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database()"
          + " AND wait_event_type = 'Lock'", Integer.class);
      if (waiting != null && waiting == expected) {
        return;
      }
      Thread.sleep(20);
    }
    throw new AssertionError("Sessions waiting for a lock: " + waiting + ", expected " + expected);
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

  // ---------------------------------------------------------------------------------------------------------------
  // rows
  // ---------------------------------------------------------------------------------------------------------------

  private long addItem(String type, Long parentId, boolean hasChildren, boolean hasStats) {
    long id = nextItemId++;
    String path = parentId == null ? String.valueOf(id) : paths.get(parentId) + "." + id;
    paths.put(id, path);
    itemRows.add(new Object[]{id, uuid(id), type + " " + id, type, path, hasChildren, false, hasStats, parentId,
        null, LAUNCH_ID});
    return id;
  }

  private void insertItems() {
    jdbc.batchUpdate("INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path,"
        + " has_children, has_retries, has_stats, parent_id, retry_of, launch_id, test_case_hash)"
        + " VALUES (?, ?, ?, CAST(? AS test_item_type_enum), now(), now(), CAST(? AS ltree), ?, ?, ?, ?, ?, ?, 1)",
        itemRows);
    jdbc.update("INSERT INTO test_item_results (result_id, status) SELECT item_id, 'IN_PROGRESS' FROM test_item"
        + " WHERE launch_id = ?", LAUNCH_ID);
  }

  private static String uuid(long itemId) {
    return "lf-" + itemId;
  }

  private String statusOf(long itemId) {
    return jdbc.queryForObject("SELECT CAST(status AS varchar) FROM test_item_results WHERE result_id = ?",
        String.class, itemId);
  }

  private String launchStatus() {
    return jdbc.queryForObject("SELECT CAST(status AS varchar) FROM launch WHERE id = ?", String.class, LAUNCH_ID);
  }

  /**
   * The locator of the issue type of the item, "none" without an issue.
   */
  private String issueOf(long itemId) {
    List<String> locators = jdbc.queryForList("SELECT lower(it.locator) FROM issue i"
        + " JOIN issue_type it ON it.id = i.issue_type WHERE i.issue_id = ?", String.class, itemId);
    return locators.isEmpty() ? "none" : locators.get(0);
  }

  private Integer interruptedAttributes(long itemId) {
    return jdbc.queryForObject("SELECT count(*) FROM item_attribute WHERE item_id = ? AND key = 'status'"
        + " AND value = 'interrupted'", Integer.class, itemId);
  }

  private Map<String, Integer> countersOf(long itemId) {
    Map<String, Integer> counters = new TreeMap<>();
    jdbc.query("SELECT sf.name, s.s_counter FROM statistics s"
        + " JOIN statistics_field sf ON sf.sf_id = s.statistics_field_id"
        + " WHERE s.item_id = ? AND s.s_counter <> 0", rs -> {
          counters.put(rs.getString(1), rs.getInt(2));
        }, itemId);
    return counters;
  }

  private Map<String, Integer> launchCounters() {
    Map<String, Integer> counters = new TreeMap<>();
    jdbc.query("SELECT sf.name, ls.s_counter FROM launch_statistics ls"
        + " JOIN statistics_field sf ON sf.sf_id = ls.statistics_field_id"
        + " WHERE ls.launch_id = ? AND ls.s_counter <> 0", rs -> {
          counters.put(rs.getString(1), rs.getInt(2));
        }, LAUNCH_ID);
    return counters;
  }

  /**
   * Compares the counters of every item of the launch and of the launch itself with a count of the finished leaves
   * below it, by status and issue type. Empty when they agree.
   */
  private List<String> countersThatDifferFromLeaves() {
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
        ORDER BY 1, 2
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
        ORDER BY 1
        """, LAUNCH_ID, LAUNCH_ID));
    // without the ids, which differ from launch to launch
    return differences.stream().map(row -> (row.containsKey("launch_field") ? "launch " + row.get("launch_field")
        : "item " + row.get("name")) + " expected " + row.get("expected") + " actual " + row.get("actual")).toList();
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
}
