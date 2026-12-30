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

package com.epam.reportportal.base.core.statistics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.epam.reportportal.base.core.statistics.repository.StatisticsRepository;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Checks {@link StatisticsRepository#incrementIfEligible} against the three statements it replaces: the same items
 * are counted, with the same fields, and exactly once.
 */
class StatisticsRepositoryIncrementIfEligibleTest extends BaseMvcTest {

  private static final long LAUNCH = 970001L;
  private static final long SUITE = 971001L;
  private static final long STEP = 971002L;
  private static final long BEFORE_METHOD = 971003L;
  private static final long NESTED_STEP = 971004L;
  private static final long RETRY = 971005L;
  private static final long TEST_WITH_CHILDREN = 971006L;
  private static final long SECOND_STEP = 971007L;

  private static final Long[] NO_FIELDS = new Long[0];

  @Autowired
  private StatisticsRepository statisticsRepository;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  private Long total;
  private Long failed;
  private Long toInvestigate;
  private Long toInvestigateTotal;

  @BeforeEach
  void fill() {
    jdbcTemplate.update("INSERT INTO launch (id, uuid, project_id, user_id, name, start_time, last_modified, mode,"
        + " status) VALUES (?, 'a1-counters-launch', 1, 1, 'a1 counters', now(), now(), 'DEFAULT', 'IN_PROGRESS')",
        LAUNCH);
    item(SUITE, "SUITE", String.valueOf(SUITE), null, true, true, null, LAUNCH);
    item(STEP, "STEP", SUITE + "." + STEP, SUITE, false, true, null, LAUNCH);
    item(BEFORE_METHOD, "BEFORE_METHOD", SUITE + "." + BEFORE_METHOD, SUITE, false, true, null, LAUNCH);
    item(NESTED_STEP, "STEP", SUITE + "." + STEP + "." + NESTED_STEP, STEP, false, false, null, LAUNCH);
    item(RETRY, "STEP", null, SUITE, false, true, STEP, null);
    item(TEST_WITH_CHILDREN, "STEP", SUITE + "." + TEST_WITH_CHILDREN, SUITE, true, true, null, LAUNCH);
    item(SECOND_STEP, "STEP", SUITE + "." + SECOND_STEP, SUITE, false, true, null, LAUNCH);

    total = field("statistics$executions$total");
    failed = field("statistics$executions$failed");
    toInvestigate = field("statistics$defects$to_investigate$ti001");
    toInvestigateTotal = field("statistics$defects$to_investigate$total");
  }

  @Test
  void stepIsCountedForItselfAncestorsAndLaunch() {
    int rows = statisticsRepository.incrementIfEligible(STEP, LAUNCH, path(SUITE, STEP),
        new Long[]{failed, total}, NO_FIELDS);

    assertEquals(4, rows);
    assertEquals(Map.of(failed, 1, total, 1), itemCounters(STEP));
    assertEquals(Map.of(failed, 1, total, 1), itemCounters(SUITE));
    assertEquals(Map.of(failed, 1, total, 1), launchCounters());
  }

  @Test
  void stepWithIssueGetsExecutionAndDefectCounters() {
    int rows = statisticsRepository.incrementIfEligible(STEP, LAUNCH, path(SUITE, STEP),
        new Long[]{failed, total}, new Long[]{toInvestigate, toInvestigateTotal});

    Map<Long, Integer> expected = Map.of(failed, 1, total, 1, toInvestigate, 1, toInvestigateTotal, 1);
    assertEquals(8, rows);
    assertEquals(expected, itemCounters(STEP));
    assertEquals(expected, itemCounters(SUITE));
    assertEquals(expected, launchCounters());
  }

  @Test
  void failedBeforeMethodGetsDefectCountersOnly() {
    int rows = statisticsRepository.incrementIfEligible(BEFORE_METHOD, LAUNCH, path(SUITE, BEFORE_METHOD),
        new Long[]{failed, total}, new Long[]{toInvestigate, toInvestigateTotal});

    Map<Long, Integer> expected = Map.of(toInvestigate, 1, toInvestigateTotal, 1);
    assertEquals(4, rows);
    assertEquals(expected, itemCounters(BEFORE_METHOD));
    assertEquals(expected, itemCounters(SUITE));
    assertEquals(expected, launchCounters());
  }

  @Test
  void secondCallForSameItemChangesNothing() {
    statisticsRepository.incrementIfEligible(STEP, LAUNCH, path(SUITE, STEP), new Long[]{failed, total},
        new Long[]{toInvestigate, toInvestigateTotal});

    int rows = statisticsRepository.incrementIfEligible(STEP, LAUNCH, path(SUITE, STEP),
        new Long[]{failed, total}, new Long[]{toInvestigate, toInvestigateTotal});

    Map<Long, Integer> expected = Map.of(failed, 1, total, 1, toInvestigate, 1, toInvestigateTotal, 1);
    assertEquals(0, rows);
    assertEquals(expected, itemCounters(STEP));
    assertEquals(expected, itemCounters(SUITE));
    assertEquals(expected, launchCounters());
  }

  @Test
  void secondItemIncrementsExistingCounters() {
    statisticsRepository.incrementIfEligible(STEP, LAUNCH, path(SUITE, STEP), new Long[]{failed, total},
        NO_FIELDS);

    statisticsRepository.incrementIfEligible(SECOND_STEP, LAUNCH, path(SUITE, SECOND_STEP),
        new Long[]{failed, total}, new Long[]{toInvestigate, toInvestigateTotal});

    assertEquals(Map.of(failed, 1, total, 1), itemCounters(STEP));
    assertEquals(Map.of(failed, 1, total, 1, toInvestigate, 1, toInvestigateTotal, 1),
        itemCounters(SECOND_STEP));
    assertEquals(Map.of(failed, 2, total, 2, toInvestigate, 1, toInvestigateTotal, 1), itemCounters(SUITE));
    assertEquals(Map.of(failed, 2, total, 2, toInvestigate, 1, toInvestigateTotal, 1), launchCounters());
  }

  @Test
  void itemWithDefectCountersOnlyIsNotCountedAgain() {
    // an issue defined while the item was in progress: the item has statistics rows, as hasStatistics() saw it
    jdbcTemplate.update("INSERT INTO statistics (s_counter, statistics_field_id, item_id) VALUES (1, ?, ?)",
        toInvestigateTotal, STEP);

    int rows = statisticsRepository.incrementIfEligible(STEP, LAUNCH, path(SUITE, STEP),
        new Long[]{failed, total}, new Long[]{toInvestigate, toInvestigateTotal});

    assertEquals(0, rows);
    assertEquals(Map.of(toInvestigateTotal, 1), itemCounters(STEP));
    assertEquals(Map.of(), itemCounters(SUITE));
    assertEquals(Map.of(), launchCounters());
  }

  @Test
  void nestedStepRetryAndItemWithChildrenAreNotCounted() {
    Long[] exec = new Long[]{failed, total};
    Long[] defect = new Long[]{toInvestigate, toInvestigateTotal};

    assertEquals(0, statisticsRepository.incrementIfEligible(NESTED_STEP, LAUNCH,
        path(SUITE, STEP, NESTED_STEP), exec, defect));
    assertEquals(0, statisticsRepository.incrementIfEligible(RETRY, LAUNCH, path(SUITE, RETRY), exec, defect));
    assertEquals(0, statisticsRepository.incrementIfEligible(TEST_WITH_CHILDREN, LAUNCH,
        path(SUITE, TEST_WITH_CHILDREN), exec, defect));
    assertEquals(0, statisticsRepository.incrementIfEligible(-1L, LAUNCH, path(SUITE, -1L), exec, defect));

    assertEquals(0, jdbcTemplate.queryForObject(
        "SELECT count(*) FROM statistics s JOIN test_item ti ON ti.item_id = s.item_id"
            + " WHERE ti.launch_id = ? OR ti.item_id = ?", Integer.class, LAUNCH, RETRY));
    assertEquals(Map.of(), launchCounters());
  }

  @Test
  void countedItemWithoutFieldsWritesNothing() {
    int rows = statisticsRepository.incrementIfEligible(BEFORE_METHOD, LAUNCH, path(SUITE, BEFORE_METHOD),
        new Long[]{failed, total}, NO_FIELDS);

    assertEquals(0, rows);
    assertEquals(Map.of(), itemCounters(SUITE));
    assertEquals(Map.of(), launchCounters());
  }

  /**
   * The launch counters are written by a data-modifying WITH part the main statement never reads. It must run even
   * when the main insert selects no rows at all (an empty path cannot happen in the application, it is used here
   * to switch the main insert off).
   */
  @Test
  void launchCountersDoNotDependOnRowsOfMainInsert() {
    int rows = statisticsRepository.incrementIfEligible(STEP, LAUNCH, NO_FIELDS, new Long[]{failed, total},
        NO_FIELDS);

    assertEquals(0, rows);
    assertEquals(Map.of(failed, 1, total, 1), launchCounters());
  }

  private void item(long id, String type, String path, Long parentId, boolean hasChildren, boolean hasStats,
      Long retryOf, Long launchId) {
    jdbcTemplate.update("INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path,"
            + " has_children, has_retries, has_stats, parent_id, retry_of, launch_id, test_case_hash)"
            + " VALUES (?, ?, ?, CAST(? AS test_item_type_enum), now(), now(), CAST(? AS ltree), ?, false, ?, ?,"
            + " ?, ?, 1)",
        id, "a1-counters-" + id, "item " + id, type, path, hasChildren, hasStats, parentId, retryOf, launchId);
    jdbcTemplate.update("INSERT INTO test_item_results (result_id, status) VALUES (?, 'FAILED')", id);
  }

  private Long field(String name) {
    jdbcTemplate.update("INSERT INTO statistics_field (name) VALUES (?) ON CONFLICT DO NOTHING", name);
    return jdbcTemplate.queryForObject("SELECT sf_id FROM statistics_field WHERE name = ?", Long.class, name);
  }

  private static Long[] path(Long... ids) {
    return ids;
  }

  private Map<Long, Integer> itemCounters(long itemId) {
    return counters(jdbcTemplate.queryForList(
        "SELECT statistics_field_id AS field, s_counter AS counter FROM statistics WHERE item_id = ?", itemId));
  }

  private Map<Long, Integer> launchCounters() {
    return counters(jdbcTemplate.queryForList(
        "SELECT statistics_field_id AS field, s_counter AS counter FROM launch_statistics WHERE launch_id = ?",
        LAUNCH));
  }

  private static Map<Long, Integer> counters(List<Map<String, Object>> rows) {
    return rows.stream().collect(Collectors.toMap(row -> ((Number) row.get("field")).longValue(),
        row -> ((Number) row.get("counter")).intValue()));
  }
}
