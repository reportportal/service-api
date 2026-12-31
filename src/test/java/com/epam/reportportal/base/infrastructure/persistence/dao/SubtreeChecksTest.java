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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.epam.reportportal.base.core.item.impl.SqlStatements;
import com.epam.reportportal.base.core.statistics.repository.StatisticsRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.repository.Query;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/**
 * The status checks of the item finish compare statuses as enum values and select a subtree by a range of the path
 * instead of a pattern. Their results are compared here with the previous statements on a tree with every status.
 */
class SubtreeChecksTest extends BaseMvcTest {

  private static final long LAUNCH = 974001L;
  private static final long OTHER_LAUNCH = 974002L;
  private static final long ROOT = 97410L;
  private static final long TEST = 97411L;
  private static final long FIRST_LEAF = 97420L;
  private static final long RETRY = 97450L;
  private static final long EMPTY_ROOT = 97460L;
  /**
   * An item whose id, and so its path, continues the digits of {@link #ROOT}: it is not below it.
   */
  private static final long ROOT_WITH_LONGER_ID = 974100L;
  private static final long LEAF_OF_ROOT_WITH_LONGER_ID = 974101L;
  private static final long ITEM_OF_OTHER_LAUNCH = 97470L;

  private static final String OLD_HAS_ITEMS_IN_STATUS_BY_PARENT = """
      SELECT EXISTS (SELECT 1 FROM test_item ti JOIN test_item_results tir ON ti.item_id = tir.result_id
      WHERE ti.launch_id = :launchId AND ti.path::text LIKE :parentPath || '.%' AND ti.item_id != :parentId
        AND CAST(tir.status AS VARCHAR) IN (:statuses))
      """;
  private static final String OLD_HAS_DESCENDANTS_NOT_IN_STATUS = """
      SELECT EXISTS(SELECT 1 FROM test_item ti JOIN test_item_results tir ON ti.item_id = tir.result_id
      WHERE ti.parent_id = :parentId AND ti.retry_of IS NULL AND CAST(tir.status AS VARCHAR) NOT IN (:statuses))
      """;
  private static final String OLD_HAS_ROOT_ITEMS_WITH_STATUS_NOT_EQUAL = """
      SELECT exists(SELECT 1 FROM test_item ti JOIN test_item_results tir ON ti.item_id = tir.result_id
      WHERE ti.launch_id = :launchId AND ti.parent_id IS NULL AND ti.has_stats = TRUE
        AND CAST(tir.status AS VARCHAR) NOT IN (:statuses))
      """;

  @Autowired
  private TestItemRepository testItemRepository;

  @Autowired
  private LaunchRepository launchRepository;

  @Autowired
  private StatisticsRepository statisticsRepository;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private NamedParameterJdbcTemplate namedJdbcTemplate;

  @Test
  void checksGiveTheSameAnswersAsThePreviousStatements() {
    fillTree();
    List<String[]> statusSets = statusSets();
    Map<Long, String> parents = Map.of(ROOT, String.valueOf(ROOT), TEST, ROOT + "." + TEST,
        FIRST_LEAF, ROOT + "." + TEST + "." + FIRST_LEAF, EMPTY_ROOT, String.valueOf(EMPTY_ROOT),
        ROOT_WITH_LONGER_ID, String.valueOf(ROOT_WITH_LONGER_ID));
    Set<Boolean> answers = new HashSet<>();

    for (String[] statuses : statusSets) {
      List<String> statusList = Arrays.asList(statuses);
      for (Map.Entry<Long, String> parent : parents.entrySet()) {
        Boolean oldInStatus = namedJdbcTemplate.queryForObject(OLD_HAS_ITEMS_IN_STATUS_BY_PARENT,
            Map.of("launchId", LAUNCH, "parentPath", parent.getValue(), "parentId", parent.getKey(), "statuses",
                statusList), Boolean.class);
        assertEquals(oldInStatus,
            testItemRepository.hasItemsInStatusByParent(parent.getKey(), LAUNCH, parent.getValue(), statuses),
            "hasItemsInStatusByParent " + parent + " " + statusList);
        Boolean oldNotInStatus = namedJdbcTemplate.queryForObject(OLD_HAS_DESCENDANTS_NOT_IN_STATUS,
            Map.of("parentId", parent.getKey(), "statuses", statusList), Boolean.class);
        assertEquals(oldNotInStatus, testItemRepository.hasDescendantsNotInStatus(parent.getKey(), statuses),
            "hasDescendantsNotInStatus " + parent + " " + statusList);
        answers.add(oldInStatus);
        answers.add(oldNotInStatus);
      }
      for (long launchId : new long[]{LAUNCH, OTHER_LAUNCH, -1L}) {
        Boolean oldRoots = namedJdbcTemplate.queryForObject(OLD_HAS_ROOT_ITEMS_WITH_STATUS_NOT_EQUAL,
            Map.of("launchId", launchId, "statuses", statusList), Boolean.class);
        assertEquals(oldRoots, launchRepository.hasRootItemsWithStatusNotEqual(launchId, statuses),
            "hasRootItemsWithStatusNotEqual " + launchId + " " + statusList);
        answers.add(oldRoots);
      }
    }
    assertThat(answers).containsExactlyInAnyOrder(true, false);
  }

