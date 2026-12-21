package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.core.tms.dto.TmsQuickRunRS;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;

/**
 * Quick Run of a test case from a test plan, in the Quick launch of the test plan.
 */
public interface TmsQuickLaunchService {

  /**
   * Runs a test case of a test plan in the Quick launch of the test plan. Creates the Quick launch
   * if the test plan has none, adds the test case to it if it is not there yet, and sets a new or
   * To run execution to In progress. An execution that is In progress or has a result (Passed,
   * Failed, Skipped) is not changed. Requests for the same test plan run one after another, so a
   * test plan never gets two Quick launches and a test case is never added twice.
   *
   * @param membershipDetails membership details of the user in the project
   * @param user              current user
   * @param testPlanId        test plan ID
   * @param testCaseId        test case ID, must be in the test plan
   * @return the Quick launch and the execution of the test case in it
   */
  TmsQuickRunRS quickRun(MembershipDetails membershipDetails, ReportPortalUser user,
      Long testPlanId, Long testCaseId);
}
