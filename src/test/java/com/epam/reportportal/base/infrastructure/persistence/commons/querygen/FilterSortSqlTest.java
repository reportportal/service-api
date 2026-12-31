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

package com.epam.reportportal.base.infrastructure.persistence.commons.querygen;

import static com.epam.reportportal.base.infrastructure.persistence.dao.util.QueryUtils.collectJoinFields;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.jooq.SQLDialect;
import org.jooq.SelectQuery;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/**
 * Compares the SQL of the filters and sorts with the recorded one. The file {@code golden/filter-sort-sql.txt} was
 * recorded before the sorts by a column of a joined table were fixed, so a difference means that a query which worked
 * before has changed. Run with the environment variable {@code GOLDEN_RECORD=true} to record it again after an intended
 * change.
 */
class FilterSortSqlTest {

  private static final Path GOLDEN = Path.of("src/test/resources/golden/filter-sort-sql.txt");

  /**
   * These sorts ended with an SQL error before the fix, so they have no recorded SQL. The last two lines still do.
   */
  private static final Set<String> FAILED_SORTS = Set.of(
      "TestItem endTime", "TestItem duration", "TestItem issueId", "TestItem issueType", "TestItem issueTypeId",
      "TestItem issueGroupId", "TestItem locator", "TestItem autoAnalyzed", "TestItem ignoreAnalyzer",
      "TestItem issueComment", "TestItem launchOwner",
      "Log status", "Log binaryContent", "Log launchId", "Log retryParentId", "Log autoAnalyzed",
      "TestItem key", "TestItem value", "TestItem projectId", "TestItem mode", "TestItem lastModified", "TestItem testCaseId",
      "Log path", "Log retryParentLaunchId");

  @Test
  void sqlOfFiltersAndWorkingSortsIsTheSame() throws IOException {
    List<String> actual = new ArrayList<>();
    for (Class<?> entity : List.of(TestItem.class, Log.class, Launch.class)) {
      FilterTarget target = FilterTarget.findByClass(entity);
      List<String> criteria = new ArrayList<>(target.getCriteriaHolders().stream()
          .map(CriteriaHolder::getFilterCriteria).distinct().toList());
      if (entity != Log.class) {
        criteria.add("statistics$executions$failed");
      }
      Filter byId = filter(entity, "id", Condition.GREATER_THAN, "1");
      for (String name : criteria) {
        if (!FAILED_SORTS.contains(entity.getSimpleName() + " " + name)
            && !target.getCriteriaByFilter(name).orElseThrow().isSortingDisabled()) {
          addSort(actual, byId, name);
        }
        for (Condition condition : List.of(Condition.EQUALS, Condition.IN, Condition.EXISTS, Condition.HAS)) {
          addFilter(actual, entity, name, condition);
        }
      }
    }

    if (Boolean.parseBoolean(System.getenv("GOLDEN_RECORD"))) {
      Files.write(GOLDEN, actual);
    }
    assertEquals(String.join("\n", Files.readAllLines(GOLDEN)), String.join("\n", actual));
  }

  private static void addSort(List<String> lines, Filter filter, String name) {
    Sort sort = Sort.by(Sort.Order.desc(name), Sort.Order.asc("id"));
    PageRequest page = PageRequest.of(1, 5, sort);
    String inner = sql(QueryBuilder.newBuilder(filter, collectJoinFields(filter, sort)).with(page).build());
    String wrapped = sql(QueryBuilder.newBuilder(filter, collectJoinFields(filter, sort)).with(page).wrap()
        .withWrapperSort(sort).build());
    lines.add("sort " + filter.getTarget() + " " + name);
    lines.add("  " + inner);
    // without the inner query and the columns
    lines.add("  " + wrapped.substring(wrapped.lastIndexOf(" from ")));
  }

  private static void addFilter(List<String> lines, Class<?> entity, String name, Condition condition) {
    String key = "filter " + FilterTarget.findByClass(entity) + " " + condition.getMarker() + " " + name;
    try {
      Filter filter = filter(entity, name, condition, value(entity, name, condition));
      Sort sort = Sort.by("id");
      String page = sql(QueryBuilder.newBuilder(filter, collectJoinFields(filter, sort)).with(PageRequest.of(0, 5, sort))
          .build());
      String count = sql(QueryBuilder.newBuilder(filter, collectJoinFields(filter)).withoutRedundantGrouping().build());
      lines.add(key);
      lines.add("  " + page);
      lines.add("  " + count);
    } catch (RuntimeException e) {
      lines.add(key + " is rejected");
    }
  }

  private static String value(Class<?> entity, String name, Condition condition) {
    if (condition == Condition.EXISTS) {
      return "true";
    }
    return switch (name) {
      case "status" -> "FAILED";
      case "type" -> entity == TestItem.class ? "STEP" : "AUTOMATION";
      case "mode" -> "DEFAULT";
      case "hasStats", "hasChildren", "hasRetries", "autoAnalyzed", "ignoreAnalyzer" -> "true";
      default -> "1";
    };
  }

  private static Filter filter(Class<?> entity, String name, Condition condition, String value) {
    return new Filter(entity, new ArrayList<>(List.of(new FilterCondition(condition, false, value, name))));
  }

  private static String sql(SelectQuery<?> query) {
    return DSL.using(SQLDialect.POSTGRES).renderInlined(query).replaceAll("\\s+", " ");
  }
}
