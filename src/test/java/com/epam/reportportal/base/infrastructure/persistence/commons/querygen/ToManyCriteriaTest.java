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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jooq.DSLContext;
import org.jooq.Operator;
import org.jooq.Record;
import org.jooq.SQLDialect;
import org.jooq.SelectQuery;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.jdbc.Sql;

/**
 * Checks that the conditions with subqueries find the same entities as the conditions by the aggregated array.
 */
@Sql({"/db/golden/golden-read-fill.sql", "/db/golden/golden-attributes-fill.sql"})
class ToManyCriteriaTest extends BaseMvcTest {

  private static final Map<String, Class<?>> TARGETS = Map.of("launch", Launch.class, "item", TestItem.class);

  /**
   * Conditions that are joined to the tested one: by a plain column and by an aggregated one.
   */
  private static final List<FilterCondition> OTHERS = List.of(
      new FilterCondition(Operator.AND, Condition.CONTAINS, false, "a", "name"),
      new FilterCondition(Operator.OR, Condition.CONTAINS, false, "a", "name"),
      new FilterCondition(Operator.AND, Condition.HAS, false, "smoke", "attributeValue"),
      new FilterCondition(Operator.OR, Condition.HAS, true, "smoke", "attributeValue"),
      new FilterCondition(Operator.OR, Condition.GREATER_THAN_OR_EQUALS, false, "9", "statistics$executions$passed"));

  @Autowired
  private DSLContext dsl;

  @ParameterizedTest
  @CsvSource({"launch, attributeKey", "launch, attributeValue", "launch, compositeAttribute", "item, attributeKey",
      "item, attributeValue", "item, compositeAttribute", "item, compositeSystemAttribute", "item, levelAttribute"})
  void attributes(String target, String criteria) {
    compare(TARGETS.get(target), criteria, List.of("", ":", "::", "a", "a:", "a:bb", "a:bb:c", "a:bb:", "bb:c", "x", ":x",
        "x:y", ":x:y", "env", "env:", "env:qa", ":env:qa", ":env:", "qa", "Env:QA", "dev", "env:dev", "smoke", ":smoke",
        "smoke:env", "solo", "hidden", ":hidden", "NULL", "NULL:NULL", "url:http://h:80/p?q=1", "http://h:80/p?q=1",
        "quote\"q", "it's {a}\\,b\\c", "quote\"q:it's {a}\\,b\\c", " env:qa ", "missing", "agent:golden", "agent:",
        "golden", "nul:sys", "sys", "nul", "feature:f1", "build:b1", "env:qa,a:bb", "env:qa,missing", "smoke,solo",
        "env:qa,env:qa", "env:qa,build:", "env:,qa", "env,Env", ",", "a:,", "env:qa,Env:QA,env:"));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {"ticketId | GOLD-1;GOLD-3;GOLD-1,GOLD-2;GOLD-1,GOLD-3;none",
      "patternName | golden pattern one;golden pattern two;golden pattern one,golden pattern two;none",
      "clusterId | 9011;9011,9012;9011,9051;1"})
  void otherValuesOfItems(String criteria, String values) {
    compare(TestItem.class, criteria, List.of(values.split(";")));
  }

  @Test
  void queryDoesNotJoinTheAttributes() {
    String sql = sql(QueryBuilder.newBuilder(filter(TestItem.class, has("env:qa", "compositeAttribute")),
        Set.of("compositeAttribute")).withoutRedundantGrouping().build());

    assertFalse(sql.contains("join \"public\".\"item_attribute\""), sql);
    assertFalse(sql.contains("join \"public\".\"launch_attribute\""), sql);
    assertFalse(sql.contains("group by"), sql);
    assertFalse(sql.contains("having"), sql);
  }

  @Test
  void sortByAttributeJoinsTheAttributes() {
    FilterCondition condition = has("env", "attributeKey");
    Sort sort = Sort.by("attributeKey", "id");
    Filter filter = filter(Launch.class, condition);
    SelectQuery<Record> query = QueryBuilder.newBuilder(filter, Set.of("attributeKey")).with(sort).build();

    assertTrue(sql(query).contains("join \"public\".\"launch_attribute\""));
    assertEquals(ids(byArray(filter, Set.of("attributeKey")).with(sort).build()), ids(query));
  }