  @Test
  void subtreeOfItemWhoseIdIsPrefixOfAnotherIdDoesNotIncludeThatItem() {
    fillTree();

    // the only item to run is under ROOT_WITH_LONGER_ID
    assertFalse(testItemRepository.hasItemsInStatusByParent(ROOT, LAUNCH, String.valueOf(ROOT),
        StatusEnum.TO_RUN.name()));
    assertThat(testItemRepository.hasItemsInStatusByParent(ROOT_WITH_LONGER_ID, LAUNCH,
        String.valueOf(ROOT_WITH_LONGER_ID), StatusEnum.TO_RUN.name())).isTrue();
  }

  @Test
  void itemWithoutPathHasNoSubtree() {
    fillTree();

    assertFalse(testItemRepository.hasItemsInStatusByParent(RETRY, LAUNCH, null, StatusEnum.PASSED.name(),
        StatusEnum.FAILED.name()));
  }

  /**
   * With a prepared statement the planner does not know the parent path. The range can still use the index on the
   * path text, where the pattern could not.
   */
  @Test
  void subtreeCheckUsesPathIndexWithGenericPlan() throws Exception {
    final long root = 98_000_000L;
    final int items = 50_000;
    insertLaunch(LAUNCH);
    // triggers and foreign key checks are switched off only to fill the table quickly; the data is consistent
    jdbcTemplate.execute("SET LOCAL session_replication_role = replica");
    jdbcTemplate.update("INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path,"
        + " has_children, has_retries, has_stats, parent_id, launch_id, test_case_hash)"
        + " VALUES (?, 'a6-root', 'root', 'SUITE', now(), now(), text2ltree(CAST(? AS varchar)), true, false, true,"
        + " NULL, ?, 1)", root, root, LAUNCH);
    jdbcTemplate.update("INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path,"
        + " has_children, has_retries, has_stats, parent_id, launch_id, test_case_hash)"
        + " SELECT ? + g, 'a6-' || g, 'step', 'STEP', now(), now(), text2ltree(? || '.' || (? + g)), false, false,"
        + " true, ?, ?, 1 FROM generate_series(1, ?) g", root, String.valueOf(root), root, root, LAUNCH, items);
    jdbcTemplate.update("INSERT INTO test_item_results (result_id, status) SELECT item_id, 'PASSED' FROM test_item"
        + " WHERE launch_id = ?", LAUNCH);
    jdbcTemplate.execute("SET LOCAL session_replication_role = origin");
    jdbcTemplate.execute("ANALYZE test_item");
    jdbcTemplate.execute("ANALYZE test_item_results");

    String query = TestItemRepository.class.getMethod("hasItemsInStatusByParent", Long.class, Long.class,
        String.class, String[].class).getAnnotation(Query.class).value();
    String prepared = query.replace(":launchId", "$1").replace(":parentPath", "$2").replace(":parentId", "$3")
        .replace(":statuses", "$4");
    jdbcTemplate.execute("SET LOCAL plan_cache_mode = force_generic_plan");
    jdbcTemplate.execute("PREPARE a6_subtree_check (bigint, text, bigint, varchar[]) AS " + prepared);
    try {
      List<String> plan = jdbcTemplate.queryForList(
          "EXPLAIN EXECUTE a6_subtree_check(" + LAUNCH + ", '" + root + "', " + root + ", '{IN_PROGRESS}')",
          String.class);

      assertThat(String.join("\n", plan)).contains("test_item_path_idx").doesNotContain("Seq Scan on test_item ");
    } finally {
      jdbcTemplate.execute("DEALLOCATE a6_subtree_check");
    }
    assertFalse(testItemRepository.hasItemsInStatusByParent(root, LAUNCH, String.valueOf(root),
        StatusEnum.IN_PROGRESS.name()));
    assertThat(testItemRepository.hasItemsInStatusByParent(root, LAUNCH, String.valueOf(root),
        StatusEnum.PASSED.name())).isTrue();
  }

