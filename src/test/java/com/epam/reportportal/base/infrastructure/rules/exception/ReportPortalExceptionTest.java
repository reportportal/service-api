package com.epam.reportportal.base.infrastructure.rules.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ReportPortalExceptionTest {

  @Test
  void unclassifiedReportPortalErrorKeepsDetails() {
    ReportPortalException exception = new ReportPortalException(
        ErrorType.UNCLASSIFIED_REPORT_PORTAL_ERROR, "Unable to load default photo");

    assertEquals("Unclassified Report Portal Error. Unable to load default photo",
        exception.getMessage());
  }

  @Test
  void unclassifiedReportPortalErrorWithoutDetails() {
    ReportPortalException exception = new ReportPortalException(
        ErrorType.UNCLASSIFIED_REPORT_PORTAL_ERROR);

    assertEquals("Unclassified Report Portal Error.", exception.getMessage());
  }
}
