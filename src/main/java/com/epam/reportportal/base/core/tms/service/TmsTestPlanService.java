package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.core.tms.TmsTestCasePriority;
import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.DuplicateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.DuplicateTmsTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseInTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchAddTestCasesToPlanRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchRemoveTestCasesFromPlanRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlan;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.Page;
import jakarta.validation.constraints.NotEmpty;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Pageable;

public interface TmsTestPlanService extends CrudService<TmsTestPlanRQ, TmsTestPlanRS, Long> {

  Page<TmsTestPlanRS> getByCriteria(Long projectId, Filter filter, Pageable pageable);

  /**
   * Adds the explicit test cases and the whole subtrees of the given folders to a test plan. Test
   * cases already in the plan are skipped, whether given by ID or through a folder; unknown or
   * repeated explicit IDs are reported as errors per ID.
   *
   * @param projectId project ID
   * @param testPlanId test plan ID
   * @param request explicit test case IDs and/or folder IDs
   * @return the batch result; {@code successTestCaseIds} lists the added cases and
   *     {@code skippedTestCaseIds} the cases already in the plan
   */
  BatchTestCaseOperationResultRS addTestCasesToPlan(Long projectId, Long testPlanId,
      BatchAddTestCasesToPlanRQ request);

  BatchTestCaseOperationResultRS removeTestCasesFromPlan(Long projectId, Long testPlanId,
      @NotEmpty List<Long> testCaseIds);

  /**
   * Removes the test cases of a request from a test plan: its IDs, or its "select all" selection
   * of the list of the plan, resolved in the transaction of the removal.
   *
   * @param projectId  project ID
   * @param testPlanId test plan ID
   * @param request    test case IDs or a selection
   * @return the batch result
   */
  BatchTestCaseOperationResultRS removeTestCasesFromPlan(Long projectId, Long testPlanId,
      BatchRemoveTestCasesFromPlanRQ request);

  /**
   * Adds a test case to a test plan if both belong to the project. Does nothing if the pair is
   * already present or either id is not found in the project.
   *
   * @param projectId  the project ID
   * @param testPlanId the test plan ID
   * @param testCaseId the test case ID
   * @return true if a new association was inserted
   */
  boolean addTestCaseToTestPlan(Long projectId, Long testPlanId, Long testCaseId);

  /**
   * Adds the test cases of the project to a test plan, skipping those already in it. Used when a
   * Manual Launch is linked to a plan: the test cases of the launch join the plan's coverage. The
   * caller must verify that the test plan belongs to the project.
   *
   * @param projectId   the project ID
   * @param testPlanId  the test plan ID
   * @param testCaseIds the test case IDs
   * @return the number of test cases that were added
   */
  int addMissingTestCasesToTestPlan(Long projectId, Long testPlanId, Collection<Long> testCaseIds);

  /**
   * Duplicates a test plan. The copy links the same test cases of the library as the source plan,
   * optionally only those of the requested priorities; no test case is copied.
   *
   * @param membershipDetails   membership of the user in the project
   * @param user                the user
   * @param testPlanId          the source test plan ID
   * @param duplicateTestPlanRQ name, description, Milestone and attributes of the copy, and the
   *                            optional priority filter
   * @return the copy, with the linked test cases in {@code duplicationStatistic}
   */
  DuplicateTmsTestPlanRS duplicate(MembershipDetails membershipDetails, ReportPortalUser user, Long testPlanId,
      DuplicateTmsTestPlanRQ duplicateTestPlanRQ);

  /**
   * Duplicates a test plan into a Milestone, as part of duplicating the Milestone. The copy links
   * copies of the source plan's test cases, which are created in the library.
   */
  DuplicateTmsTestPlanRS duplicate(MembershipDetails membershipDetails, ReportPortalUser user, Long testPlanId, Long targetMilestoneId);

  /**
   * Counts the test cases of a test plan by priority.
   *
   * @param projectId  the project ID
   * @param testPlanId the test plan ID
   * @return the count of every priority, 0 included, in the order of {@link TmsTestCasePriority}
   */
  Map<TmsTestCasePriority, Long> countTestCasesByPriority(long projectId, Long testPlanId);

