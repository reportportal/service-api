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

package com.epam.reportportal.base.infrastructure.persistence.dao.tms.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsRequirementFilterSupport.AnyRequirementCondition;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import java.util.ArrayList;
import java.util.List;
import org.jooq.Operator;
import org.junit.jupiter.api.Test;

class TmsRequirementFilterSupportTest {

  private static final String CRITERIA = "requirement";

  @Test
  void normalize_TrimsDropsBlankAndCaseInsensitiveDuplicates() {
    assertEquals(List.of("EPMRPP-1", "login"),
        TmsRequirementFilterSupport.normalize(
            new String[]{" EPMRPP-1 ", "", "   ", null, "epmrpp-1", "login"}));
    assertEquals(List.of(), TmsRequirementFilterSupport.normalize(null));
  }

  @Test
  void withAnyRequirement_NoValue_FilterUnchanged() {
    var filter = filter(new FilterCondition(Condition.IN, false, "HIGH", "priority"));

    assertSame(filter, TmsRequirementFilterSupport.withAnyRequirement(filter, CRITERIA, null));
    assertSame(filter,
        TmsRequirementFilterSupport.withAnyRequirement(filter, CRITERIA, new String[]{" ", ""}));
  }

  @Test
  void withAnyRequirement_OneValue_ReplacedWithRequirementCondition() {
    var filter = filter(new FilterCondition(Condition.CONTAINS, false, "EPMRPP-1", CRITERIA));

    var result = TmsRequirementFilterSupport.withAnyRequirement(filter, CRITERIA,
        new String[]{"EPMRPP-1"});

    assertEquals(1, result.getFilterConditions().size());
    var any = assertInstanceOf(AnyRequirementCondition.class, result.getFilterConditions().get(0));
    assertEquals(List.of("EPMRPP-1"), any.getValues());
  }

  @Test
  void withAnyRequirement_SeveralValues_ReplacedWithOneRequirementCondition() {
    var priority = new FilterCondition(Condition.IN, false, "HIGH", "priority");
    var filter = filter(priority,
        new FilterCondition(Condition.CONTAINS, false, "EPMRPP-1", CRITERIA));

    var result = TmsRequirementFilterSupport.withAnyRequirement(filter, CRITERIA,
        new String[]{"EPMRPP-1", "EPMRPP-2", " epmrpp-2 "});

    assertEquals(2, result.getFilterConditions().size());
    assertSame(priority, result.getFilterConditions().get(0));
    var any = assertInstanceOf(AnyRequirementCondition.class, result.getFilterConditions().get(1));
    assertEquals(Operator.AND, any.getOperator());
    assertEquals(List.of("EPMRPP-1", "EPMRPP-2"), any.getValues());
    // Only used to add the joins of the criteria
    assertEquals(List.of(CRITERIA), any.getAllConditions().stream()
        .map(FilterCondition::getSearchCriteria)
        .toList());
    assertEquals(List.of("EPMRPP-1", "EPMRPP-2"),
        TmsRequirementFilterSupport.extractValues(result, CRITERIA));
  }

  @Test
  void extractValues_IgnoresNegativeAndOtherCriteria() {
    var filter = filter(
        new FilterCondition(Condition.CONTAINS, true, "excluded", CRITERIA),
        new FilterCondition(Condition.CONTAINS, false, "other", "name"),
        new FilterCondition(Condition.CONTAINS, false, "EPMRPP-1", CRITERIA));

    assertEquals(List.of("EPMRPP-1"), TmsRequirementFilterSupport.extractValues(filter, CRITERIA));
  }

  @Test
  void withAnyRequirement_NegatedValues_ReplacedWithNegatedRequirementCondition() {
    var priority = new FilterCondition(Condition.IN, false, "HIGH", "priority");
    var filter = filter(priority,
        new FilterCondition(Condition.CONTAINS, false, "EPMRPP-1", CRITERIA),
        new FilterCondition(Condition.CONTAINS, true, "draft", CRITERIA));

    var result = TmsRequirementFilterSupport.withAnyRequirement(filter, CRITERIA,
        new String[]{"EPMRPP-1"}, new String[]{"draft", "obsolete", " DRAFT "});

    assertEquals(3, result.getFilterConditions().size());
    assertSame(priority, result.getFilterConditions().get(0));
    var any = assertInstanceOf(AnyRequirementCondition.class, result.getFilterConditions().get(1));
    assertFalse(any.isNegative());
    assertEquals(List.of("EPMRPP-1"), any.getValues());
    var none = assertInstanceOf(AnyRequirementCondition.class,
        result.getFilterConditions().get(2));
    assertTrue(none.isNegative());
    assertEquals(Operator.AND, none.getOperator());
    assertEquals(List.of("draft", "obsolete"), none.getValues());
    assertEquals(List.of("EPMRPP-1"), TmsRequirementFilterSupport.extractValues(result, CRITERIA));
    assertEquals(List.of("draft", "obsolete"),
        TmsRequirementFilterSupport.extractNegatedValues(result, CRITERIA));
  }

  @Test
  void withAnyRequirement_OnlyNegatedValue_NoPositiveCondition() {
    var filter = filter(new FilterCondition(Condition.CONTAINS, true, "draft", CRITERIA));

    var result = TmsRequirementFilterSupport.withAnyRequirement(filter, CRITERIA, null, null);

    assertEquals(1, result.getFilterConditions().size());
    var none = assertInstanceOf(AnyRequirementCondition.class, result.getFilterConditions().get(0));
    assertTrue(none.isNegative());
    assertEquals(List.of("draft"), none.getValues());
    assertEquals(List.of(), TmsRequirementFilterSupport.extractValues(result, CRITERIA));
  }

  private static Filter filter(ConvertibleCondition... conditions) {
    return new Filter(TmsTestCase.class, new ArrayList<>(List.of(conditions)));
  }
}