  @Test
  void statisticsOfItemAreDeletedWithOneStatement() {
    fillTree();
    Long field = jdbcTemplate.queryForObject(
        "SELECT sf_id FROM statistics_field WHERE name = 'statistics$defects$to_investigate$total'", Long.class);
    Long otherField = jdbcTemplate.queryForObject(
        "SELECT sf_id FROM statistics_field WHERE name = 'statistics$defects$to_investigate$ti001'", Long.class);
    for (long item : new long[]{FIRST_LEAF, FIRST_LEAF + 1}) {
      for (Long statisticsField : List.of(field, otherField)) {
        jdbcTemplate.update("INSERT INTO statistics (s_counter, statistics_field_id, item_id) VALUES (1, ?, ?)",
            statisticsField, item);
      }
    }

    List<String> statements;
    try (SqlStatements sql = SqlStatements.capture()) {
      statisticsRepository.deleteByItemId(FIRST_LEAF);
      statisticsRepository.flush();
      statements = sql.list();
    }

    assertThat(statements).hasSize(1);
    assertThat(statements.getFirst()).startsWith("delete from statistics");
    assertEquals(0, jdbcTemplate.queryForObject("SELECT count(*) FROM statistics WHERE item_id = ?",
        Integer.class, FIRST_LEAF));
    assertEquals(2, jdbcTemplate.queryForObject("SELECT count(*) FROM statistics WHERE item_id = ?",
        Integer.class, FIRST_LEAF + 1));
  }

  /**
   * ROOT -> TEST -> one leaf per status, and a retry of the first leaf; an empty root; a root whose id continues the
   * digits of ROOT, with one leaf; an item of another launch with a path below ROOT.
   */
  private void fillTree() {
    insertLaunch(LAUNCH);
    insertLaunch(OTHER_LAUNCH);
    item(ROOT, String.valueOf(ROOT), null, null, LAUNCH, StatusEnum.FAILED);
    item(TEST, ROOT + "." + TEST, ROOT, null, LAUNCH, StatusEnum.INTERRUPTED);
    long leaf = FIRST_LEAF;
    for (StatusEnum status : StatusEnum.values()) {
      if (status != StatusEnum.TO_RUN) {
        item(leaf, ROOT + "." + TEST + "." + leaf, TEST, null, LAUNCH, status);
        leaf++;
      }
    }
    item(RETRY, null, TEST, FIRST_LEAF, null, StatusEnum.CANCELLED);
    item(EMPTY_ROOT, String.valueOf(EMPTY_ROOT), null, null, LAUNCH, StatusEnum.PASSED);
    item(ROOT_WITH_LONGER_ID, String.valueOf(ROOT_WITH_LONGER_ID), null, null, LAUNCH, StatusEnum.PASSED);
    item(LEAF_OF_ROOT_WITH_LONGER_ID, ROOT_WITH_LONGER_ID + "." + LEAF_OF_ROOT_WITH_LONGER_ID,
        ROOT_WITH_LONGER_ID, null, LAUNCH, StatusEnum.TO_RUN);
    item(ITEM_OF_OTHER_LAUNCH, ROOT + "." + ITEM_OF_OTHER_LAUNCH, null, null, OTHER_LAUNCH, StatusEnum.STOPPED);
  }

  private static List<String[]> statusSets() {
    List<String[]> sets = new ArrayList<>();
    for (StatusEnum status : StatusEnum.values()) {
      sets.add(new String[]{status.name()});
    }
    sets.add(new String[]{StatusEnum.PASSED.name(), StatusEnum.INFO.name(), StatusEnum.WARN.name()});
    sets.add(new String[]{StatusEnum.FAILED.name(), StatusEnum.SKIPPED.name()});
    sets.add(Arrays.stream(StatusEnum.values()).map(Enum::name).toArray(String[]::new));
    return sets;
  }

  private void insertLaunch(long id) {
    jdbcTemplate.update("INSERT INTO launch (id, uuid, project_id, user_id, name, start_time, last_modified, mode,"
        + " status) VALUES (?, ?, 1, 1, 'subtree checks', now(), now(), 'DEFAULT', 'IN_PROGRESS')", id,
        "subtree-checks-" + id);
  }

  private void item(long id, String path, Long parentId, Long retryOf, Long launchId, StatusEnum status) {
    jdbcTemplate.update("INSERT INTO test_item (item_id, uuid, name, type, start_time, last_modified, path,"
            + " has_children, has_retries, has_stats, parent_id, retry_of, launch_id, test_case_hash) VALUES (?, ?,"
            + " 'item', 'STEP', now(), now(), CAST(? AS ltree), false, false, true, ?, ?, ?, 1)",
        id, "subtree-checks-" + id, path, parentId, retryOf, launchId);
    jdbcTemplate.update("INSERT INTO test_item_results (result_id, status) VALUES (?, CAST(? AS status_enum))", id,
        status.name());
  }
}
