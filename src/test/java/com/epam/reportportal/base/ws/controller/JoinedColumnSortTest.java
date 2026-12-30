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

package com.epam.reportportal.base.ws.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.CriteriaHolder;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterTarget;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sorts of the item and log lists by a column of a joined table.
 */
@Sql("/db/golden/golden-read-fill.sql")
class JoinedColumnSortTest extends BaseMvcTest {

  private static final String ITEM_TABLES = """
      test_item t LEFT JOIN launch l ON t.launch_id = l.id LEFT JOIN users u ON l.user_id = u.id
      LEFT JOIN test_item_results r ON t.item_id = r.result_id LEFT JOIN issue i ON r.result_id = i.issue_id
      LEFT JOIN issue_type y ON i.issue_type = y.id WHERE t.item_id""";
  private static final String LOG_TABLES = """
      log g LEFT JOIN test_item t ON g.item_id = t.item_id LEFT JOIN test_item_results r ON t.item_id = r.result_id
      LEFT JOIN issue i ON r.result_id = i.issue_id LEFT JOIN attachment a ON g.attachment_id = a.id WHERE g.id""";

  /**
   * Sorts that still end with an error: they have many values for an item, the same value for all items of a list, or a
   * criteria declared with a wrong type.
   */
  private static final Set<String> NOT_SUPPORTED_ITEM_SORTS = Set.of("key", "value", "projectId", "mode", "lastModified",
      "testCaseId");
  private static final Set<String> NOT_SUPPORTED_LOG_SORTS = Set.of("path", "retryParentLaunchId");

  @Autowired
  private JsonMapper jsonMapper;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @ParameterizedTest
  @CsvSource({
      "endTime, r.end_time",
      "duration, r.duration",
      "issueId, i.issue_id",
      "issueType, lower(y.locator)",
      "locator, lower(y.locator)",
      "issueTypeId, i.issue_type",
      "issueGroupId, y.issue_group_id",
      "autoAnalyzed, i.auto_analyzed",
      "ignoreAnalyzer, i.ignore_analyzer",
      "issueComment, lower(i.issue_description)",
      "launchOwner, lower(u.login)"})
  void itemsAreSorted(String criteria, String column) throws Exception {
    // launch 9005 has no owner; the last list has items of many launches and owners
    for (String list : List.of(
        "/item/v2?providerType=launch&launchId=9001",
        "/item/v2?providerType=launch&launchId=9005",
        "/item?filterId=9001&isLatest=false&launchesLimit=10&filter.ex.ticketId=true"
            + "&filter.in.issueType=ti001,pb_golden",
        "/item/v2?providerType=launch&launchId=9001&filter.cnt.value=v",
        "/item/v2?providerType=baseline&launchId=9001&baselineLaunchId=9002&filter.in.status=FAILED,PASSED",
        "/item?filterId=9001&isLatest=false&launchesLimit=6&filter.eq.hasChildren=false")) {
      assertSorted(list, criteria, column, ITEM_TABLES);
    }
  }

  @ParameterizedTest
  @CsvSource({
      "status, r.status",
      "binaryContent, lower(a.file_id)",
      "launchId, t.launch_id",
      "retryParentId, t.retry_of",
      "autoAnalyzed, i.auto_analyzed"})
  void logsAreSorted(String criteria, String column) throws Exception {
    assertSorted("/log?filter.under.path=1001001.1001002&filter.gte.level=ERROR", criteria, column, LOG_TABLES);
  }

