package com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms;

/**
 * Criteria constants for TMS Test Case Execution filtering.
 *
 * @author Report Portal Team
 */
public class TmsTestCaseExecutionCriteriaConstant {

  private TmsTestCaseExecutionCriteriaConstant() {
    // Hide utility class constructor
  }

  public static final String CRITERIA_TMS_TEST_CASE_EXECUTION_ID = "id";
  public static final String CRITERIA_TMS_TEST_CASE_EXECUTION_TEST_ITEM_ID = "testItemId";
  public static final String CRITERIA_TMS_TEST_CASE_EXECUTION_TEST_CASE_ID = "testCaseId";
  public static final String CRITERIA_TMS_TEST_CASE_EXECUTION_LAUNCH_ID = "launchId";
  public static final String CRITERIA_TMS_TEST_CASE_EXECUTION_STATUS = "status";
  public static final String CRITERIA_TMS_TEST_CASE_EXECUTION_NAME = "name";
  public static final String CRITERIA_TMS_TEST_CASE_EXECUTION_PRIORITY = "priority";
  public static final String CRITERIA_TMS_TEST_CASE_EXECUTION_DISPLAY_ID = "displayId";
  public static final String CRITERIA_TMS_TEST_CASE_EXECUTION_TEST_CASE_ATTRIBUTE_KEY = "attributeKey";
  public static final String CRITERIA_TMS_TEST_CASE_EXECUTION_TEST_FOLDER_ID = "testFolderId";
  /**
   * Executions of a launch folder and of all its subfolders, at any depth. One launch folder id
   * (the id of its SUITE test item, as for {@code testFolderId}), {@code eq} only.
   */
  public static final String CRITERIA_TMS_TEST_CASE_EXECUTION_TEST_FOLDER_ID_WITH_SUBFOLDERS =
      "testFolderIdWithSubfolders";
}
