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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

/**
 * The flag {@code excludeEmptySteps} of the log endpoints. A nested step is empty if it has no log that passes the
 * filter and no nested step under it, the same rule as {@code hasContent} of the step.
 */
@Sql({"/db/golden/golden-read-fill.sql", "/db/log/exclude-empty-steps-fill.sql"})
class ExcludeEmptyStepsTest extends BaseMvcTest {

  private static final long PARENT = 2000000L;
  private static final long RETRY = 2000020L;
  private static final List<Long> ALL_STEPS = List.of(1L, 2L, 3L, 4L, 6L, 8L, 9L, 12L);

  @Autowired
  private JsonMapper jsonMapper;

  /**
   * Steps are the last digits of the ids. The step 6 has only an empty child and stays, the step 12 has only a child
   * that is not a nested step.
   */
  @ParameterizedTest
  @CsvSource(delimiter = '|', textBlock = """
      page.sort=logTime,ASC                                | 1 2 4 6 8 9 | 3
      page.sort=logTime,DESC                               | 9 8 6 4 2 1 | 3
      filter.gte.level=INFO                                | 1 2 4 6 8 9 | 3
      filter.gte.level=ERROR                               | 2 4 6 9     | 2
      filter.ex.binaryContent=true                         | 4 6 8 9     | 0
      filter.gte.level=ERROR&filter.ex.binaryContent=true  | 4 6 9       | 0
      filter.cnt.message=needle                            | 1 2 4 6 9   | 3
      filter.in.status=FAILED                              | 2 4 6 8 9   | 3
      filter.in.status=PASSED                              | 1           | 3
      filter.in.status=FAILED&filter.gte.level=ERROR       | 2 4 6 9     | 2
      """)
  void nestedShowsOnlyTheStepsWithContent(String filter, String steps, int ownLogs) throws Exception {
    List<JsonNode> all = allPages(PARENT, filter, false);
    List<JsonNode> withContent = allPages(PARENT, filter, true);

    List<Long> expected = List.of(steps.split(" ")).stream().map(step -> PARENT + Long.parseLong(step)).toList();
    assertEquals(expected, ids(withContent.stream().filter(ExcludeEmptyStepsTest::isStep).toList()));
    assertEquals(ownLogs, withContent.stream().filter(element -> !isStep(element)).count());
    assertEquals(ids(all.stream().filter(element -> !isStep(element) || element.get("hasContent").asBoolean()).toList()),
        ids(withContent));
  }

  @Test
  void nestedShowsEveryStepWithoutTheFlag() throws Exception {
    List<Long> expected = ALL_STEPS.stream().map(step -> PARENT + step).toList();
    for (String flag : List.of("", "&excludeEmptySteps=false")) {
      JsonNode page = get200("/log/nested/" + PARENT + "?filter.gte.level=ERROR&page.size=50" + flag);
      assertEquals(expected, ids(elements(page).stream().filter(ExcludeEmptyStepsTest::isStep).toList()));
      assertEquals(ALL_STEPS.size() + 2, page.get("page").get("totalElements").asInt());
    }
  }

  @Test
  void nestedOfDeeperLevels() throws Exception {
    assertEquals(List.of(2000005L), nestedIds(2000004L));
    assertEquals(List.of(), nestedIds(2000006L));
    assertEquals(List.of(2000010L), nestedIds(2000009L));
    assertEquals(List.of(2000011L), nestedIds(2000010L));
  }

  /**
   * The items under a retry have no launch.
   */
  @Test
  void nestedOfRetry() throws Exception {
    List<JsonNode> elements = allPages(RETRY, "filter.gte.level=ERROR", true);
    assertEquals(List.of(2000021L, 20000201L), ids(elements));
  }

  @Test
  void nestedTogetherWithExcludePassedLogs() throws Exception {
    List<JsonNode> elements = allPages(PARENT, "filter.gte.level=INFO&excludePassedLogs=true", true);
    assertEquals(List.of(1L, 2L, 4L, 6L, 8L, 9L),
        elements.stream().filter(ExcludeEmptyStepsTest::isStep).map(step -> step.get("id").asLong() - PARENT).toList());
  }

