package com.epam.reportportal.base.core.tms;

/**
 * Status of a test case execution in a manual launch, as the Status filter of a launch shows it.
 */
public enum TmsExecutionStatus {

  TO_RUN,
  IN_PROGRESS,
  PASSED,
  FAILED,
  SKIPPED
}
