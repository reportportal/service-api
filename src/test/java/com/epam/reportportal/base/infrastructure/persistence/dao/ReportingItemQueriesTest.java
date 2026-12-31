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

package com.epam.reportportal.base.infrastructure.persistence.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries.ItemState;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ReportingItemQueriesTest extends BaseMvcTest {

  private static final long LAUNCH = 972001L;
  private static final long SUITE = 973001L;
  private static final long TEST = 973002L;
  private static final long STEP = 973003L;
  private static final long WITHOUT_RESULTS = 973004L;

  @Autowired
  private ReportingItemQueries reportingItemQueries;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @BeforeEach
  void fill() {
    jdbcTemplate.update("INSERT INTO launch (id, uuid, project_id, user_id, name, start_time, last_modified, mode,"
        + " status) VALUES (?, 'item-queries-launch', 1, 1, 'item queries', now(), now(), 'DEFAULT', 'IN_PROGRESS')",
        LAUNCH);
    item(SUITE, "SUITE", "suite", String.valueOf(SUITE), null, true);
    item(TEST, "TEST", "test", SUITE + "." + TEST, SUITE, true);
    item(STEP, "STEP", "step", SUITE + "." + TEST + "." + STEP, TEST, false);
    item(WITHOUT_RESULTS, "STEP", null, SUITE + "." + WITHOUT_RESULTS, SUITE, false);
    results(SUITE, "IN_PROGRESS");
    results(TEST, "INTERRUPTED");
    results(STEP, "FAILED");
    jdbcTemplate.update("INSERT INTO issue (issue_id, issue_type) VALUES (?, 1)", TEST);
    jdbcTemplate.update("INSERT INTO issue (issue_id, issue_type) VALUES (?, 1)", STEP);
  }

  @Test
  void stateOfItemWithChildrenWithoutIssue() {
    assertEquals(Optional.of(new ItemState(true, StatusEnum.IN_PROGRESS, false)),
        reportingItemQueries.findItemState(SUITE));
  }

  @Test
  void stateOfItemWithChildrenAndIssue() {
    assertEquals(Optional.of(new ItemState(true, StatusEnum.INTERRUPTED, true)),
        reportingItemQueries.findItemState(TEST));
  }

  @Test
  void stateOfLeafWithIssue() {
    assertEquals(Optional.of(new ItemState(false, StatusEnum.FAILED, true)),
        reportingItemQueries.findItemState(STEP));
  }

  @Test
  void stateOfItemWithoutResultsHasNoStatus() {
    assertEquals(Optional.of(new ItemState(false, null, false)),
        reportingItemQueries.findItemState(WITHOUT_RESULTS));
  }

  @Test
  void noStateOfMissingItem() {
    assertTrue(reportingItemQueries.findItemState(-1L).isEmpty());
  }

  @Test
  void namesByIdsWithMissingItemAndMissingName() {
    Map<Long, String> names = reportingItemQueries.findNamesByIds(List.of(SUITE, TEST, WITHOUT_RESULTS, -1L));

    Map<Long, String> expected = new HashMap<>();
    expected.put(SUITE, "suite");
    expected.put(TEST, "test");
    expected.put(WITHOUT_RESULTS, null);
    assertEquals(expected, names);
  }

  @Test
  void namesOfNoIds() {
    assertTrue(reportingItemQueries.findNamesByIds(List.of()).isEmpty());
  }

  private void item(long id, String type, String name, String path, Long parentId, boolean hasChildren) {
    jdbcTemplate.update("INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path,"
            + " has_children, has_retries, has_stats, parent_id, launch_id, test_case_hash) VALUES (?, ?, ?,"
            + " CAST(? AS test_item_type_enum), now(), now(), CAST(? AS ltree), ?, false, true, ?, ?, 1)",
        id, "item-queries-" + id, name, type, path, hasChildren, parentId, LAUNCH);
  }

  private void results(long id, String status) {
    jdbcTemplate.update("INSERT INTO test_item_results (result_id, status) VALUES (?, CAST(? AS status_enum))",
        id, status);
  }
}
