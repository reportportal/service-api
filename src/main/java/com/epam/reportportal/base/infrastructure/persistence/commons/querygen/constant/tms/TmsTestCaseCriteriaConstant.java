/*
 * Copyright 2024 EPAM Systems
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

package com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms;

public final class TmsTestCaseCriteriaConstant {

  public static final String CRITERIA_TMS_TEST_CASE_ID = "id";
  public static final String CRITERIA_TMS_TEST_CASE_NAME = "name";
  public static final String CRITERIA_TMS_TEST_CASE_DESCRIPTION = "description";
  public static final String CRITERIA_TMS_TEST_CASE_PRIORITY = "priority";
  public static final String CRITERIA_TMS_TEST_CASE_EXTERNAL_ID = "externalId";
  public static final String CRITERIA_TMS_TEST_CASE_DISPLAY_ID = "displayId";
  public static final String CRITERIA_TMS_TEST_CASE_STATUS = "status";
  public static final String CRITERIA_TMS_TEST_CASE_ORIGIN = "origin";
  public static final String CRITERIA_TMS_TEST_CASE_CREATED_AT = "createdAt";
  public static final String CRITERIA_TMS_TEST_CASE_UPDATED_AT = "updatedAt";
  /**
   * Sort-only criterion: priority by importance (BLOCKER highest, UNSPECIFIED lowest).
   */
  public static final String CRITERIA_TMS_TEST_CASE_PRIORITY_RANK = "priorityRank";
  /**
   * Start time of the latest execution, the same value as {@code lastExecutionAt} in the response.
   */
  public static final String CRITERIA_TMS_TEST_CASE_LAST_EXECUTION_AT = "lastExecutionAt";
  /**
   * Custom order inside a folder. Sort with {@code ASC}: test cases without a position come last.
   */
  public static final String CRITERIA_TMS_TEST_CASE_POSITION = "position";
  public static final String CRITERIA_TMS_TEST_CASE_PROJECT_ID = "projectId";
  public static final String CRITERIA_TMS_TEST_CASE_FOLDER_ID = "testFolderId";
  /**
   * Test cases of a folder and of all its subfolders, at any depth. One folder id, {@code eq} only.
   */
  public static final String CRITERIA_TMS_TEST_CASE_FOLDER_ID_WITH_SUBFOLDERS =
      "testFolderIdWithSubfolders";
  public static final String CRITERIA_TMS_TEST_CASE_PLAN_ID = "testPlanId";
  /**
   * The pipeline iteration the case is linked to, e.g. {@code filter.eq.iterationId=52}.
   */
  public static final String CRITERIA_TMS_TEST_CASE_ITERATION_ID = "iterationId";
  public static final String CRITERIA_TMS_TEST_CASE_SEARCH = "search";
  public static final String CRITERIA_TMS_TEST_CASE_ATTRIBUTES = "attributes";
  public static final String CRITERIA_TMS_TEST_CASE_ATTRIBUTE_KEY = "attributeKey";
  public static final String CRITERIA_TMS_TEST_CASE_ATTRIBUTE_VALUE = "attributeValue";
  public static final String CRITERIA_TMS_TEST_CASE_PRECONDITION = "precondition";
  public static final String CRITERIA_TMS_TEST_CASE_INSTRUCTIONS = "instructions";
  public static final String CRITERIA_TMS_TEST_CASE_EXPECTED_RESULT = "expectedResult";
  public static final String CRITERIA_TMS_TEST_CASE_REQUIREMENT = "requirement";

  private TmsTestCaseCriteriaConstant() {
    //static only
  }
}
