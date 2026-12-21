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

package com.epam.reportportal.base.core.analyzer.pattern.selector.condition.impl;

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ItemAttributeConstant.CRITERIA_COMPOSITE_SYSTEM_ATTRIBUTE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.core.analyzer.auto.strategy.analyze.AnalyzeItemsMode;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IgnoreImmediatePatternAnalysisConditionProviderTest {

  private final IgnoreImmediatePatternAnalysisConditionProvider provider =
      new IgnoreImmediatePatternAnalysisConditionProvider(AnalyzeItemsMode.IGNORE_IMMEDIATE);

  @Test
  void excludesImmediatePatternAndImmediateAutoAnalysisItems() {
    ConvertibleCondition condition = provider.provideCondition(
        Set.of(AnalyzeItemsMode.IGNORE_IMMEDIATE)).orElseThrow();

    List<FilterCondition> conditions = condition.getAllConditions();
    assertEquals(2, conditions.size());
    conditions.forEach(c -> {
      assertEquals(Condition.HAS, c.getCondition());
      assertTrue(c.isNegative());
      assertEquals(CRITERIA_COMPOSITE_SYSTEM_ATTRIBUTE, c.getSearchCriteria());
    });
    assertEquals(Set.of("immediatePatternAnalysis:true", "immediateAutoAnalysis:true"),
        Set.of(conditions.get(0).getValue(), conditions.get(1).getValue()));
  }

  @Test
  void noConditionWhenModeNotRequested() {
    assertTrue(provider.provideCondition(Set.of(AnalyzeItemsMode.TO_INVESTIGATE)).isEmpty());
  }
}
