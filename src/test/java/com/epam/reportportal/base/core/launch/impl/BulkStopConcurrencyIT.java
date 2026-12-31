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

package com.epam.reportportal.base.core.launch.impl;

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
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A bulk stop needs the locks of all its launches. It takes them first, in the order of the ids, so it cannot wait in a
 * circle with another bulk stop or with a bulk defect edit over the same launches.
 * <p>
 * The requests go through MockMvc without a test-managed transaction, on committed data that is removed afterwards.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class BulkStopConcurrencyIT extends BaseMvcTest {

  private static final long FIRST = 9_610_001L;
  private static final long SECOND = 9_610_002L;
  private static final long THIRD = 9_610_003L;
  private static final long LAST = 9_610_099L;
  private static final int ITEMS_PER_LAUNCH = 7;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private DataSource dataSource;

  private ExecutorService background;

  @BeforeEach
  void setUp() {
    removeTestData();
    background = Executors.newFixedThreadPool(16);
  }

  @AfterEach
  void tearDown() throws InterruptedException {
    background.shutdownNow();
    background.awaitTermination(1, TimeUnit.MINUTES);
    removeTestData();
  }

  private void removeTestData() {
    jdbc.update("DELETE FROM launch WHERE id BETWEEN ? AND ?", FIRST, LAST);
    jdbc.update("DELETE FROM test_item_deleted WHERE item_id BETWEEN ? AND ?", FIRST * 10, LAST * 10 + 9);
    jdbc.update("DELETE FROM launch_number WHERE launch_name LIKE 'bulk stop %'");
  }

  /**
   * A helper holds the lock of the second launch until both requests wait. In the order of the request the first one
   * would hold launch 1 and the second one launch 3 by then, and each would need the launch of the other.
   */
  @Test
  void bulkStopsInOppositeOrderDoNotDeadlock() throws Exception {
    List.of(FIRST, SECOND, THIRD).forEach(this::insertLaunch);

    List<MockHttpServletResponse> answers;
    try (Connection holder = lockLaunch(SECOND)) {
      Future<MockHttpServletResponse> forward = background.submit(() -> stop(FIRST, SECOND, THIRD));
      awaitWaitingForLaunches(1);
      Future<MockHttpServletResponse> backward = background.submit(() -> stop(THIRD, SECOND, FIRST));
      awaitWaitingForLaunches(2);
      holder.commit();
      answers = List.of(forward.get(1, TimeUnit.MINUTES), backward.get(1, TimeUnit.MINUTES));
    }

    // the answers keep the order of the request; the second request finds the launches stopped
    assertThat(answers.get(0).getStatus()).as(answers.get(0).getContentAsString()).isEqualTo(200);
    assertThat(answers.get(0).getContentAsString())
        .containsSubsequence(String.valueOf(FIRST), String.valueOf(SECOND), String.valueOf(THIRD));
    assertThat(answers.get(1).getStatus()).as(answers.get(1).getContentAsString()).isEqualTo(406);
    assertThat(jdbc.queryForList("SELECT CAST(status AS varchar) FROM launch WHERE id BETWEEN ? AND ?", String.class,
        FIRST, THIRD)).containsOnly("STOPPED");
  }

  @Test
  void bulkStopsBulkEditsAndFinishesTogether() throws Exception {
    Random random = new Random(5);
    List<String> serverErrors = new ArrayList<>();
    for (int round = 0; round < 10; round++) {
      long base = FIRST + round * 3L;
      Long[] launches = {base, base + 1, base + 2};
      Arrays.stream(launches).forEach(this::insertLaunch);
      Long[] reversed = {base + 2, base + 1, base};
      List<Callable<MockHttpServletResponse>> requests = new ArrayList<>();
      requests.add(() -> stop(launches));
      requests.add(() -> stop(reversed));
      requests.add(() -> edit("pb001", launches));
      requests.add(() -> edit("ab001", reversed));
      for (long launch : launches) {
        LongStream.range(3, ITEMS_PER_LAUNCH).forEach(i -> requests.add(() -> finish(launch, launch * 10 + i)));
      }
      Collections.shuffle(requests, random);
      for (Future<MockHttpServletResponse> answer : background.invokeAll(requests)) {
        MockHttpServletResponse response = answer.get();
        if (response.getStatus() >= 500) {
          serverErrors.add(response.getContentAsString());
        }
      }
    }
    assertThat(serverErrors).isEmpty();
  }

  /**
   * The user is a member of project 2 only. Another session holds the lock of the launch of project 1: a request that
   * asked for this lock would wait and not be answered.
   */
  @Test
  void launchOfAnotherProjectIsRefusedAndNotLocked() throws Exception {
    insertLaunch(FIRST, 1);
    insertLaunch(SECOND, 2);
    List<Callable<MockHttpServletResponse>> requests = List.of(
        () -> stopAsMemberOfProjectTwo("/launch/stop", bulkStopBody(SECOND, FIRST)),
        () -> stopAsMemberOfProjectTwo("/launch/stop", bulkStopBody(FIRST, SECOND)),
        () -> stopAsMemberOfProjectTwo("/launch/" + FIRST + "/stop", stopBody()));
    for (Callable<MockHttpServletResponse> request : requests) {
      expectAccessDenied(request.call());
    }

    try (Connection holder = lockLaunch(FIRST)) {
      for (Callable<MockHttpServletResponse> request : requests) {
        expectAccessDenied(background.submit(request).get(20, TimeUnit.SECONDS));
      }
      holder.rollback();
    }

    assertThat(jdbc.queryForList("SELECT CAST(status AS varchar) FROM launch WHERE id BETWEEN ? AND ?", String.class,
        FIRST, SECOND)).containsOnly("IN_PROGRESS");
    assertThat(stopAsMemberOfProjectTwo("/launch/stop", bulkStopBody(SECOND)).getStatus()).isEqualTo(200);
  }

  private static void expectAccessDenied(MockHttpServletResponse answer) throws Exception {
    assertThat(answer.getStatus()).isEqualTo(403);
    assertThat(answer.getContentAsString())
        .isEqualTo("{\"errorCode\":4003,\"message\":\"You do not have enough permissions.\"}");
  }

  @Test
  void aMissingLaunchFailsTheWholeRequest() throws Exception {
    insertLaunch(FIRST);

    MockHttpServletResponse answer = stop(FIRST, LAST);

    assertThat(answer.getStatus()).isEqualTo(404);
    assertThat(answer.getContentAsString()).contains("Launch '" + LAST + "' not found");
    assertThat(jdbc.queryForObject("SELECT CAST(status AS varchar) FROM launch WHERE id = ?", String.class, FIRST))
        .isEqualTo("IN_PROGRESS");
  }

  private MockHttpServletResponse stop(Long... launches) throws Exception {
    return send("/launch/stop", bulkStopBody(launches));
  }

  private static String bulkStopBody(Long... launches) {
    return Arrays.stream(launches).map(id -> "\"" + id + "\":" + stopBody())
        .collect(Collectors.joining(",", "{\"entities\":{", "}}"));
  }

  private static String stopBody() {
    return "{\"endTime\":\"" + Instant.now() + "\"}";
  }

  private MockHttpServletResponse stopAsMemberOfProjectTwo(String path, String body) throws Exception {
    return send(oAuthHelper.getDefaultToken(), DEFAULT_PROJECT_BASE_URL + path, body);
  }

  private Connection lockLaunch(long launchId) throws SQLException {
    Connection holder = dataSource.getConnection();
    holder.setAutoCommit(false);
    try (PreparedStatement lock = holder.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
      lock.setLong(1, launchId);
      lock.execute();
    }
    return holder;
  }

  /**
   * Edits the two failed steps of every launch.
   */
  private MockHttpServletResponse edit(String type, Long... launches) throws Exception {
    return send("/item", Arrays.stream(launches).flatMap(id -> List.of(id * 10 + 1, id * 10 + 2).stream())
        .map(id -> "{\"testItemId\":" + id + ",\"issue\":{\"issueType\":\"" + type + "\"}}")
        .collect(Collectors.joining(",", "{\"issues\":[", "]}")));
  }

  private MockHttpServletResponse finish(long launch, long item) throws Exception {
    return send("/item/bs-" + item, "{\"launchUuid\":\"bs-launch-" + launch
        + "\",\"status\":\"PASSED\",\"endTime\":\"" + Instant.now() + "\"}");
  }

  private MockHttpServletResponse send(String path, String body) throws Exception {
    return send(oAuthHelper.getSuperadminToken(), SUPERADMIN_PROJECT_BASE_URL + path, body);
  }

  private MockHttpServletResponse send(String token, String url, String body) throws Exception {
    return mockMvc.perform(put(url).with(token(token)).contentType(APPLICATION_JSON).content(body)).andReturn()
        .getResponse();
  }

  /**
   * A launch in progress with one suite, two failed steps and steps in progress.
   */
  private void insertLaunch(long launchId) {
    insertLaunch(launchId, 1);
  }

  private void insertLaunch(long launchId, long projectId) {
    jdbc.update("INSERT INTO launch (id, uuid, project_id, user_id, name, start_time, last_modified, mode, status)"
        + " VALUES (?, ?, ?, 1, ?, now(), now(), 'DEFAULT', 'IN_PROGRESS')", launchId, "bs-launch-" + launchId, projectId,
        "bulk stop " + launchId);
    long suite = launchId * 10;
    for (long id = suite; id < suite + ITEMS_PER_LAUNCH; id++) {
      boolean isSuite = id == suite;
      boolean isFailed = id == suite + 1 || id == suite + 2;
      jdbc.update("INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path, has_children,"
              + " parent_id, launch_id, has_retries, has_stats, test_case_hash) VALUES (?, ?, 'item',"
              + " CAST(? AS test_item_type_enum), now(), now(), CAST(? AS ltree), ?, ?, ?, false, true, 1)", id,
          "bs-" + id, isSuite ? "SUITE" : "STEP", isSuite ? "" + id : suite + "." + id, isSuite,
          isSuite ? null : suite, launchId);
      jdbc.update("INSERT INTO test_item_results (result_id, status) VALUES (?, CAST(? AS status_enum))", id,
          isFailed ? "FAILED" : "IN_PROGRESS");
      if (isFailed) {
        jdbc.update("INSERT INTO issue (issue_id, issue_type) SELECT ?, id FROM issue_type WHERE locator = 'ti001'",
            id);
      }
    }
  }

  private void awaitWaitingForLaunches(int expected) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    Integer waiting = null;
    while (System.nanoTime() < deadline) {
      waiting = jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted"
          + " AND classid = 0 AND objid BETWEEN ? AND ?", Integer.class, FIRST, LAST);
      if (waiting != null && waiting == expected) {
        return;
      }
      Thread.sleep(20);
    }
    throw new AssertionError("Sessions waiting for the locks of the launches: " + waiting + ", expected " + expected);
  }
}
