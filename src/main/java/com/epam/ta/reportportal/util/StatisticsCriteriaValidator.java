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

import static com.epam.ta.reportportal.commons.querygen.QueryBuilder.STATISTICS_KEY;

import com.epam.reportportal.rules.commons.validation.BusinessRule;
import com.epam.reportportal.rules.exception.ErrorType;
import java.util.regex.Pattern;

/**
 * Validates the format of statistics criteria names used for sorting and filtering, e.g.
 * {@code statistics$executions$total} or {@code statistics$defects$product_bug$pb001}.
 *
 * <p>Statistics criteria are not predefined (custom defect types add their own), so they are
 * accepted by prefix. This class makes sure such names only consist of {@code $}-separated
 * segments of letters, digits and underscores.
 */
public final class StatisticsCriteriaValidator {

  private static final Pattern STATISTICS_CRITERIA_PATTERN =
      Pattern.compile(Pattern.quote(STATISTICS_KEY) + "(\\$[A-Za-z0-9_]+)+");

  private StatisticsCriteriaValidator() {
    //static only
  }

  /**
   * Checks the criteria name.
   *
   * @param criteria criteria name
   * @return {@code true} if the name is not a statistics criteria or is a well-formed one
   */
  public static boolean isValid(String criteria) {
    return criteria == null || !criteria.startsWith(STATISTICS_KEY)
        || STATISTICS_CRITERIA_PATTERN.matcher(criteria).matches();
  }

  /**
   * Verifies a sort property.
   *
   * @param property sort property
   */
  public static void validateSortProperty(String property) {
    BusinessRule.expect(property, StatisticsCriteriaValidator::isValid)
        .verify(ErrorType.INCORRECT_SORTING_PARAMETERS, property);
  }

  /**
   * Verifies a filter criteria name.
   *
   * @param criteria filter criteria
   */
  public static void validateFilterCriteria(String criteria) {
    BusinessRule.expect(criteria, StatisticsCriteriaValidator::isValid)
        .verify(ErrorType.INCORRECT_FILTER_PARAMETERS,
            "Filter parameter '" + criteria + "' is not defined");
  }
}
