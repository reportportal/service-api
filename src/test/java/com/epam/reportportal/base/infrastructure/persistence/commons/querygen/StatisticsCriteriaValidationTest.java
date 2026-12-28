/*
 * Copyright 2025 EPAM Systems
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.infrastructure.persistence.util.WidgetSortUtils;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Sort;

class StatisticsCriteriaValidationTest {

  @ParameterizedTest
  @ValueSource(strings = {
      "statistics$executions$total",
      "statistics$executions$passed",
      "statistics$defects$product_bug$total",
      "statistics$defects$product_bug$pb001",
      "statistics$defects$to_investigate$ti_1h7inqu51mgys"
  })
  void validStatisticsCriteriaIsResolved(String criteria) {
    assertTrue(QueryBuilder.isValidStatisticsCriteria(criteria));
    assertTrue(FilterTarget.LAUNCH_TARGET.getCriteriaByFilter(criteria).isPresent());
    assertTrue(FilterTarget.TEST_ITEM_TARGET.getCriteriaByFilter(criteria).isPresent());
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "statistics",
      "statistics$",
      "statistics$x' OR '1'='1",
      "statistics$x\\' OR 1=1--",
      "statistics$x{0}?",
      "statistics$x'||pg_sleep(5)||'",
      "statistics$executions$total)",
      "statistics$executions total",
      "statisticsfoo"
  })
  void maliciousStatisticsCriteriaIsRejected(String criteria) {
    assertFalse(QueryBuilder.isValidStatisticsCriteria(criteria));
    assertFalse(FilterTarget.LAUNCH_TARGET.getCriteriaByFilter(criteria).isPresent());
    assertFalse(FilterTarget.TEST_ITEM_TARGET.getCriteriaByFilter(criteria).isPresent());

    Sort sort = Sort.by(criteria);
    assertThrows(ReportPortalException.class,
        () -> WidgetSortUtils.TO_SORT_FIELDS.apply(sort, FilterTarget.LAUNCH_TARGET));
    assertThrows(ReportPortalException.class,
        () -> WidgetSortUtils.sortingTransformer(FilterTarget.LAUNCH_TARGET).apply(sort, "t"));

    // filter path: ?filter.eq.<criteria>=1 -> FilterCondition -> Condition -> DSL.field
    FilterCondition filterCondition = new FilterCondition(Condition.EQUALS, false, "1", criteria);
    assertThrows(ReportPortalException.class,
        () -> filterCondition.toCondition(FilterTarget.LAUNCH_TARGET));
    assertThrows(ReportPortalException.class,
        () -> filterCondition.toCondition(FilterTarget.TEST_ITEM_TARGET));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "statistics$executions$total",
      "statistics$defects$product_bug$pb001"
  })
  void validStatisticsCriteriaBuildsFilterCondition(String criteria) {
    FilterCondition filterCondition = new FilterCondition(Condition.GREATER_THAN_OR_EQUALS, false,
        "1", criteria);
    assertFalse(filterCondition.toCondition(FilterTarget.LAUNCH_TARGET).isEmpty());
  }
}
