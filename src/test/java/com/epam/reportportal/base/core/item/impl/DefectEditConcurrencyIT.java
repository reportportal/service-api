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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.epam.reportportal.base.core.analyzer.auto.impl.AnalysisResultHandler;
import com.epam.reportportal.base.core.events.domain.ItemIssueTypeDefinedEvent;
import com.epam.reportportal.base.core.item.UpdateTestItemHandler;
import com.epam.reportportal.base.model.activity.TestItemActivityResource;
import com.epam.reportportal.base.model.analyzer.AnalyzedItemRs;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.io.UnsupportedEncodingException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Changes of the defect type of the same items at the same time: bulk edit, link and unlink of tickets, reset before an
 * analysis, results of the analyzer. All of them must take the locks of the launches first, in the order of the ids, and
 * read the items after that: then the counters move from the type that is really stored, and there is no deadlock.
 * <p>
 * User requests go through MockMvc, because open-in-view keeps one session for the whole request: an item loaded
 * anywhere before the lock would stay stale. There is no test-managed transaction; the data is inserted with SQL,
 * committed, and removed afterwards.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DefectEditConcurrencyIT extends BaseMvcTest {

  private static final long PROJECT_ID = 1L;
  private static final long OTHER_PROJECT_ID = 2L;
  private static final long LAUNCH_ID = 9_600_001L;
  private static final long SECOND_LAUNCH_ID = 9_600_002L;
  private static final long THIRD_LAUNCH_ID = 9_600_003L;
  private static final long OTHER_PROJECT_LAUNCH_ID = 9_600_004L;
  private static final long MISSING_ITEM_ID = 96_999_999L;
  private static final long FIRST_ITEM_ID = 96_000_000L;
  private static final long LAST_ITEM_ID = 96_999_999L;
  private static final String LAUNCH_NAME = "defect edit concurrency";
  private static final String DEADLOCK_DETECTED = "40P01";
  private static final String LAUNCH_LOCK = "pg_advisory_xact_lock";

  private static final String FAILED = "FAILED";
  private static final String PASSED = "PASSED";
  private static final String TO_INVESTIGATE = "ti001";
  private static final String PRODUCT_BUG = "pb001";
  private static final String AUTOMATION_BUG = "ab001";

  /**
   * Hibernate reads an entity with a generated alias: {@code from test_item ti1_0}. Projections have none.
   */
  private static final Pattern ITEM_ENTITY_READ =
      Pattern.compile("(from|join) (test_item|test_item_results|issue) \\w+_\\d+");

  /**
   * One row per finished leaf, counted item (its ancestors and itself) and field name. Takes the first and the last id.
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

  @Autowired
  private UpdateTestItemHandler updateTestItemHandler;

  @Autowired
  private AnalysisResultHandler analysisResultHandler;

  @Autowired
  private ApplicationContext context;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private DataSource dataSource;

  @Autowired
  private PlatformTransactionManager transactionManager;

  private final List<Object[]> itemRows = new ArrayList<>();
  private final List<Object[]> resultRows = new ArrayList<>();
  private final Map<Long, String> paths = new HashMap<>();
  private final List<Connection> helpers = new ArrayList<>();
  private long nextItemId;
  private ExecutorService background;

  @BeforeEach
  void insertLaunches() throws Exception {
    removeTestData();
    itemRows.clear();
    resultRows.clear();
    paths.clear();
    nextItemId = FIRST_ITEM_ID;
    background = Executors.newCachedThreadPool();
    for (long id : List.of(LAUNCH_ID, SECOND_LAUNCH_ID, THIRD_LAUNCH_ID, OTHER_PROJECT_LAUNCH_ID)) {
      jdbc.update("INSERT INTO launch (id, uuid, project_id, user_id, name, start_time, last_modified, mode, status)"
              + " VALUES (?, ?, ?, 1, ?, now(), now(), 'DEFAULT', 'IN_PROGRESS')", id, launchUuid(id),
          id == OTHER_PROJECT_LAUNCH_ID ? OTHER_PROJECT_ID : PROJECT_ID, LAUNCH_NAME + id);
    }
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
    jdbc.update("DELETE FROM test_item WHERE item_id BETWEEN ? AND ? AND retry_of IS NOT NULL", FIRST_ITEM_ID,
        LAST_ITEM_ID);
    jdbc.update("DELETE FROM launch WHERE id BETWEEN ? AND ?", LAUNCH_ID, OTHER_PROJECT_LAUNCH_ID);
    jdbc.update("DELETE FROM test_item_deleted WHERE item_id BETWEEN ? AND ?", FIRST_ITEM_ID, LAST_ITEM_ID);
    jdbc.update("DELETE FROM ticket WHERE ticket_id LIKE 'DEC-%'");
    jdbc.update("DELETE FROM launch_number WHERE launch_name LIKE ?", LAUNCH_NAME + "%");
  }

  // ---------------------------------------------------------------------------------------------------------------
  // races
  // ---------------------------------------------------------------------------------------------------------------

  @Test
  void twoEditsOfOneItemMoveTheCountersOnce() throws Exception {
    long suite = addSuite(LAUNCH_ID);
    List<Long> steps = addFailedSteps(LAUNCH_ID, suite, 40);
    // more items of the same type: a second decrement is not hidden by the lower bound of zero
    addFailedSteps(LAUNCH_ID, suite, 40);
    insertItems();

    List<String> failures = new ArrayList<>();
    for (long step : steps) {
      failures.addAll(runInParallel(List.of(
          () -> expectOk(edit(PRODUCT_BUG, null, step)),
          () -> expectOk(edit(AUTOMATION_BUG, null, step)))));
    }

    assertThat(failures).isEmpty();
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  @Test
  void bulkEditsInOppositeOrderDoNotDeadlock() throws Exception {
    long suite = addSuite(LAUNCH_ID);
    List<Long> steps = addFailedSteps(LAUNCH_ID, suite, 8);
    insertItems();
    editInOppositeOrder(steps);
  }

  @Test
  void bulkEditsOverSeveralLaunchesInOppositeOrderDoNotDeadlock() throws Exception {
    List<Long> steps = new ArrayList<>();
    for (long launch : List.of(LAUNCH_ID, SECOND_LAUNCH_ID, THIRD_LAUNCH_ID)) {
      steps.addAll(addFailedSteps(launch, addSuite(launch), 2));
    }
    insertItems();
    editInOppositeOrder(steps);
  }

  private void editInOppositeOrder(List<Long> steps) throws Exception {
    Long[] forward = steps.toArray(new Long[0]);
    List<Long> reversed = new ArrayList<>(steps);
    Collections.reverse(reversed);
    Long[] backward = reversed.toArray(new Long[0]);

    List<String> failures = new ArrayList<>();
    for (int round = 0; round < 20; round++) {
      failures.addAll(runInParallel(List.of(
          () -> expectOk(edit(PRODUCT_BUG, null, forward)),
          () -> expectOk(edit(AUTOMATION_BUG, null, backward)))));
    }

    assertThat(failures).isEmpty();
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  /**
   * Bulk edit, link, results of the analyzer and finishes of other steps in one suite. The edited steps are finished
   * before the run: a late finish of an edited step is another subject.
   */
  @Test
  void editsLinksAnalysisAndFinishesTogether() throws Exception {
    long suite = addSuite(LAUNCH_ID);
    List<Long> finished = addFailedSteps(LAUNCH_ID, suite, 12);
    List<Long> inProgress = new ArrayList<>();
    for (int i = 0; i < 60; i++) {
      inProgress.add(addStep(LAUNCH_ID, suite, "IN_PROGRESS", null));
    }
    insertItems();
    List<Runnable> tasks = new ArrayList<>();
    for (int i = 0; i < inProgress.size(); i++) {
      long step = inProgress.get(i);
      String status = i % 3 == 0 ? FAILED : PASSED;
      tasks.add(() -> expectOk(finish(step, status)));
    }
    Random random = new Random(11);
    for (int i = 0; i < 20; i++) {
      List<Long> shuffled = new ArrayList<>(finished);
      Collections.shuffle(shuffled, random);
      Long[] ids = shuffled.toArray(new Long[0]);
      String type = i % 2 == 0 ? PRODUCT_BUG : AUTOMATION_BUG;
      tasks.add(() -> expectOk(edit(type, null, ids)));
      tasks.add(() -> expectOk(link("DEC-MIX", ids)));
      tasks.add(() -> analysisResultHandler.processResults(analyzed(TO_INVESTIGATE, ids), "test"));
    }
    Collections.shuffle(tasks, random);

    assertThat(runInParallel(tasks)).isEmpty();
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  @Test
  void analyzerResultsAgainstUserEditsInOppositeOrder() throws Exception {
    long suite = addSuite(LAUNCH_ID);
    List<Long> steps = addFailedSteps(LAUNCH_ID, suite, 8);
    long retry = addRetry(steps.getFirst());
    insertItems();
    // the first result is for a retry: it is applied to the main item
    List<Long> results = new ArrayList<>(steps);
    results.set(0, retry);
    Long[] forward = results.toArray(new Long[0]);
    List<Long> reversed = new ArrayList<>(steps);
    Collections.reverse(reversed);
    Long[] backward = reversed.toArray(new Long[0]);

    List<String> failures = new ArrayList<>();
    for (int round = 0; round < 20; round++) {
      failures.addAll(runInParallel(List.of(
          () -> analysisResultHandler.processResults(analyzed(PRODUCT_BUG, forward), "test"),
          () -> expectOk(edit(AUTOMATION_BUG, null, backward)))));
    }

    assertThat(failures).isEmpty();
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  // ---------------------------------------------------------------------------------------------------------------
  // fixed order: a helper holds the lock of the launch until both requests wait
  // ---------------------------------------------------------------------------------------------------------------

  @Test
  void secondEditStartsFromTheResultOfTheFirst() throws Exception {
    long suite = addSuite(LAUNCH_ID);
    long step = addFailedSteps(LAUNCH_ID, suite, 3).getFirst();
    insertItems();

    oneAfterTheOther(() -> expectOk(edit(PRODUCT_BUG, null, step)),
        () -> expectOk(edit(AUTOMATION_BUG, null, step)));

    assertThat(issueTypeOf(step)).isEqualTo(AUTOMATION_BUG);
    assertThat(countersThatDifferFromLeaves()).isEmpty();
    assertThat(defectTypeChanges()).containsExactlyInAnyOrder("To Investigate -> Product Bug",
        "Product Bug -> Automation Bug");
  }

  /**
   * The second user sends the type he saw on the page, which is not stored any more. The last writer wins.
   */
  @Test
  void editWithTheTypeSeenBeforeIsNotLost() throws Exception {
    long suite = addSuite(LAUNCH_ID);
    List<Long> steps = addFailedSteps(LAUNCH_ID, suite, 4);
    long unchanged = steps.get(0);
    long commented = steps.get(1);
    insertItems();

    oneAfterTheOther(() -> expectOk(edit(PRODUCT_BUG, null, unchanged, commented)), () -> {
      expectOk(edit(TO_INVESTIGATE, null, unchanged));
      expectOk(edit(TO_INVESTIGATE, "a comment", commented));
    });

    assertThat(issueTypeOf(unchanged)).isEqualTo(TO_INVESTIGATE);
    assertThat(issueTypeOf(commented)).isEqualTo(TO_INVESTIGATE);
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  @Test
  void linkKeepsTheTypeOfAConcurrentEdit() throws Exception {
    long suite = addSuite(LAUNCH_ID);
    long step = addFailedSteps(LAUNCH_ID, suite, 1).getFirst();
    insertItems();
    jdbc.update("UPDATE issue SET auto_analyzed = TRUE WHERE issue_id = ?", step);

    oneAfterTheOther(() -> expectOk(edit(PRODUCT_BUG, null, step)), () -> expectOk(link("DEC-1", step)));

    assertThat(issueTypeOf(step)).isEqualTo(PRODUCT_BUG);
    assertThat(ticketsOf(step)).containsExactly("DEC-1");
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  @Test
  void unlinkKeepsTheTypeOfAConcurrentEdit() throws Exception {
    long suite = addSuite(LAUNCH_ID);
    long step = addFailedSteps(LAUNCH_ID, suite, 1).getFirst();
    insertItems();
    expectOk(link("DEC-1", step));
    jdbc.update("UPDATE issue SET auto_analyzed = TRUE WHERE issue_id = ?", step);

    oneAfterTheOther(() -> expectOk(edit(PRODUCT_BUG, null, step)), () -> expectOk(unlink("DEC-1", step)));

    assertThat(issueTypeOf(step)).isEqualTo(PRODUCT_BUG);
    assertThat(ticketsOf(step)).isEmpty();
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  @Test
  void resetStartsFromTheResultOfAConcurrentEdit() throws Exception {
    long suite = addSuite(LAUNCH_ID);
    List<Long> steps = addSteps(LAUNCH_ID, suite, 3, FAILED, AUTOMATION_BUG);
    insertItems();

    oneAfterTheOther(() -> expectOk(edit(PRODUCT_BUG, null, steps.getFirst())), () -> reset(steps));

    assertThat(steps).allSatisfy(step -> assertThat(issueTypeOf(step)).isEqualTo(TO_INVESTIGATE));
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  /**
   * An item lost its issue (it became passed) while the writers waited for the lock.
   */
  @Test
  void itemThatLostItsIssueMeanwhile() throws Exception {
    long suite = addSuite(LAUNCH_ID);
    List<Long> steps = addSteps(LAUNCH_ID, suite, 6, FAILED, AUTOMATION_BUG);
    insertItems();
    List<Long> edited = steps.subList(0, 2);
    List<Long> analyzed = steps.subList(2, 4);
    List<Long> reset = steps.subList(4, 6);

    Connection holder = lockLaunch(LAUNCH_ID);
    Future<MockHttpServletResponse> edit = background.submit(
        () -> edit(PRODUCT_BUG, null, edited.toArray(new Long[0])));
    Future<?> results = background.submit(() -> analysisResultHandler.processResults(
        analyzed(PRODUCT_BUG, analyzed.toArray(new Long[0])), "test"));
    Future<?> resetting = background.submit(() -> reset(reset));
    awaitWaitingForLaunches(3);
    for (long step : List.of(edited.get(0), analyzed.get(0), reset.get(0))) {
      becomePassed(holder, step);
    }
    holder.commit();
    MockHttpServletResponse response = edit.get(1, TimeUnit.MINUTES);
    results.get(1, TimeUnit.MINUTES);
    resetting.get(1, TimeUnit.MINUTES);

    // all or nothing, as for an item that was passed before the request
    assertThat(response.getStatus()).isEqualTo(400);
    assertThat(response.getContentAsString()).contains("Issue status update cannot be applied on PASSED test items");
    assertThat(issueTypeOf(edited.get(1))).isEqualTo(AUTOMATION_BUG);
    // the others are done, the passed item is left alone
    assertThat(issueTypeOf(analyzed.get(1))).isEqualTo(PRODUCT_BUG);
    assertThat(issueTypeOf(reset.get(1))).isEqualTo(TO_INVESTIGATE);
    for (long step : List.of(edited.get(0), analyzed.get(0), reset.get(0))) {
      assertThat(issueTypeOf(step)).isNull();
    }
  }

  // ---------------------------------------------------------------------------------------------------------------
  // the lock goes first
  // ---------------------------------------------------------------------------------------------------------------

  @Test
  void openInViewIsOnInTheseTests() {
    assertThat(context.getBeansOfType(OpenEntityManagerInViewInterceptor.class)).isNotEmpty();
  }

  @Test
  void launchesAreLockedInOrderBeforeTheItemsAreReadOrWritten() {
    long third = addFailedSteps(THIRD_LAUNCH_ID, addSuite(THIRD_LAUNCH_ID), 1).getFirst();
    long first = addFailedSteps(LAUNCH_ID, addSuite(LAUNCH_ID), 1).getFirst();
    long second = addFailedSteps(SECOND_LAUNCH_ID, addSuite(SECOND_LAUNCH_ID), 1).getFirst();
    insertItems();

    assertLocksGoFirst(3, () -> expectOk(edit(PRODUCT_BUG, null, third, first, second)));
    assertLocksGoFirst(3, () -> expectOk(link("DEC-1", third, first, second)));
    assertLocksGoFirst(3, () -> expectOk(unlink("DEC-1", third, first, second)));
    assertLocksGoFirst(3, () -> reset(List.of(third, first, second)));
    assertLocksGoFirst(3, () -> analysisResultHandler.processResults(
        analyzed(PRODUCT_BUG, third, first, second), "test"));
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  private static void assertLocksGoFirst(int launches, Runnable task) {
    List<String> statements = statementsOf(task);
    int firstLock = firstIndexOf(statements, LAUNCH_LOCK);
    assertThat(statements.subList(0, firstLock)).as("before the lock")
        .noneMatch(s -> ITEM_ENTITY_READ.matcher(s).find())
        .noneMatch(s -> s.startsWith("update ") || s.startsWith("delete "))
        .noneMatch(s -> s.startsWith("insert ") && !s.contains("analytics_data"));
    assertThat(statements.subList(firstLock, firstLock + launches)).as("the locks")
        .allMatch(s -> s.contains(LAUNCH_LOCK));
    assertThat(statements.stream().filter(s -> s.contains(LAUNCH_LOCK))).hasSize(launches);
  }

  @Test
  void waitingWritersHoldNoRows() throws Exception {
    long suite = addSuite(LAUNCH_ID);
    List<Long> steps = addFailedSteps(LAUNCH_ID, suite, 10);
    insertItems();

    Connection holder = lockLaunch(LAUNCH_ID);
    List<Future<?>> writers = List.of(
        background.submit(() -> expectOk(edit(PRODUCT_BUG, "comment", steps.get(0), steps.get(1)))),
        background.submit(() -> expectOk(link("DEC-2", steps.get(2), steps.get(3)))),
        background.submit(() -> reset(steps.subList(4, 6))),
        background.submit(() -> analysisResultHandler.processResults(
            analyzed(PRODUCT_BUG, steps.get(6), steps.get(7)), "test")));
    awaitWaitingForLaunches(writers.size());

    helper("SELECT 1 FROM test_item ti JOIN test_item_results tir ON tir.result_id = ti.item_id"
        + " JOIN issue i ON i.issue_id = ti.item_id WHERE ti.launch_id = ? FOR UPDATE NOWAIT", LAUNCH_ID).rollback();
    holder.commit();
    for (Future<?> writer : writers) {
      writer.get(1, TimeUnit.MINUTES);
    }
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  /**
   * The sizes are the limits of the API: 300 items in a request, 100 results in a message. Every
   * statement makes the finishes of the launch wait. Before the locks went first a bulk edit of 300 items sent 2101
   * statements after the lock.
   */
  @Test
  void statementsUnderTheLock() {
    long suite = addSuite(LAUNCH_ID);
    Long[] steps = addFailedSteps(LAUNCH_ID, suite, 300).toArray(new Long[0]);
    insertItems();

    int edit = afterLock(statementsOf(() -> expectOk(edit(PRODUCT_BUG, null, steps))));
    int link = afterLock(statementsOf(() -> expectOk(link("DEC-3", steps))));
    int analysis = afterLock(statementsOf(() -> analysisResultHandler.processResults(
        analyzed(AUTOMATION_BUG, List.of(steps).subList(0, 100).toArray(new Long[0])), "test")));

    // 3003, 1504 and 1008 when the test was written. 1811, 313 and 610 when lazy associations are loaded in batches, see
    // hibernate.default_batch_fetch_size
    assertThat(edit).as("edit").isLessThanOrEqualTo(3050);
    assertThat(link).as("link").isLessThanOrEqualTo(1550);
    assertThat(analysis).as("analysis").isLessThanOrEqualTo(1050);
  }

  // ---------------------------------------------------------------------------------------------------------------
  // access rules and errors
  // ---------------------------------------------------------------------------------------------------------------

  @Test
  void errorsOfABulkEditAndNothingIsStored() throws Exception {
    long suite = addSuite(LAUNCH_ID);
    long step = addFailedSteps(LAUNCH_ID, suite, 1).getFirst();
    long withoutIssue = addStep(LAUNCH_ID, suite, FAILED, null);
    long passed = addStep(LAUNCH_ID, suite, PASSED, null);
    long retry = addRetry(step);
    insertItems();
    long analytics = analyticsRows();

    String missing = "Cannot update issue type for test item '" + MISSING_ITEM_ID + "', cause it is not found.";
    String noIssue = "Cannot update issue type for test item '" + withoutIssue
        + "', cause there is no info about actual issue type value.";
    String isRetry = "Test item = " + retry + " is a retry";
    expectRefused(edit(PRODUCT_BUG, null, step, MISSING_ITEM_ID), "[" + missing + "]");
    expectRefused(edit(PRODUCT_BUG, null, step, withoutIssue), "[" + noIssue + "]");
    expectRefused(edit(PRODUCT_BUG, null, step, retry), "[" + isRetry + "]");
    expectRefused(edit(PRODUCT_BUG, null, step, passed),
        "[Issue status update cannot be applied on PASSED test items, cause it is not allowed.]");
    expectRefused(edit(PRODUCT_BUG, null, step, suite), "[It is not allowed to update issue type for items with"
        + " descendants. Test item '" + suite + "' has descendants.]");
    expectRefused(edit(PRODUCT_BUG, null, MISSING_ITEM_ID, withoutIssue, retry),
        "[" + String.join(", ", missing, noIssue, isRetry) + "]");
    expectRefused(edit("zz999", null, step), "Invalid test item issue type definition 'zz999' is requested. Valid issue"
        + " types' locators are: [ti001, ab001, pb001, nd001, si001]");

    assertThat(issueTypeOf(step)).isEqualTo(TO_INVESTIGATE);
    assertThat(analyticsRows()).isEqualTo(analytics);
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  private static void expectRefused(MockHttpServletResponse response, String reason) throws Exception {
    assertThat(response.getStatus()).isEqualTo(400);
    assertThat(response.getContentAsString()).isEqualTo(
        "{\"errorCode\":40020,\"message\":\"Test items issue type cannot be resolved. " + reason + "\"}");
  }

  @Test
  void itemOfAnotherProjectIsRefusedAndItsLaunchIsNotLocked() throws Exception {
    // the user is a member of project 2, the launches of project 1 are foreign
    long own = addFailedSteps(OTHER_PROJECT_LAUNCH_ID, addSuite(OTHER_PROJECT_LAUNCH_ID), 1).getFirst();
    long foreign = addFailedSteps(LAUNCH_ID, addSuite(LAUNCH_ID), 1).getFirst();
    long foreignRetry = addRetry(foreign);
    insertItems();
    String user = oAuthHelper.getDefaultToken();
    // a lock of the foreign launch would make the requests wait
    lockLaunch(LAUNCH_ID);

    List<MockHttpServletResponse> answers = background.submit(() -> List.of(
        edit(user, DEFAULT_PROJECT_BASE_URL, PRODUCT_BUG, null, own, foreign),
        edit(user, DEFAULT_PROJECT_BASE_URL, PRODUCT_BUG, null, MISSING_ITEM_ID, foreign, own),
        edit(user, DEFAULT_PROJECT_BASE_URL, PRODUCT_BUG, null, own, foreignRetry),
        send(user, DEFAULT_PROJECT_BASE_URL + "/item/issue/link", linkBody("DEC-4", own, foreign)),
        send(user, DEFAULT_PROJECT_BASE_URL + "/item/issue/unlink", unlinkBody("DEC-4", own, foreign))
    )).get(1, TimeUnit.MINUTES);

    for (MockHttpServletResponse answer : answers) {
      assertThat(answer.getStatus()).isEqualTo(403);
      assertThat(answer.getContentAsString()).contains("Launch is not under the specified project.");
    }
    assertThat(issueTypeOf(own)).isEqualTo(TO_INVESTIGATE);
    assertThat(issueTypeOf(foreign)).isEqualTo(TO_INVESTIGATE);
  }

  @Test
  void administratorEditsAnItemOfAnotherProject() throws Exception {
    long own = addFailedSteps(LAUNCH_ID, addSuite(LAUNCH_ID), 1).getFirst();
    long other = addFailedSteps(OTHER_PROJECT_LAUNCH_ID, addSuite(OTHER_PROJECT_LAUNCH_ID), 1).getFirst();
    insertItems();

    oneAfterTheOther(OTHER_PROJECT_LAUNCH_ID, () -> expectOk(edit(PRODUCT_BUG, null, own, other)),
        () -> expectOk(edit(AUTOMATION_BUG, null, other, own)));

    assertThat(issueTypeOf(other)).isEqualTo(AUTOMATION_BUG);
    assertThat(countersThatDifferFromLeaves()).isEmpty();
  }

  @Test
  void linkSkipsAMissingItem() throws Exception {
    long step = addFailedSteps(LAUNCH_ID, addSuite(LAUNCH_ID), 1).getFirst();
    insertItems();

    expectOk(link("DEC-5", step, MISSING_ITEM_ID));

    assertThat(ticketsOf(step)).containsExactly("DEC-5");
  }

  // ---------------------------------------------------------------------------------------------------------------
  // helpers
  // ---------------------------------------------------------------------------------------------------------------

  /**
   * Starts the second task when the first one waits for a lock, and lets them go when both wait.
   */
  private void oneAfterTheOther(Runnable first, Runnable second) throws Exception {
    oneAfterTheOther(LAUNCH_ID, first, second);
  }

  private void oneAfterTheOther(long launchId, Runnable first, Runnable second) throws Exception {
    Connection holder = lockLaunch(launchId);
    Future<?> firstResult = background.submit(first);
    awaitWaitingForLaunches(1);
    Future<?> secondResult = background.submit(second);
    awaitWaitingForLaunches(2);
    holder.commit();
    firstResult.get(1, TimeUnit.MINUTES);
    secondResult.get(1, TimeUnit.MINUTES);
  }

  private Connection lockLaunch(long launchId) throws SQLException {
    return helper("SELECT pg_advisory_xact_lock(?)", launchId);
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

  private static void becomePassed(Connection connection, long itemId) throws SQLException {
    for (String sql : List.of("DELETE FROM issue WHERE issue_id = ?",
        "UPDATE test_item_results SET status = 'PASSED' WHERE result_id = ?")) {
      try (PreparedStatement statement = connection.prepareStatement(sql)) {
        statement.setLong(1, itemId);
        statement.executeUpdate();
      }
    }
  }

  private void awaitWaitingForLaunches(int expected) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    Integer waiting = null;
    while (System.nanoTime() < deadline) {
      waiting = jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted"
          + " AND classid = 0 AND objid BETWEEN ? AND ?", Integer.class, LAUNCH_ID, OTHER_PROJECT_LAUNCH_ID);
      if (waiting != null && waiting == expected) {
        return;
      }
      Thread.sleep(20);
    }
    throw new AssertionError("Sessions waiting for the locks of the launches: " + waiting + ", expected " + expected);
  }

  private MockHttpServletResponse edit(String type, String comment, Long... itemIds) {
    return edit(oAuthHelper.getSuperadminToken(), SUPERADMIN_PROJECT_BASE_URL, type, comment, itemIds);
  }

  private MockHttpServletResponse edit(String token, String project, String type, String comment, Long... itemIds) {
    String commentField = comment == null ? "" : ",\"comment\":\"" + comment + "\"";
    return send(token, project + "/item", Arrays.stream(itemIds)
        .map(id -> "{\"testItemId\":" + id + ",\"issue\":{\"issueType\":\"" + type + "\"" + commentField
            + ",\"autoAnalyzed\":false,\"ignoreAnalyzer\":false}}")
        .collect(Collectors.joining(",", "{\"issues\":[", "]}")));
  }

  private MockHttpServletResponse link(String ticket, Long... itemIds) {
    return send(oAuthHelper.getSuperadminToken(), SUPERADMIN_PROJECT_BASE_URL + "/item/issue/link",
        linkBody(ticket, itemIds));
  }

  private MockHttpServletResponse unlink(String ticket, Long... itemIds) {
    return send(oAuthHelper.getSuperadminToken(), SUPERADMIN_PROJECT_BASE_URL + "/item/issue/unlink",
        unlinkBody(ticket, itemIds));
  }

  private static String linkBody(String ticket, Long... itemIds) {
    return "{\"testItemIds\":" + List.of(itemIds) + ",\"issues\":[{\"ticketId\":\"" + ticket
        + "\",\"btsUrl\":\"http://bts.example.com\",\"btsProject\":\"DEC\",\"url\":\"http://bts.example.com/" + ticket
        + "\"}]}";
  }

  private static String unlinkBody(String ticket, Long... itemIds) {
    return "{\"testItemIds\":" + List.of(itemIds) + ",\"ticketIds\":[\"" + ticket + "\"]}";
  }

  private MockHttpServletResponse finish(long itemId, String status) {
    return send(oAuthHelper.getSuperadminToken(), SUPERADMIN_PROJECT_BASE_URL + "/item/" + itemUuid(itemId),
        "{\"launchUuid\":\"" + launchUuid(LAUNCH_ID) + "\",\"status\":\"" + status + "\",\"endTime\":\""
            + Instant.now() + "\"}");
  }

  private MockHttpServletResponse send(String token, String url, String body) {
    try {
      return mockMvc.perform(put(url).with(token(token)).contentType(APPLICATION_JSON).content(body)).andReturn()
          .getResponse();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static void expectOk(MockHttpServletResponse response) {
    if (response.getStatus() != 200) {
      try {
        throw new AssertionError(response.getStatus() + " " + response.getContentAsString());
      } catch (UnsupportedEncodingException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  private void reset(List<Long> itemIds) {
    new TransactionTemplate(transactionManager).executeWithoutResult(
        status -> updateTestItemHandler.resetItemsIssue(itemIds, PROJECT_ID, 1L, "superadmin"));
  }

  private static List<AnalyzedItemRs> analyzed(String locator, Long... itemIds) {
    return Arrays.stream(itemIds).map(id -> {
      AnalyzedItemRs result = new AnalyzedItemRs();
      result.setItemId(id);
      result.setLocator(locator);
      return result;
    }).toList();
  }

  private static List<String> statementsOf(Runnable task) {
    try (SqlStatements statements = SqlStatements.capture()) {
      task.run();
      return statements.list();
    }
  }

  private static int firstIndexOf(List<String> statements, String text) {
    for (int i = 0; i < statements.size(); i++) {
      if (statements.get(i).contains(text)) {
        return i;
      }
    }
    throw new AssertionError("No '" + text + "' statement in " + statements);
  }

  private static int afterLock(List<String> statements) {
    return statements.size() - firstIndexOf(statements, LAUNCH_LOCK) - 1;
  }

  /**
   * Runs every task on its own thread, all released at once, and returns a description of every task that failed.
   */
  private List<String> runInParallel(List<Runnable> tasks) throws Exception {
    Queue<String> failures = new ConcurrentLinkedQueue<>();
    CountDownLatch start = new CountDownLatch(1);
    List<Future<?>> futures = new ArrayList<>();
    ExecutorService executor = Executors.newFixedThreadPool(Math.min(tasks.size(), 16));
    try {
      for (Runnable task : tasks) {
        futures.add(CompletableFuture.runAsync(() -> {
          try {
            start.await();
            task.run();
          } catch (Throwable e) {
            failures.add(describe(e));
          }
        }, executor));
      }
      start.countDown();
      for (Future<?> future : futures) {
        future.get(5, TimeUnit.MINUTES);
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

  private long addSuite(long launchId) {
    long id = nextItemId++;
    paths.put(id, String.valueOf(id));
    itemRows.add(new Object[]{id, itemUuid(id), "SUITE " + id, "SUITE", String.valueOf(id), true, null, null, launchId});
    resultRows.add(new Object[]{id, FAILED, null});
    return id;
  }

  private List<Long> addFailedSteps(long launchId, long suite, int count) {
    return addSteps(launchId, suite, count, FAILED, TO_INVESTIGATE);
  }

  private List<Long> addSteps(long launchId, long suite, int count, String status, String locator) {
    List<Long> ids = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      ids.add(addStep(launchId, suite, status, locator));
    }
    return ids;
  }

  private long addStep(long launchId, long suite, String status, String locator) {
    long id = nextItemId++;
    String path = paths.get(suite) + "." + id;
    paths.put(id, path);
    itemRows.add(new Object[]{id, itemUuid(id), "STEP " + id, "STEP", path, false, suite, null, launchId});
    resultRows.add(new Object[]{id, status, locator});
    return id;
  }

  /**
   * Adds a retry of the item as {@code RetryRepository} leaves it: out of the tree and out of the launch.
   */
  private long addRetry(long mainItemId) {
    long id = nextItemId++;
    itemRows.add(new Object[]{id, itemUuid(id), "STEP " + id, "STEP", null, false, null, mainItemId, null});
    resultRows.add(new Object[]{id, FAILED, TO_INVESTIGATE});
    return id;
  }

  /**
   * Inserts the items with their issues and the counters that belong to them.
   */
  private void insertItems() {
    jdbc.batchUpdate("INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path, has_children,"
        + " parent_id, retry_of, launch_id, has_retries, has_stats, test_case_hash)"
        + " VALUES (?, ?, ?, CAST(? AS test_item_type_enum), now(), now(), CAST(? AS ltree), ?, ?, ?, ?, false, true,"
        + " 1)", itemRows);
    jdbc.batchUpdate("INSERT INTO test_item_results (result_id, status) VALUES (?, CAST(? AS status_enum))",
        resultRows.stream().map(row -> new Object[]{row[0], row[1]}).toList());
    jdbc.batchUpdate("INSERT INTO issue (issue_id, issue_type) SELECT ?, id FROM issue_type WHERE locator = ?",
        resultRows.stream().filter(row -> row[2] != null).map(row -> new Object[]{row[0], row[2]}).toList());
    jdbc.update(EXPECTED_COUNTERS + "INSERT INTO statistics (item_id, statistics_field_id, s_counter)"
        + " SELECT e.item_id, sf.sf_id, e.counter FROM expected_item e JOIN statistics_field sf ON sf.name = e.name",
        FIRST_ITEM_ID, LAST_ITEM_ID);
    jdbc.update(EXPECTED_COUNTERS + "INSERT INTO launch_statistics (launch_id, statistics_field_id, s_counter)"
        + " SELECT e.launch_id, sf.sf_id, e.counter FROM expected_launch e JOIN statistics_field sf"
        + " ON sf.name = e.name", FIRST_ITEM_ID, LAST_ITEM_ID);
    assertThat(countersThatDifferFromLeaves()).as("test data").isEmpty();
  }

  /**
   * Compares the counters of the items and of the launches with a recount of the finished leaves.
   */
  private List<Map<String, Object>> countersThatDifferFromLeaves() {
    List<Map<String, Object>> differences = new ArrayList<>(jdbc.queryForList(EXPECTED_COUNTERS + """
        , actual AS (
          SELECT s.item_id, sf.name, s.s_counter AS counter
          FROM statistics s JOIN statistics_field sf ON sf.sf_id = s.statistics_field_id
          WHERE s.item_id BETWEEN ? AND ? AND s.s_counter <> 0
        )
        SELECT coalesce(e.item_id, a.item_id) AS item_id, coalesce(e.name, a.name) AS name,
               e.counter AS expected, a.counter AS actual
        FROM expected_item e FULL JOIN actual a ON a.item_id = e.item_id AND a.name = e.name
        WHERE e.counter IS DISTINCT FROM a.counter
        LIMIT 10
        """, FIRST_ITEM_ID, LAST_ITEM_ID, FIRST_ITEM_ID, LAST_ITEM_ID));
    differences.addAll(jdbc.queryForList(EXPECTED_COUNTERS + """
        , actual AS (
          SELECT ls.launch_id, sf.name, ls.s_counter AS counter
          FROM launch_statistics ls JOIN statistics_field sf ON sf.sf_id = ls.statistics_field_id
          WHERE ls.launch_id BETWEEN ? AND ? AND ls.s_counter <> 0
        )
        SELECT coalesce(e.launch_id, a.launch_id) AS launch_id, coalesce(e.name, a.name) AS name,
               e.counter AS expected, a.counter AS actual
        FROM expected_launch e FULL JOIN actual a ON a.launch_id = e.launch_id AND a.name = e.name
        WHERE e.counter IS DISTINCT FROM a.counter
        """, FIRST_ITEM_ID, LAST_ITEM_ID, LAUNCH_ID, OTHER_PROJECT_LAUNCH_ID));
    return differences;
  }

  private String issueTypeOf(long itemId) {
    return jdbc.queryForList("SELECT it.locator FROM issue i JOIN issue_type it ON it.id = i.issue_type"
        + " WHERE i.issue_id = ?", String.class, itemId).stream().findFirst().orElse(null);
  }

  private List<String> ticketsOf(long itemId) {
    return jdbc.queryForList("SELECT t.ticket_id FROM issue_ticket it JOIN ticket t ON t.id = it.ticket_id"
        + " WHERE it.issue_id = ?", String.class, itemId);
  }

  private long analyticsRows() {
    return jdbc.queryForObject("SELECT count(*) FROM analytics_data", Long.class);
  }

  /**
   * What the activity log gets: "old type -> new type" of the two published events.
   */
  private List<String> defectTypeChanges() {
    ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
    verify(messageBus, timeout(10_000).times(2)).publish(any(), eq("domain.ItemIssueTypeDefinedEvent"),
        events.capture());
    return events.getAllValues().stream().map(event -> {
      TestItemActivityResource before = ((ItemIssueTypeDefinedEvent) event).getBefore();
      TestItemActivityResource after = ((ItemIssueTypeDefinedEvent) event).getAfter();
      return before.getIssueTypeLongName() + " -> " + after.getIssueTypeLongName();
    }).toList();
  }

  private static String launchUuid(long launchId) {
    return "dec-launch-" + launchId;
  }

  private static String itemUuid(long itemId) {
    return "dec-" + itemId;
  }
}
