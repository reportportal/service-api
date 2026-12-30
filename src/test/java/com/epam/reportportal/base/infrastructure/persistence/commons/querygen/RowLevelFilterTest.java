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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jooq.Operator;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

/**
 * Checks when a filter by a one-to-one column moves from HAVING to WHERE.
 */
class RowLevelFilterTest {

  @Test
  void statusGoesToWhereWhenAllConditionsAreJoinedByAnd() {
    Map<ConditionType, org.jooq.Condition> conditions = filter(status(Operator.AND), type(Operator.AND)).toCondition();

    assertNull(conditions.get(ConditionType.HAVING));
    assertFalse(sql(conditions.get(ConditionType.WHERE)).contains("max("));
  }

  @Test
  void statusStaysInHavingWhenSomeConditionIsJoinedByOr() {
    Map<ConditionType, org.jooq.Condition> conditions = filter(status(Operator.AND), type(Operator.OR)).toCondition();

    assertNull(conditions.get(ConditionType.WHERE));
    assertTrue(sql(conditions.get(ConditionType.HAVING)).contains("max("));
  }

  @Test
  void statusStaysInHavingInsideOfNestedOr() {
    ConvertibleCondition nested = new CompositeFilterCondition(List.of(status(Operator.AND), type(Operator.OR)));

    assertNull(filter(nested).toCondition().get(ConditionType.WHERE));
  }

  @Test
  void compositeFilterDecidesForEachPart() {
    Filter and = filter(status(Operator.AND));
    Filter or = filter(status(Operator.OR), type(Operator.OR));

    Map<ConditionType, org.jooq.Condition> joinedByAnd = new CompositeFilter(Operator.AND, and, or).toCondition();
    assertTrue(joinedByAnd.containsKey(ConditionType.WHERE));
    assertTrue(joinedByAnd.containsKey(ConditionType.HAVING));

    assertNull(new CompositeFilter(Operator.OR, and, or).toCondition().get(ConditionType.WHERE));
  }

  @Test
  void existsKeepsItsAggregatedForm() {
    FilterCondition exists = FilterCondition.builder().withCondition(Condition.EXISTS).withSearchCriteria("status")
        .withValue("true").build();

    assertNull(filter(exists).toCondition().get(ConditionType.WHERE));
  }

  @Test
  void sortKeepsTheAggregate() {
    String sql = DSL.using(SQLDialect.POSTGRES)
        .renderInlined(QueryBuilder.newBuilder(filter(status(Operator.AND)), Set.of("status"))
            .with(Sort.by("status")).build());

    assertTrue(sql.contains("order by max("), sql);
    assertEquals(-1, sql.indexOf("having"), sql);
  }

  private static Filter filter(ConvertibleCondition... conditions) {
    return new Filter(TestItem.class, new ArrayList<>(List.of(conditions)));
  }

  private static FilterCondition status(Operator operator) {
    return new FilterCondition(operator, Condition.IN, false, "FAILED,PASSED", "status");
  }

  private static FilterCondition type(Operator operator) {
    return new FilterCondition(operator, Condition.EQUALS, false, "STEP", "type");
  }

  private static String sql(org.jooq.Condition condition) {
    return DSL.using(SQLDialect.POSTGRES).renderInlined(condition);
  }
}
