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

package com.epam.ta.reportportal.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.rules.exception.ErrorType;
import com.epam.reportportal.rules.exception.ReportPortalException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StatisticsCriteriaValidatorTest {

  @ParameterizedTest
  @ValueSource(strings = {
      "statistics$executions$total",
      "statistics$executions$passed",
      "statistics$executions$failed",
      "statistics$executions$skipped",
      "statistics$defects$product_bug$total",
      "statistics$defects$product_bug$pb001",
      "statistics$defects$automation_bug$ab001",
      "statistics$defects$system_issue$si001",
      "statistics$defects$to_investigate$ti001",
      "statistics$defects$no_defect$nd001",
      "statistics$defects$product_bug$pb_1h2k3j4l5m6n7",
      "statistics$defects$system_issue$SI_Custom1"
  })
  void validStatisticsCriteria(String criteria) {
    assertTrue(StatisticsCriteriaValidator.isValid(criteria));
    assertDoesNotThrow(() -> StatisticsCriteriaValidator.validateSortProperty(criteria));
    assertDoesNotThrow(() -> StatisticsCriteriaValidator.validateFilterCriteria(criteria));
  }

  @ParameterizedTest
  @ValueSource(strings = {"name", "number", "startTime", "id", "compositeAttribute", "Statistics"})
  void nonStatisticsCriteriaAreNotChecked(String criteria) {
    assertTrue(StatisticsCriteriaValidator.isValid(criteria));
  }

  @Test
  void nullIsNotChecked() {
    assertTrue(StatisticsCriteriaValidator.isValid(null));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "statistics",
      "statistics$",
      "statistics$$total",
      "statistics$executions$",
      "statisticsfoo",
      "statistics_executions_total",
      "statistics$executions$total ",
      "statistics$executions$total\n",
      "statistics$a b",
      "statistics$a-b",
      "statistics$a.b",
      "statistics$a,b"
  })
  void malformedStatisticsCriteria(String criteria) {
    assertFalse(StatisticsCriteriaValidator.isValid(criteria));

    ReportPortalException sortError = assertThrows(ReportPortalException.class,
        () -> StatisticsCriteriaValidator.validateSortProperty(criteria));
    assertEquals(ErrorType.INCORRECT_SORTING_PARAMETERS, sortError.getErrorType());

    ReportPortalException filterError = assertThrows(ReportPortalException.class,
        () -> StatisticsCriteriaValidator.validateFilterCriteria(criteria));
    assertEquals(ErrorType.INCORRECT_FILTER_PARAMETERS, filterError.getErrorType());
  }
}
