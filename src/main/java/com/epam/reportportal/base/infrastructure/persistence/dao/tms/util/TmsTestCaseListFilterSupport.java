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

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_DESCRIPTION;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_EXPECTED_RESULT;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_INSTRUCTIONS;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_PRECONDITION;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_REQUIREMENT;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import java.util.function.Function;

/**
 * The filter of the test case list of the Test Case Library. The list endpoint and the "select
 * all" of the batch endpoints build it here, so that a batch action on all test cases of the list
 * applies to exactly the test cases the list shows.
 */
public final class TmsTestCaseListFilterSupport {

  private static final String REQUIREMENT_FILTER_PARAM =
      "filter." + Condition.CNT + CRITERIA_TMS_TEST_CASE_REQUIREMENT;
  private static final String NEGATED_REQUIREMENT_FILTER_PARAM =
      "filter." + Condition.NEGATIVE_MARKER + Condition.CNT + CRITERIA_TMS_TEST_CASE_REQUIREMENT;

  private TmsTestCaseListFilterSupport() {
  }

  /**
   * Completes a filter built from the list parameters: the folder with its subfolders, every
   * value of a repeated content search and the requirement conditions.
   *
   * @param filter          filter built from the parameters
   * @param projectId       project of the test cases
   * @param parameterValues all values of a parameter by its name, for example
   *                        {@code request::getParameterValues}
   * @return the filter to use
   */
  public static Filter withListConditions(Filter filter, long projectId,
      Function<String, String[]> parameterValues) {
    var subtreeFilter = TmsFolderSubtreeFilterSupport.withTestFolderSubtree(filter, projectId);
    return TmsRequirementFilterSupport.withAnyRequirement(
        TmsContentSearchFilterSupport.withAllValues(subtreeFilter, parameterValues,
            CRITERIA_TMS_TEST_CASE_NAME, CRITERIA_TMS_TEST_CASE_DESCRIPTION,
            CRITERIA_TMS_TEST_CASE_PRECONDITION, CRITERIA_TMS_TEST_CASE_INSTRUCTIONS,
            CRITERIA_TMS_TEST_CASE_EXPECTED_RESULT),
        CRITERIA_TMS_TEST_CASE_REQUIREMENT,
        parameterValues.apply(REQUIREMENT_FILTER_PARAM),
        parameterValues.apply(NEGATED_REQUIREMENT_FILTER_PARAM));
  }
}