  /**
   * The groups of the history always go by the start time. The sort chooses the item that each group starts with, among
   * the items of the project with the same test case hash.
   */
  @ParameterizedTest
  @CsvSource({
      "endTime, r.end_time",
      "duration, r.duration",
      "issueType, lower(y.locator)",
      "launchOwner, lower(u.login)"})
  void historyGroupsStartWithTheItemThatIsFirstInTheSort(String criteria, String column) throws Exception {
    String url = "/item/history?historyDepth=3&page.size=50&filterId=9001&isLatest=false&launchesLimit=10&page.sort=";
    List<Long> hashes = new ArrayList<>(firstItems(get200(url + "startTime,ASC")).keySet());
    assertEquals(15, hashes.size());

    List<Map<Long, Long>> answers = new ArrayList<>();
    for (String direction : List.of("ASC", "DESC")) {
      Map<Long, Long> actual = firstItems(get200(url + criteria + "," + direction));
      Map<Long, Long> expected = new LinkedHashMap<>();
      for (Long hash : hashes) {
        expected.put(hash, jdbcTemplate.queryForObject("SELECT t.item_id FROM " + ITEM_TABLES + " IS NOT NULL"
            + " AND l.project_id = 9001 AND l.mode = 'DEFAULT' AND t.test_case_hash = " + hash
            + " ORDER BY " + column + " " + direction + ", t.item_id LIMIT 1", Long.class));
      }
      assertEquals(expected, actual, direction);
      assertEquals(hashes, new ArrayList<>(actual.keySet()), direction);
      answers.add(actual);
    }
    assertNotEquals(answers.get(0), answers.get(1));
  }

  /**
   * Fails for a new criteria whose sort does not work.
   */
  @Test
  void everyOtherSortWorks() throws Exception {
    for (String criteria : sortable(FilterTarget.TEST_ITEM_TARGET, NOT_SUPPORTED_ITEM_SORTS)) {
      get200("/item/v2?providerType=launch&launchId=9001&page.size=5&page.sort=" + criteria + ",DESC");
    }
    for (String criteria : sortable(FilterTarget.LOG_TARGET, NOT_SUPPORTED_LOG_SORTS)) {
      get200("/log?filter.eq.item=1001011&page.size=5&page.sort=" + criteria + ",DESC");
    }
  }

  private static List<String> sortable(FilterTarget target, Set<String> notSupported) {
    return target.getCriteriaHolders().stream().filter(criteria -> !criteria.isSortingDisabled())
        .map(CriteriaHolder::getFilterCriteria).distinct().filter(name -> !notSupported.contains(name)).toList();
  }

  /**
   * Walks through all pages: each entity is there once, the total does not depend on the sort, the values go in the
   * order of the database with its default place of the nulls.
   */
  private void assertSorted(String list, String criteria, String column, String tables) throws Exception {
    Set<Long> expectedIds = new HashSet<>(allPages(list + "&page.sort=id,ASC"));
    assertTrue(expectedIds.size() > 2, list);
    String in = " IN (" + String.join(",", expectedIds.stream().map(String::valueOf).toList()) + ")";
    for (String direction : List.of("ASC", "DESC")) {
      List<Long> ids = allPages(list + "&page.sort=" + criteria + "," + direction);
      String message = list + " " + criteria + " " + direction;
      assertEquals(expectedIds.size(), ids.size(), message);
      assertEquals(expectedIds, new HashSet<>(ids), message);

      List<String> expectedValues = jdbcTemplate.queryForList(
          "SELECT (" + column + ")::text FROM " + tables + in + " ORDER BY " + column + " " + direction, String.class);
      List<String> values = ids.stream().map(id -> jdbcTemplate.queryForObject(
          "SELECT (" + column + ")::text FROM " + tables + " = " + id, String.class)).toList();
      assertEquals(expectedValues, values, message);
    }
  }

  private List<Long> allPages(String url) throws Exception {
    List<Long> ids = new ArrayList<>();
    int pages = 1;
    for (int number = 1; number <= pages; number++) {
      JsonNode answer = get200(url + "&page.size=2&page.page=" + number);
      pages = answer.get("page").get("totalPages").asInt();
      answer.get("content").forEach(element -> ids.add(element.get("id").asLong()));
      if (number == pages) {
        assertEquals(answer.get("page").get("totalElements").asInt(), ids.size(), url);
      }
    }
    return ids;
  }

  private static Map<Long, Long> firstItems(JsonNode history) {
    Map<Long, Long> firstItems = new LinkedHashMap<>();
    history.get("content").forEach(group -> firstItems.put(Long.valueOf(group.get("groupingField").asString()),
        group.get("resources").get(0).get("id").asLong()));
    return firstItems;
  }

  private JsonNode get200(String url) throws Exception {
    return jsonMapper.readTree(mockMvc.perform(get("/v1/golden" + url)
            .with(token(oAuthHelper.createAccessToken("golden2@example.com", "erebus", UserRole.USER))))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
  }
}