  /**
   * Retrieves test cases added to a test plan with pagination. Returns test cases with last execution only (without
   * full execution history).
   *
   * @param projectId  the project ID
   * @param testPlanId the test plan ID
   * @param filter     the filter parameters
   * @param pageable   pagination parameters
   * @return page of test cases added to the test plan
   */
  Page<TmsTestCaseInTestPlanRS> getTestCasesAddedToPlan(Long projectId, Long testPlanId,
      Filter filter, Pageable pageable);

  /**
   * Retrieves a single test case in test plan with full execution history.
   *
   * @param projectId  the project ID
   * @param testPlanId the test plan ID
   * @param testCaseId the test case ID
   * @return test case with last execution and all executions
   */
  TmsTestCaseInTestPlanRS getTestCaseInTestPlan(Long projectId, Long testPlanId, Long testCaseId);

  /**
   * Verifies that test plan exists in the project.
   *
   * @param projectId  the project ID
   * @param testPlanId the test plan ID
   * @throws ReportPortalException if test plan not found
   */
  void verifyTestPlanExists(Long projectId, Long testPlanId);

  /**
   * Retrieves test folders where test cases added to a test plan with pagination. Returns folders containing test cases
   * that are part of the specified test plan.
   *
   * @param projectId  the project ID
   * @param testPlanId the test plan ID
   * @param pageable   pagination parameters
   * @return page of test folders from the test plan
   */
  Page<TmsTestFolderRS> getTestFoldersFromPlan(Long projectId, Long testPlanId, Pageable pageable);

  /**
   * Get test plans map by test plan IDs. Test plans of other projects are not included.
   *
   * @param projectId   the project ID
   * @param testPlanIds list of test plan IDs
   * @return map where key is test plan ID and value is TmsTestPlan entity
   */
  Map<Long, TmsTestPlan> getTestPlanMap(Long projectId, List<Long> testPlanIds);

  TmsTestPlan getEntityById(Long projectId, Long testPlanId);

  List<Long> getTestCaseIdsAddedToPlan(long projectId, Long testPlanId);

  /**
   * Moves a test plan from its milestone to the target milestone. The test plan must be in the
   * source milestone, and no other test plan with the same name may be in the target milestone.
   *
   * @param projectId         the project ID
   * @param milestoneId       the ID of the milestone the test plan is in
   * @param testPlanId        the test plan ID
   * @param targetMilestoneId the ID of the milestone to move the test plan to
   */
  void moveTestPlanToMilestone(Long projectId, Long milestoneId, Long testPlanId,
      Long targetMilestoneId);

  Map<Long, List<TmsTestPlanRS>> getByMilestoneIds(Long projectId, List<Long> milestoneIds);

  List<TmsTestPlanRS> getByMilestoneId(Long projectId, Long milestoneId);

  List<DuplicateTmsTestPlanRS> duplicateTestPlansInMilestone(MembershipDetails membershipDetails, ReportPortalUser user, Long sourceMilestoneId, Long targetMilestoneId);

  void addTestPlanMilestone(Long projectId, Long milestoneId, Long testPlanId);

  /**
   * Deletes all test plans assigned to the milestone and clears their references from existing launches.
   *
   * @param projectId the project ID
   * @param milestoneId the milestone ID
   */
  void deleteTestPlansByMilestoneId(Long projectId, Long milestoneId);

  Page<TmsManualLaunchTestPlanRS> getTestPlanNames(Long projectId, String search, Pageable pageable);

  /**
   * Creates a test plan and adds the given test cases and the whole subtrees of the given folders
   * to it in one transaction. Without test cases and folders it creates the plan as
   * {@link #create(long, TmsTestPlanRQ)} does. Repeated test case IDs are added once.
   *
   * @param projectId project ID
   * @param request   the test plan fields and the optional test case IDs and folder IDs
   * @return the created test plan; {@code addTestCasesStatistic} is set when test cases were given
   * @throws ReportPortalException NOT_FOUND for an unknown milestone, test case or folder;
   *     BAD_REQUEST_ERROR when the folders exceed the test plan limit, when the given folders
   *     contain no test cases, or when not every test case could be added. In each case nothing
   *     is created.
   */
  CreateTmsTestPlanRS createWithTestCases(long projectId, CreateTmsTestPlanRQ request);
}