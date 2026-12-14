package com.epam.reportportal.base.core.tms.service;

import com.epam.reportportal.base.core.tms.dto.AddTestCaseToLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.DuplicateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestCaseCountRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchAddTestCasesToLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteManualLaunchesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCaseExecutionsRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCaseExecutionsResultRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchManualLaunchOperationResultRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.util.OffsetRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.domain.Pageable;

/**
 * Service interface for managing TMS Manual Launches.
 */
public interface TmsManualLaunchService {

  /**
   * Creates a new manual launch.
   *
   * @param projectId project ID
   * @param user
   * @param request   manual launch request
   * @return created manual launch response
   */
  CreateTmsManualLaunchRS create(Long projectId, ReportPortalUser user, CreateTmsManualLaunchRQ request);

  /**
   * Creates a manual launch with new executions of the test cases of another manual launch,
   * optionally only those whose execution matches a status and priority filter. The test cases are
   * taken as they are now in the Test Case Library; results, comments and attachments are not
   * copied. The new launch, an optional new test plan and the executions are created in one
   * transaction, as in {@link #create}. A Quick launch cannot be duplicated.
   *
   * @param projectId project ID
   * @param user      the user
   * @param launchId  the source launch ID
   * @param request   name, description, attributes and test plan of the new launch, and the filter
   * @return the created launch
   */
  CreateTmsManualLaunchRS duplicate(Long projectId, ReportPortalUser user, Long launchId,
      DuplicateTmsManualLaunchRQ request);

  /**
   * Counts the executions of a manual launch by status and by priority.
   *
   * @param projectId project ID
   * @param launchId  launch ID
   * @return the count of every status and every priority, 0 included
   */
  TmsManualLaunchTestCaseCountRS countTestCases(Long projectId, Long launchId);

  /**
   * Gets manual launch by ID.
   *
   * @param projectId project ID
   * @param launchId  launch ID
   * @return manual launch response
   */
  TmsManualLaunchRS getById(long projectId, Long launchId);

  /**
   * Gets manual launches by criteria.
   *
   * @param projectId project ID
   * @param filter    filter criteria
   * @param pageable  pagination parameters
   * @return page of manual launches
   */
  Page<TmsManualLaunchRS> getManualLaunches(long projectId, Filter filter, Pageable pageable);

  /**
   * Deletes manual launch by ID.
   *
   * @param launchId  launch ID
   */
  void delete(MembershipDetails membershipDetails, Long launchId, ReportPortalUser user);

  /**
   * Patches manual launch.
   *
   * @param projectId project ID
   * @param user ReportPortal user
   * @param launchId  launch ID
   * @param request   patch request
   * @return updated manual launch response
   */
  TmsManualLaunchRS patch(long projectId, ReportPortalUser user, Long launchId,
      TmsManualLaunchRQ request);

  /**
   * Adds single test case to launch. A test case already in the launch is skipped, not rejected.
   *
   * @param projectId  project ID
   * @param launchId   launch ID
   * @param request    test case ID
   * @return the result: the test case added (successCount 1) or skipped (skippedCount 1)
   */
  BatchTestCaseOperationResultRS addTestCaseToLaunch(Long projectId, Long launchId,
      AddTestCaseToLaunchRQ request);

  /**
   * Adds multiple test cases to launch.
   *
   * @param projectId   project ID
   * @param launchId    launch ID
   * @param request     list of test case IDs
   * @return operation result
   */
  BatchTestCaseOperationResultRS addTestCasesToLaunch(Long projectId, Long launchId, BatchAddTestCasesToLaunchRQ request);

  /**
   * Gets all test case executions of launch with pagination and filtering.
   *
   * @param projectId project ID
   * @param launchId  launch ID
   * @param filter    filter criteria
   * @param pageable  pagination details
   * @return page of test case executions
   */
  Page<TmsTestCaseExecutionRS> getLaunchTestCaseExecutions(
      Long projectId,
      Long launchId,
      Filter filter,
      OffsetRequest pageable
  );

  /**
   * Gets specific test case execution of launch.
   *
   * @param projectId   project ID
   * @param launchId    launch ID
   * @param executionId execution ID
   * @return test case execution details
   */
  TmsTestCaseExecutionRS getTestCaseExecution(
      Long projectId,
      Long launchId,
      Long executionId
  );

  /**
   * Deletes specific test case execution from launch.
   *
   * @param projectId   project ID
   * @param launchId    launch ID
   * @param executionId execution ID
   */
  void deleteTestCaseExecution(
      Long projectId,
      Long launchId,
      Long executionId
  );

  /**
   * Gets all executions of specific test case in launch.
   *
   * @param projectId  project ID
   * @param launchId   launch ID
   * @param testCaseId test case ID
   * @return list of test case executions
   */
  Page<TmsTestCaseExecutionRS> getTestCaseExecutionsInLaunchForTestCase(
      Long projectId,
      Long launchId,
      Long testCaseId,
      OffsetRequest pageable
  );

  /**
   * Patches test case execution (updates status and comment).
   *
   * @param membershipDetails project ID
   * @param launchId          launch ID
   * @param executionId       execution ID
   * @param request           patch request data
   * @param user
   * @return updated test case execution
   */
  TmsTestCaseExecutionRS patchTestCaseExecution(
      MembershipDetails membershipDetails,
      Long launchId,
      Long executionId,
      TmsTestCaseExecutionRQ request,
      ReportPortalUser user);

  /**
   * Gets unique folders from test cases in launch.
   *
   * @param projectId project ID
   * @param launchId  launch ID
   * @param filter    filter criteria
   * @param pageable  pagination parameters
   * @return page of test folders
   */
  Page<TmsTestFolderRS> getLaunchFolders(Long projectId, Long launchId, Filter filter, OffsetRequest pageable);

  BatchManualLaunchOperationResultRS batchDeleteManualLaunches(MembershipDetails membershipDetails,  BatchDeleteManualLaunchesRQ batchDeleteManualLaunchesRQ, ReportPortalUser user);

  Optional<Long> getTestPlanIdByLaunchId(Long launchId);

  TmsTestCaseExecutionCommentRS putTestCaseExecutionComment(Long projectId, Long launchId, Long executionId, @Valid TmsTestCaseExecutionCommentRQ request);
  
  TmsTestCaseExecutionCommentRS patchTestCaseExecutionComment(Long projectId, Long launchId, Long executionId, @Valid TmsTestCaseExecutionCommentRQ request);
  
  void deleteTestCaseExecutionComment(Long projectId, Long launchId, Long executionId);

  Map<Long, Launch> getEntitiesByIds(Long projectId, List<Long> launchIds);

  /**
   * Deletes multiple test case executions from launch.
   *
   * @param projectId project ID
   * @param launchId  launch ID
   * @param request   batch delete request
   * @return operation result
   */
  BatchDeleteTestCaseExecutionsResultRS batchDeleteTestCaseExecutions(Long projectId, Long launchId, BatchDeleteTestCaseExecutionsRQ request);
}