  @ParameterizedTest
  @ValueSource(strings = {"filter.gte.level=ERROR", "filter.gte.level=INFO", "page.sort=logTime,DESC",
      "filter.gte.level=ERROR&page.sort=logTime,DESC", "filter.in.status=FAILED"})
  void locationsPointToThePagesOfNested(String filter) throws Exception {
    JsonNode all = get200("/log/locations/" + PARENT + "?" + filter + "&page.size=2");
    JsonNode withContent = get200("/log/locations/" + PARENT + "?" + filter + "&page.size=2&excludeEmptySteps=true");

    assertEquals(5, withContent.size());
    assertEquals(ids(elements(all)), ids(elements(withContent)));
    assertPages(withContent, filter);
  }

  @ParameterizedTest
  @ValueSource(strings = {"filter.gte.level=ERROR", "filter.gte.level=INFO", "page.sort=logTime,DESC"})
  void searchPointsToThePagesOfNested(String filter) throws Exception {
    String search = "/log/locations/search/" + PARENT + "?filter.cnt.message=needle&" + filter + "&page.size=2";
    ArrayNode found = jsonMapper.createArrayNode();
    int total = 0;
    for (int page = 1; page <= 4; page++) {
      JsonNode all = get200(search + "&page.page=" + page);
      JsonNode withContent = get200(search + "&excludeEmptySteps=true&page.page=" + page);
      assertEquals(ids(elements(all)), ids(elements(withContent)));
      total = withContent.get("page").get("totalElements").asInt();
      elements(withContent).forEach(found::add);
    }

    assertEquals(filter.contains("ERROR") ? 5 : 7, total);
    assertEquals(total, found.size());
    // the pages are the pages of the list without the filter by message
    assertPages(found, filter);
  }

  private void assertPages(JsonNode logs, String filter) throws Exception {
    for (JsonNode log : logs) {
      long parent = PARENT;
      int pageSize = 2;
      for (JsonNode location : log.get("pagesLocation")) {
        String id = location.propertyNames().iterator().next();
        JsonNode page = get200("/log/nested/" + parent + "?" + filter + "&excludeEmptySteps=true&page.size=" + pageSize
            + "&page.page=" + location.get(id).asInt());
        assertTrue(ids(elements(page)).contains(Long.parseLong(id)), () -> id + " is not on its page: " + log);
        parent = Long.parseLong(id);
        pageSize = 300;
      }
      assertEquals(log.get("id").asLong(), parent);
    }
  }

  private List<Long> nestedIds(long parent) throws Exception {
    JsonNode page = get200("/log/nested/" + parent + "?filter.gte.level=ERROR&excludeEmptySteps=true");
    List<Long> result = ids(elements(page));
    assertEquals(result.size(), page.get("page").get("totalElements").asInt());
    return result;
  }

  /**
   * Reads the pages one by one and checks that the total is the same on each and equal to the count of the elements.
   */
  private List<JsonNode> allPages(long parent, String filter, boolean excludeEmptySteps) throws Exception {
    List<JsonNode> result = new ArrayList<>();
    String url = "/log/nested/" + parent + "?" + filter + "&page.size=3&excludeEmptySteps=" + excludeEmptySteps;
    int total = get200(url).get("page").get("totalElements").asInt();
    for (int number = 1; number <= total / 3 + 1; number++) {
      JsonNode page = get200(url + "&page.page=" + number);
      assertEquals(total, page.get("page").get("totalElements").asInt());
      result.addAll(elements(page));
    }
    assertFalse(result.isEmpty());
    assertEquals(total, ids(result).stream().distinct().count());
    assertEquals(total, result.size());
    return result;
  }

  private static boolean isStep(JsonNode element) {
    return element.has("hasContent");
  }

  private static List<Long> ids(List<JsonNode> elements) {
    return elements.stream().map(element -> element.get("id").asLong()).toList();
  }

  private static List<JsonNode> elements(JsonNode answer) {
    List<JsonNode> elements = new ArrayList<>();
    (answer.has("content") ? answer.get("content") : answer).forEach(elements::add);
    return elements;
  }

  private JsonNode get200(String url) throws Exception {
    return jsonMapper.readTree(mockMvc.perform(get("/v1/golden" + url)
            .with(token(oAuthHelper.createAccessToken("golden2@example.com", "erebus", UserRole.USER))))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
  }
}