  @Test
  void partOfAnotherFilterWithOrStaysInHaving() {
    Filter first = filter(Launch.class, has("env:qa", "compositeAttribute"));
    Filter second = filter(Launch.class, new FilterCondition(Condition.EQUALS, false, "alpha", "name"));

    Map<ConditionType, org.jooq.Condition> conditions = new CompositeFilter(Operator.OR, first, second).toCondition();

    assertEquals(Set.of(ConditionType.WHERE, ConditionType.HAVING), conditions.keySet());
    assertEquals(Set.of("compositeAttribute", "name"),
        new CompositeFilter(Operator.OR, first, second).getJoinedCriteria(true));
    assertEquals(Set.of("name"), new CompositeFilter(Operator.AND, first, second).getJoinedCriteria(true));
  }

  @Test
  void filterWithOrKeepsHavingIfOneOfItsConditionsNeedsIt() {
    Filter filter = filter(Launch.class, has("env:qa", "compositeAttribute"),
        new FilterCondition(Operator.OR, Condition.CONTAINS, false, "en", "attributeKey"));

    assertEquals(Set.of(ConditionType.HAVING), filter.toCondition().keySet());
  }

  private void compare(Class<?> target, String criteria, List<String> values) {
    List<FilterCondition> conditions = new ArrayList<>();
    for (boolean negative : List.of(false, true)) {
      for (String value : values) {
        conditions.add(new FilterCondition(Condition.HAS, negative, value, criteria));
        conditions.add(new FilterCondition(Condition.ANY, negative, value, criteria));
      }
      conditions.add(new FilterCondition(Condition.EXISTS, negative, "true", criteria));
      conditions.add(new FilterCondition(Condition.EXISTS, negative, "false", criteria));
    }
    List<String> differences = new ArrayList<>();
    for (FilterCondition condition : conditions) {
      compare(filter(target, condition), criteria, differences);
      for (FilterCondition other : OTHERS) {
        compare(filter(target, condition, other), criteria, differences);
      }
    }
    assertEquals(List.of(), differences);
  }

  private void compare(Filter filter, String criteria, List<String> differences) {
    Set<String> fields = new HashSet<>(List.of(criteria, "name", "attributeValue", "statistics$executions$passed"));
    List<Long> expected = ids(byArray(filter, fields).with(Sort.by("id")).build());
    List<Long> actual = ids(QueryBuilder.newBuilder(filter, fields).with(Sort.by("id")).build());
    if (!expected.equals(actual)) {
      Set<Long> missing = new TreeSet<>(expected);
      actual.forEach(missing::remove);
      Set<Long> excess = new TreeSet<>(actual);
      expected.forEach(excess::remove);
      differences.add(filter + ": missing " + missing + ", excess " + excess);
    }
  }

  /**
   * The conditions of a filter that is a part of another one with OR are never replaced.
   */
  private static QueryBuilder byArray(Filter filter, Set<String> fields) {
    Map<ConditionType, org.jooq.Condition> conditions = filter.toCondition(false);
    assertFalse(conditions.containsKey(ConditionType.SEMI_JOIN));
    return QueryBuilder.newBuilder(filter.getTarget(), fields).addCondition(conditions.get(ConditionType.WHERE))
        .addHavingCondition(conditions.get(ConditionType.HAVING));
  }

  private List<Long> ids(SelectQuery<? extends Record> query) {
    return dsl.fetch(query).getValues("id", Long.class);
  }

  private static String sql(SelectQuery<? extends Record> query) {
    return DSL.using(SQLDialect.POSTGRES).renderInlined(query);
  }

  private static FilterCondition has(String value, String criteria) {
    return new FilterCondition(Condition.HAS, false, value, criteria);
  }

  private static Filter filter(Class<?> target, FilterCondition... conditions) {
    return new Filter(target, new ArrayList<>(List.of(conditions)));
  }
}
