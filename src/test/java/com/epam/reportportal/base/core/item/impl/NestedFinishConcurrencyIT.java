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
import com.epam.reportportal.base.core.item.impl.status.ItemFinishLock;
import com.epam.reportportal.base.core.launch.FinishLaunchHandler;
import com.epam.reportportal.base.core.launch.StopLaunchHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.reporting.FinishExecutionRQ;
import com.epam.reportportal.base.reporting.FinishTestItemRQ;
import com.epam.reportportal.base.reporting.ItemAttributesRQ;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A nested step (an item without statistics and children) is finished without the advisory lock of the launch, see
 * {@link com.epam.reportportal.base.core.item.impl.status.ItemFinishLock}. The tests run such finishes against the
 * transactions that do hold the lock and may write the same rows: the finish of a parent, of the launch, a stop, a
 * repeated finish.
 * <p>
 * Every finish runs in its own committed transaction, so the tests run without the test-managed transaction, on
 * committed data they insert with SQL and remove afterwards.
 * <p>
 * The first group fixes the interleaving: a helper connection holds a row lock one transaction needs late, which
 * parks that transaction at a known point while the other one runs. The second group runs many finishes at random and
 * checks what holds in every serial order.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class NestedFinishConcurrencyIT extends BaseMvcTest {

  private static final long PROJECT_ID = 1L;
  private static final long LAUNCH_ID = 9_800_001L;
  private static final long FIRST_ITEM_ID = 98_000_000L;
  private static final long LAST_ITEM_ID = 98_999_999L;
  private static final String LAUNCH_NAME = "nested finish concurrency";
  private static final String LAUNCH_UUID = "nf-launch";
  private static final String DEADLOCK_DETECTED = "40P01";
  private static final int THREADS = 32;

  private static final String IN_PROGRESS = "IN_PROGRESS";
  private static final String PASSED = "PASSED";
  private static final String FAILED = "FAILED";
  private static final String INTERRUPTED = "INTERRUPTED";

  private static final String LAUNCH_LOCK = "pg_advisory_xact_lock";
  private static final String SAVEPOINT = "SAVEPOINT rp_leaf_finish";
  private static final String SAVEPOINT_RELEASE = "RELEASE SAVEPOINT rp_leaf_finish";
  private static final String SAVEPOINT_ROLLBACK = "ROLLBACK TO SAVEPOINT rp_leaf_finish";

  @Autowired
  private FinishTestItemHandler finishTestItemHandler;

  @Autowired
  private FinishLaunchHandler finishLaunchHandler;

  @Autowired
  private StopLaunchHandler stopLaunchHandler;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private DataSource dataSource;

  @Autowired
  private ItemFinishLock itemFinishLock;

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

  @BeforeEach
  void insertLaunch() throws Exception {
    removeTestData();
    // Off by default. The context is shared with the other tests, so the property is not set for the context:
    // it is read on every call, and a system property is part of the environment.
    System.setProperty(ItemFinishLock.ENABLED_PROPERTY, "true");
    itemRows.clear();
    paths.clear();
    nextItemId = FIRST_ITEM_ID;
    background = Executors.newCachedThreadPool();
    jdbc.update("INSERT INTO launch (id, uuid, project_id, user_id, name, start_time, last_modified, mode, status)"
        + " VALUES (?, ?, ?, 1, ?, now(), now(), 'DEFAULT', 'IN_PROGRESS')", LAUNCH_ID, LAUNCH_UUID, PROJECT_ID,
        LAUNCH_NAME);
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
    jdbc.update("DELETE FROM launch WHERE id = ?", LAUNCH_ID);
    jdbc.update("DELETE FROM test_item_deleted WHERE item_id BETWEEN ? AND ?", FIRST_ITEM_ID, LAST_ITEM_ID);
    jdbc.update("DELETE FROM activity WHERE project_id = ? AND object_id BETWEEN ? AND ?", PROJECT_ID,
        FIRST_ITEM_ID, LAST_ITEM_ID);
    jdbc.update("DELETE FROM activity WHERE project_id = ? AND object_id = ?", PROJECT_ID, LAUNCH_ID);
    jdbc.update("DELETE FROM launch_number WHERE project_id = ? AND launch_name = ?", PROJECT_ID, LAUNCH_NAME);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // fixed interleavings
  // ---------------------------------------------------------------------------------------------------------------

  /**
   * The finish of a nested step sends no lock of the launch; a second finish of the same step finds it finished under
   * the row lock and goes the way of a finished item, under the lock of the launch.
   */
  @Test
  void nestedStepIsFinishedWithoutTheLaunchLockAndARepeatedFinishTakesIt() {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    long nested = addItem("STEP", step, false, false);
    long nestedOfNested = addItem("STEP", nested, false, false);
    insertItems();

    List<String> first = statementsOf(() -> finish(nested, PASSED));
    List<String> child = statementsOf(() -> finish(nestedOfNested, PASSED));
    List<String> repeated = statementsOf(() -> finish(nested, PASSED));

    assertThat(first).as("%s", first).noneMatch(s -> s.contains(LAUNCH_LOCK))
        .anyMatch(s -> s.contains(SAVEPOINT))
        .noneMatch(s -> s.contains(SAVEPOINT_RELEASE) || s.contains(SAVEPOINT_ROLLBACK));
    // a nested step under a finished nested step: the parent keeps its status, still no lock of the launch
    assertThat(child).as("%s", child).noneMatch(s -> s.contains(LAUNCH_LOCK));
    // the item is finished already: no attempt, the way of a finished item as before
    assertThat(repeated).as("%s", repeated).anyMatch(s -> s.contains(LAUNCH_LOCK))
        .noneMatch(s -> s.contains(SAVEPOINT));
    assertThat(statusOf(nested)).isEqualTo(PASSED);
    assertThat(statusOf(nestedOfNested)).isEqualTo(PASSED);
    assertThat(statusOf(step)).isEqualTo(IN_PROGRESS);
    assertThat(statisticsRows()).isZero();
  }

  /**
   * Nested step first, parent second. The finish of the nested step holds its results row and is not committed yet
   * when the suite is finished: the suite waits for the row and must leave the step as its own finish made it.
   * Without the row lock in the finish of the descendants the suite would write INTERRUPTED over the committed status.
   */
  @Test
  void parentFinishWaitsForTheNestedStepThatIsBeingFinished() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    long nested = addItem("STEP", step, false, false);
    long otherNested = addItem("STEP", step, false, false);
    insertItems();

    Connection helper = lockItemRow(nested);
    Future<List<String>> nestedFinish = inBackground(() -> finish(nested, PASSED));
    awaitWaitingBackends(1);
    Future<List<String>> suiteFinish = inBackground(() -> finish(suite, null));
    awaitWaitingBackends(2);
    assertThat(statusOf(suite)).isEqualTo(IN_PROGRESS);
    helper.commit();

    assertThat(nestedFinish.get(1, TimeUnit.MINUTES)).noneMatch(s -> s.contains(LAUNCH_LOCK));
    suiteFinish.get(1, TimeUnit.MINUTES);
    assertThat(statusOf(nested)).isEqualTo(PASSED);
    assertThat(interruptedAttributes(nested)).isZero();
    // The nested step nobody finished and the step are interrupted by the suite. The step is then recalculated from
    // its nested steps, as an interrupted parent is when its last descendant is finished.
    assertThat(statusOf(otherNested)).isEqualTo(INTERRUPTED);
    assertThat(interruptedAttributes(otherNested)).isEqualTo(1);
    assertThat(statusOf(step)).isEqualTo(FAILED);
    assertThat(statusOf(suite)).isEqualTo(FAILED);
  }

  /**
   * Parent first, nested step second. The suite has interrupted the nested step but is not committed yet when the
   * step is finished: the finish waits for the row, finds the step finished, takes the lock of the launch and reads
   * the step again. It then behaves as a finish that came after the suite: the status of the request is set on a
   * finished item and the "interrupted" attribute, which only the re-read item has, is removed.
   */
  @Test
  void nestedStepFinishComesAfterTheParentThatInterruptedIt() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    long nested = addItem("STEP", step, false, false);
    insertItems();

    Connection helper = lockItemRow(suite);
    Future<List<String>> suiteFinish = inBackground(() -> finish(suite, null));
    awaitWaitingBackends(1);
    Future<List<String>> nestedFinish = inBackground(() -> finish(nested, PASSED));
    awaitWaitingBackends(2);
    assertThat(statusOf(nested)).isEqualTo(IN_PROGRESS);
    helper.commit();

    suiteFinish.get(1, TimeUnit.MINUTES);
    List<String> statements = nestedFinish.get(1, TimeUnit.MINUTES);
    assertThat(statements).as("%s", statements).anyMatch(s -> s.contains(SAVEPOINT_ROLLBACK))
        .anyMatch(s -> s.contains(LAUNCH_LOCK));
    assertThat(statusOf(nested)).isEqualTo(PASSED);
    assertThat(interruptedAttributes(nested)).isZero();
    // recalculated by the suite from the nested step it had interrupted
    assertThat(statusOf(step)).isEqualTo(FAILED);
    assertThat(statusOf(suite)).isEqualTo(FAILED);
  }

  /**
   * The same step finished twice at the same time: the second finish waits for the row of the first, then goes the
   * way of a finished item under the lock of the launch. Nothing deadlocks, although the two take the rows of the
   * item from different sides of the lock of the launch.
   */
  @Test
  void repeatedFinishWaitsForTheFirstOne() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    long nested = addItem("STEP", step, false, false);
    insertItems();

    Connection helper = lockItemRow(nested);
    Future<List<String>> first = inBackground(() -> finish(nested, PASSED));
    awaitWaitingBackends(1);
    Future<List<String>> second = inBackground(() -> finish(nested, PASSED));
    awaitWaitingBackends(2);
    helper.commit();

    assertThat(first.get(1, TimeUnit.MINUTES)).noneMatch(s -> s.contains(LAUNCH_LOCK));
    List<String> statements = second.get(1, TimeUnit.MINUTES);
    assertThat(statements).as("%s", statements).anyMatch(s -> s.contains(SAVEPOINT_RELEASE))
        .anyMatch(s -> s.contains(LAUNCH_LOCK));
    assertThat(statusOf(nested)).isEqualTo(PASSED);
    assertThat(statusOf(step)).isEqualTo(IN_PROGRESS);
  }

  /**
   * The row lock that was taken in vain is given back before the lock of the launch is asked for: with a finished
   * parent the attempt fails, and another session can lock the row at once although the transaction is still open.
   */
  @Test
  void failedAttemptHoldsNoRowLock() {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    long nested = addItem("STEP", step, false, false);
    insertItems();
    jdbc.update("UPDATE test_item_results SET status = 'INTERRUPTED' WHERE result_id = ?", step);

    new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
      assertThat(itemFinishLock.lockLeafInProgress(nested, step, LAUNCH_ID)).isFalse();
      assertThat(lockNoWaitFromAnotherSession(nested)).isTrue();
    });
    jdbc.update("UPDATE test_item_results SET status = 'IN_PROGRESS' WHERE result_id = ?", step);
    new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
      assertThat(itemFinishLock.lockLeafInProgress(nested, step, LAUNCH_ID)).isTrue();
      assertThat(lockNoWaitFromAnotherSession(nested)).isFalse();
    });
    assertThat(lockNoWaitFromAnotherSession(nested)).isTrue();
  }

  private boolean lockNoWaitFromAnotherSession(long itemId) {
    try (Connection connection = dataSource.getConnection()) {
      connection.setAutoCommit(false);
      try (PreparedStatement statement = connection.prepareStatement(
          "SELECT 1 FROM test_item_results WHERE result_id = ? FOR NO KEY UPDATE NOWAIT")) {
        statement.setLong(1, itemId);
        statement.execute();
        return true;
      } catch (SQLException e) {
        // 55P03 lock_not_available
        assertThat(e.getSQLState()).isEqualTo("55P03");
        return false;
      } finally {
        connection.rollback();
      }
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * A finish of a nested step that takes the lock of the launch (here: the request is marked as a retry) at the same
   * time as one that does not. The first writes an attribute, which touches the {@code test_item} row before the
   * results row is updated; it has to take the results row first all the same, or the two would wait for each other.
   */
  @Test
  void finishUnderTheLaunchLockTakesTheRowsOfTheItemInTheSameOrder() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    long nested = addItem("STEP", step, false, false);
    insertItems();

    Connection helper = lockItemRow(nested);
    Future<List<String>> underLaunchLock = inBackground(() -> {
      FinishTestItemRQ rq = finishRq(PASSED);
      rq.setRetry(true);
      rq.setAttributes(Set.of(new ItemAttributesRQ("key", "value")));
      finishTestItemHandler.finishTestItem(user, membership, uuid(nested), rq);
    });
    awaitWaitingBackends(1);
    Future<List<String>> withoutLaunchLock = inBackground(() -> finish(nested, PASSED));
    awaitWaitingBackends(2);
    helper.commit();

    assertThat(underLaunchLock.get(1, TimeUnit.MINUTES)).noneMatch(s -> s.contains(SAVEPOINT));
    List<String> statements = withoutLaunchLock.get(1, TimeUnit.MINUTES);
    assertThat(statements).as("%s", statements).anyMatch(s -> s.contains(SAVEPOINT_RELEASE))
        .anyMatch(s -> s.contains(LAUNCH_LOCK));
    assertThat(statusOf(nested)).isEqualTo(PASSED);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM item_attribute WHERE item_id = ?", Integer.class,
        nested)).isEqualTo(1);
  }

  /**
   * A repeated finish that lost the row must give it back before it asks for the lock of the launch. The first finish
   * holds the row; the repeated one waits for it; the suite, which holds the lock of the launch, waits for the row
   * behind it. When the first commits, the repeated finish gets the row lock although its query returns nothing
   * (PostgreSQL has locked the new version of the row before it checked the status again). If it kept that lock and
   * waited for the lock of the launch, the suite and it would wait for each other.
   */
  @Test
  void repeatedFinishGivesTheRowBackBeforeItAsksForTheLaunchLock() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    long nested = addItem("STEP", step, false, false);
    insertItems();

    Connection helper = lockItemRow(nested);
    Future<List<String>> first = inBackground(() -> finish(nested, PASSED));
    awaitWaitingBackends(1);
    Future<List<String>> repeated = inBackground(() -> finish(nested, PASSED));
    awaitWaitingBackends(2);
    Future<List<String>> suiteFinish = inBackground(() -> finish(suite, null));
    awaitWaitingBackends(3);
    helper.commit();

    // a deadlock would fail one of the three with SQLState 40P01
    assertThat(first.get(1, TimeUnit.MINUTES)).noneMatch(s -> s.contains(LAUNCH_LOCK));
    List<String> statements = repeated.get(1, TimeUnit.MINUTES);
    suiteFinish.get(1, TimeUnit.MINUTES);
    assertThat(statements).as("%s", statements).anyMatch(s -> s.contains(SAVEPOINT_ROLLBACK))
        .anyMatch(s -> s.contains(LAUNCH_LOCK));
    assertThat(statusOf(nested)).isEqualTo(PASSED);
    assertThat(interruptedAttributes(nested)).isZero();
    assertThat(statusOf(suite)).isEqualTo(FAILED);
  }

  /**
   * With the property off (the default) a nested step takes the lock of the launch as before, and the races against
   * the finish of the launch end the same way. {@code FinishConcurrencyIT} runs with it off as a whole.
   */
  @Test
  void switchedOffEveryNestedStepTakesTheLaunchLock() throws Exception {
    System.clearProperty(ItemFinishLock.ENABLED_PROPERTY);

    Counts counts = finishNestedStepsWhile(this::finishLaunch);

    assertThat(counts.withoutLaunchLock).as("%s", counts).isZero();
    assertThat(counts.fallbacks).as("%s", counts).isZero();
    assertThat(counts.launchLocks).as("%s", counts).isGreaterThanOrEqualTo(counts.tasks);
    assertThat(launchStatus()).isIn(PASSED, FAILED);
  }

  /**
   * A stop of the launch while a nested step is being finished: the statement that interrupts the items waits for
   * the row and skips the step.
   */
  @Test
  void stopWaitsForTheNestedStepThatIsBeingFinished() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long step = addItem("STEP", suite, false, true);
    long nested = addItem("STEP", step, false, false);
    insertItems();

    Connection helper = lockItemRow(nested);
    Future<List<String>> nestedFinish = inBackground(() -> finish(nested, PASSED));
    awaitWaitingBackends(1);
    Future<List<String>> stop = inBackground(this::stopLaunch);
    awaitWaitingBackends(2);
    helper.commit();

    assertThat(nestedFinish.get(1, TimeUnit.MINUTES)).noneMatch(s -> s.contains(LAUNCH_LOCK));
    stop.get(1, TimeUnit.MINUTES);
    assertThat(statusOf(nested)).isEqualTo(PASSED);
    assertThat(statusOf(step)).isEqualTo(INTERRUPTED);
    assertThat(statusOf(suite)).isEqualTo(INTERRUPTED);
    assertThat(launchStatus()).isEqualTo("STOPPED");
  }

  /**
   * The parent of two nested steps is finished as INTERRUPTED, a status that is recalculated from the children when
   * the last of them is finished. The first nested step is being finished (it has seen the parent in progress, so it leaves it
   * alone) when the second one is finished after the parent: the second sees the first in progress. It must wait for
   * the first and then recalculate the parent, because the first will not. Without the wait neither does.
   */
  @Test
  void lastNestedStepWaitsForTheOtherBeforeItDecidesOnTheParent() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long test = addItem("TEST", suite, true, true);
    long step = addItem("STEP", test, false, true);
    long first = addItem("STEP", step, false, false);
    long second = addItem("STEP", step, false, false);
    insertItems();

    Connection helper = lockItemRow(first);
    Future<List<String>> firstFinish = inBackground(() -> finish(first, PASSED));
    awaitWaitingBackends(1);
    finish(step, INTERRUPTED);
    assertThat(statusOf(step)).isEqualTo(INTERRUPTED);
    Future<List<String>> secondFinish = inBackground(() -> finish(second, PASSED));
    awaitWaitingBackends(2);
    assertThat(statusOf(second)).isEqualTo(IN_PROGRESS);
    helper.commit();

    assertThat(firstFinish.get(1, TimeUnit.MINUTES)).noneMatch(s -> s.contains(LAUNCH_LOCK));
    List<String> statements = secondFinish.get(1, TimeUnit.MINUTES);
    // the parent is not in progress any more: the row lock is given back, the lock of the launch is taken
    assertThat(statements).as("%s", statements).anyMatch(s -> s.contains(SAVEPOINT_ROLLBACK))
        .anyMatch(s -> s.contains(LAUNCH_LOCK));
    assertThat(statusOf(first)).isEqualTo(PASSED);
    assertThat(statusOf(second)).isEqualTo(PASSED);
    assertThat(statusOf(step)).isEqualTo(PASSED);
    assertThat(executionsOf(step)).isEqualTo(Map.of("statistics$executions$total", 1,
        "statistics$executions$passed", 1));
  }

  /**
   * The other half of the same rule. The second nested step, finished after the parent, sees the first one in
   * progress and keeps its row locked while it decides to leave the parent alone. The finish of the first, which
   * started before the parent was finished, gets its row lock only afterwards: it must look at the parent then, not
   * before, find it finished and recalculate it under the lock of the launch.
   */
  @Test
  void nestedStepChecksTheParentAfterItHasTheRowLock() throws Exception {
    long suite = addItem("SUITE", null, true, true);
    long test = addItem("TEST", suite, true, true);
    long step = addItem("STEP", test, false, true);
    long first = addItem("STEP", step, false, false);
    long second = addItem("STEP", step, false, false);
    insertItems();

    // parks the finish of the first nested step at its row lock, before the parent is finished
    Connection helper = lockResultsRowForShare(first);
    Future<List<String>> firstFinish = inBackground(() -> finish(first, PASSED));
    awaitWaitingBackends(1);
    finish(step, INTERRUPTED);
    // on another thread only to fail by a timeout if it had to wait
    inBackground(() -> finish(second, PASSED)).get(30, TimeUnit.SECONDS);
    // the second has seen the first in progress and has not recalculated the parent
    assertThat(statusOf(second)).isEqualTo(PASSED);
    assertThat(statusOf(step)).isEqualTo(INTERRUPTED);
    helper.commit();

    List<String> statements = firstFinish.get(1, TimeUnit.MINUTES);
    assertThat(statements).as("%s", statements).anyMatch(s -> s.contains(SAVEPOINT_ROLLBACK))
        .anyMatch(s -> s.contains(LAUNCH_LOCK));
    assertThat(statusOf(first)).isEqualTo(PASSED);
    assertThat(statusOf(second)).isEqualTo(PASSED);
    assertThat(statusOf(step)).isEqualTo(PASSED);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // random interleavings
  // ---------------------------------------------------------------------------------------------------------------

  /**
   * 12 suites, each finished while the 100 nested steps of its step are being finished. In every serial order a
   * nested step ends with the status of its own finish and without the "interrupted" attribute: either it was
   * finished first and the suite skipped it, or the suite interrupted it and its finish, which came later, set the
   * status of the request on the finished item. The step is finished by nobody but the suite, so it is interrupted
   * (and failed, if the suite interrupted one of its nested steps too) and the suite is failed.
   */
  @Test
  void parentsFinishedWhileTheirNestedStepsFinish() throws Exception {
    final int suites = 12;
    final int nestedPerStep = 100;
    List<Runnable> finishes = new ArrayList<>();
    List<Long> suiteIds = new ArrayList<>();
    List<Long> stepIds = new ArrayList<>();
    Random random = new Random(11);
    for (int s = 0; s < suites; s++) {
      long suite = addItem("SUITE", null, true, true);
      long step = addItem("STEP", suite, false, true);
      suiteIds.add(suite);
      stepIds.add(step);
      List<Runnable> ofSuite = new ArrayList<>();
      for (int i = 0; i < nestedPerStep; i++) {
        long nested = addItem("STEP", step, false, false);
        ofSuite.add(() -> finish(nested, PASSED));
        if (i % 20 == 7) {
          // a client retry of the same request
          ofSuite.add(() -> finish(nested, PASSED));
        }
      }
      ofSuite.add(random.nextInt(ofSuite.size()), () -> finish(suite, null));
      finishes.addAll(ofSuite);
    }
    insertItems();

    Counts counts = runInParallel(interleave(finishes, suites, random), THREADS);

    assertThat(counts.failures).isEmpty();
    assertThat(itemsInProgress()).isZero();
    assertThat(nestedStepsNotIn(PASSED)).isEmpty();
    assertThat(nestedStepsWithInterruptedAttribute()).isEmpty();
    assertThat(statusesOf(stepIds)).isSubsetOf(INTERRUPTED, FAILED);
    assertThat(statusesOf(suiteIds)).containsOnly(FAILED);
    assertThat(statisticsRowsOfNestedSteps()).isZero();
    // otherwise everything above could have passed under the lock of the launch
    assertThat(counts.withoutLaunchLock).as("%s", counts).isGreaterThan(suites * nestedPerStep / 4);
  }

  /**
   * Steps finished as INTERRUPTED (a status with an existing statistics field, so the test leaves no new field
   * behind) while their nested steps are being finished: a nested step that finds its parent finished
   * recalculates it under the lock of the launch, the others go without it. Whatever the order is, the nested steps
   * keep their status, the step is INTERRUPTED or recalculated to PASSED, and it is counted once with the status it
   * has.
   */
  @Test
  void stepsFinishedAsInterruptedWhileTheirNestedStepsFinish() throws Exception {
    final int steps = 24;
    final int nestedPerStep = 40;
    List<Runnable> finishes = new ArrayList<>();
    List<Long> stepIds = new ArrayList<>();
    Random random = new Random(5);
    long suite = addItem("SUITE", null, true, true);
    long test = addItem("TEST", suite, true, true);
    for (int s = 0; s < steps; s++) {
      long step = addItem("STEP", test, false, true);
      stepIds.add(step);
      List<Runnable> ofStep = new ArrayList<>();
      for (int i = 0; i < nestedPerStep; i++) {
        long nested = addItem("STEP", step, false, false);
        ofStep.add(() -> finish(nested, PASSED));
      }
      ofStep.add(random.nextInt(ofStep.size()), () -> finish(step, INTERRUPTED));
      finishes.addAll(ofStep);
    }
    insertItems();

    Counts counts = runInParallel(interleave(finishes, steps, random), THREADS);

    assertThat(counts.failures).isEmpty();
    assertThat(nestedStepsNotIn(PASSED)).isEmpty();
    assertThat(statusesOf(stepIds)).isSubsetOf(INTERRUPTED, PASSED);
    assertThat(stepsNotCountedOnceWithTheirStatus()).isEmpty();
    assertThat(statisticsRowsOfNestedSteps()).isZero();
    assertThat(counts.withoutLaunchLock).as("%s", counts).isPositive();
  }

  /**
   * The launch is finished while nested steps and their steps are being finished.
   */
  @Test
  void launchFinishedWhileNestedStepsFinish() throws Exception {
    Counts counts = finishNestedStepsWhile(this::finishLaunch);

    assertThat(launchStatus()).isIn(PASSED, FAILED);
    assertThat(counts.withoutLaunchLock).as("%s", counts).isPositive();
  }

  /**
   * The same with a launch that is stopped.
   */
  @Test
  void launchStoppedWhileNestedStepsFinish() throws Exception {
    Counts counts = finishNestedStepsWhile(this::stopLaunch);

    assertThat(launchStatus()).isIn(PASSED, FAILED, "STOPPED");
    assertThat(counts.withoutLaunchLock).as("%s", counts).isPositive();
  }

  /**
   * 4 suites x 8 steps x 12 nested steps, every step and nested step finished by its own request, the launch
   * operation among them. Every item ends with the status of its own finish: the launch operation either skipped it
   * or interrupted it before its finish came.
   */
  private Counts finishNestedStepsWhile(Runnable launchOperation) throws Exception {
    final int suites = 4;
    final int stepsPerSuite = 8;
    final int nestedPerStep = 12;
    List<Runnable> finishes = new ArrayList<>();
    for (int s = 0; s < suites; s++) {
      long suite = addItem("SUITE", null, true, true);
      for (int i = 0; i < stepsPerSuite; i++) {
        long step = addItem("STEP", suite, false, true);
        finishes.add(() -> finish(step, PASSED));
        for (int n = 0; n < nestedPerStep; n++) {
          long nested = addItem("STEP", step, false, false);
          finishes.add(() -> finish(nested, PASSED));
        }
      }
    }
    insertItems();
    Collections.shuffle(finishes, new Random(3));
    finishes.add(finishes.size() / 3, launchOperation);

    Counts counts = runInParallel(finishes, 16);

    assertThat(counts.failures).isEmpty();
    assertThat(itemsInProgress()).isZero();
    assertThat(nestedStepsNotIn(PASSED)).isEmpty();
    assertThat(nestedStepsWithInterruptedAttribute()).isEmpty();
    assertThat(statisticsRowsOfNestedSteps()).isZero();
    return counts;
  }

  // ---------------------------------------------------------------------------------------------------------------
  // helpers
  // ---------------------------------------------------------------------------------------------------------------

  /**
   * Keeps the tasks of one group in their order and mixes the groups, so that the finish of a parent stays among the
   * finishes of its own nested steps.
   */
  private static List<Runnable> interleave(List<Runnable> tasks, int groups, Random random) {
    int groupSize = tasks.size() / groups + 1;
    List<List<Runnable>> windows = new ArrayList<>();
    for (int from = 0; from < tasks.size(); from += groupSize * 3) {
      List<Runnable> window = new ArrayList<>(tasks.subList(from, Math.min(tasks.size(), from + groupSize * 3)));
      Collections.shuffle(window, random);
      windows.add(window);
    }
    List<Runnable> result = new ArrayList<>();
    windows.forEach(result::addAll);
    return result;
  }

  private void finish(long itemId, String status) {
    finishTestItemHandler.finishTestItem(user, membership, uuid(itemId), finishRq(status));
  }

  private static FinishTestItemRQ finishRq(String status) {
    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setLaunchUuid(LAUNCH_UUID);
    rq.setEndTime(Instant.now());
    rq.setStatus(status);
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

  /**
   * Runs the task on another thread and returns the statements it has sent.
   */
  private Future<List<String>> inBackground(Runnable task) {
    return CompletableFuture.supplyAsync(() -> statementsOf(task), background);
  }

  /**
   * Opens a transaction that holds the {@code test_item} row of the item, as an edit of the item would. A finish of
   * the item stops at its first write, which touches that row through the trigger of the results; a finish that
   * does not take the lock of the launch holds the results row by then and has checked the launch and the parent.
   */
  private Connection lockItemRow(long itemId) throws SQLException {
    return helper("SELECT 1 FROM test_item WHERE item_id = ? FOR NO KEY UPDATE", itemId);
  }

  /**
   * Opens a transaction that holds the results row of the item the way a reader that waits for finishes does. A
   * finish of the item stops when it asks for its row lock.
   */
  private Connection lockResultsRowForShare(long itemId) throws SQLException {
    return helper("SELECT 1 FROM test_item_results WHERE result_id = ? FOR SHARE", itemId);
  }

  private Connection helper(String sql, long itemId) throws SQLException {
    Connection connection = dataSource.getConnection();
    helpers.add(connection);
    connection.setAutoCommit(false);
    try (PreparedStatement statement = connection.prepareStatement(sql)) {
      statement.setLong(1, itemId);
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
   * Runs the tasks on the given number of threads, all released at once. Returns a description of every task that
   * failed and how many finishes went without the lock of the launch.
   */
  private Counts runInParallel(List<Runnable> tasks, int threads) throws Exception {
    Queue<String> failures = new ConcurrentLinkedQueue<>();
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    try (SqlStatements statements = SqlStatements.captureAllThreads()) {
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
      long attempts = statements.list().stream().filter(s -> s.equals(SAVEPOINT)).count();
      long givenUp = statements.count(SAVEPOINT_RELEASE);
      return new Counts(List.copyOf(failures), tasks.size(), attempts - givenUp, givenUp,
          statements.count(LAUNCH_LOCK));
    } finally {
      executor.shutdownNow();
    }
  }

  private static String describe(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql && DEADLOCK_DETECTED.equals(sql.getSQLState())) {
        return "DEADLOCK: " + sql.getMessage();
      }
    }
    return failure.toString();
  }

  /**
   * @param failures          tasks that failed
   * @param tasks             number of tasks
   * @param withoutLaunchLock finishes that went without the lock of the launch
   * @param fallbacks         finishes that tried to and then took the lock of the launch
   * @param launchLocks       transactions that took the lock of the launch
   */
  private record Counts(List<String> failures, int tasks, long withoutLaunchLock, long fallbacks,
                        long launchLocks) {

  }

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
        + " WHERE item_id BETWEEN ? AND ?", FIRST_ITEM_ID, LAST_ITEM_ID);
  }

  private static String uuid(long itemId) {
    return "nf-" + itemId;
  }

  private String statusOf(long itemId) {
    return jdbc.queryForObject("SELECT CAST(status AS varchar) FROM test_item_results WHERE result_id = ?",
        String.class, itemId);
  }

  private List<String> statusesOf(List<Long> itemIds) {
    return jdbc.queryForList("SELECT CAST(status AS varchar) FROM test_item_results WHERE result_id = ANY(?)",
        String.class, (Object) itemIds.toArray(new Long[0]));
  }

  private String launchStatus() {
    return jdbc.queryForObject("SELECT CAST(status AS varchar) FROM launch WHERE id = ?", String.class,
        LAUNCH_ID);
  }

  private Integer interruptedAttributes(long itemId) {
    return jdbc.queryForObject("SELECT count(*) FROM item_attribute WHERE item_id = ? AND key = 'status'"
        + " AND value = 'interrupted'", Integer.class, itemId);
  }

  private Integer itemsInProgress() {
    return jdbc.queryForObject("SELECT count(*) FROM test_item_results WHERE result_id BETWEEN ? AND ?"
        + " AND status = 'IN_PROGRESS'", Integer.class, FIRST_ITEM_ID, LAST_ITEM_ID);
  }

  private List<Map<String, Object>> nestedStepsNotIn(String status) {
    return jdbc.queryForList("SELECT ti.item_id, CAST(tir.status AS varchar) AS status FROM test_item ti"
        + " JOIN test_item_results tir ON tir.result_id = ti.item_id"
        + " WHERE ti.launch_id = ? AND NOT ti.has_stats AND CAST(tir.status AS varchar) <> ? LIMIT 20", LAUNCH_ID,
        status);
  }

  private List<Long> nestedStepsWithInterruptedAttribute() {
    return jdbc.queryForList("SELECT ti.item_id FROM test_item ti JOIN item_attribute a ON a.item_id = ti.item_id"
        + " WHERE ti.launch_id = ? AND NOT ti.has_stats AND a.key = 'status' AND a.value = 'interrupted' LIMIT 20",
        Long.class, LAUNCH_ID);
  }

  private Integer statisticsRows() {
    return jdbc.queryForObject("SELECT count(*) FROM statistics s JOIN test_item ti ON ti.item_id = s.item_id"
        + " WHERE ti.launch_id = ?", Integer.class, LAUNCH_ID);
  }

  private Integer statisticsRowsOfNestedSteps() {
    return jdbc.queryForObject("SELECT count(*) FROM statistics s JOIN test_item ti ON ti.item_id = s.item_id"
        + " WHERE ti.launch_id = ? AND NOT ti.has_stats", Integer.class, LAUNCH_ID);
  }

  private Map<String, Integer> executionsOf(long itemId) {
    Map<String, Integer> counters = new HashMap<>();
    jdbc.query("SELECT sf.name, s.s_counter FROM statistics s"
            + " JOIN statistics_field sf ON sf.sf_id = s.statistics_field_id"
            + " WHERE s.item_id = ? AND s.s_counter <> 0",
        rs -> {
          counters.put(rs.getString(1), rs.getInt(2));
        }, itemId);
    return counters;
  }

  /**
   * Finished steps with statistics whose own counters are not exactly "total = 1" and "their status = 1".
   */
  private List<Map<String, Object>> stepsNotCountedOnceWithTheirStatus() {
    return jdbc.queryForList("""
        SELECT ti.item_id, CAST(tir.status AS varchar) AS status,
               string_agg(sf.name || '=' || s.s_counter, ', ') AS counters
        FROM test_item ti
        JOIN test_item_results tir ON tir.result_id = ti.item_id
        LEFT JOIN statistics s ON s.item_id = ti.item_id AND s.s_counter <> 0
        LEFT JOIN statistics_field sf ON sf.sf_id = s.statistics_field_id
        WHERE ti.launch_id = ? AND ti.has_stats AND NOT ti.has_children AND ti.type = 'STEP'
          AND tir.status <> 'IN_PROGRESS'
        GROUP BY ti.item_id, tir.status
        HAVING count(s.s_id) <> 2
            OR count(*) FILTER (WHERE sf.name = 'statistics$executions$total' AND s.s_counter = 1) <> 1
            OR count(*) FILTER (WHERE sf.name = 'statistics$executions$'
                                  || CASE tir.status WHEN 'INTERRUPTED' THEN 'failed'
                                          ELSE lower(CAST(tir.status AS varchar)) END
                                  AND s.s_counter = 1) <> 1
        LIMIT 20
        """, LAUNCH_ID);
  }
}
