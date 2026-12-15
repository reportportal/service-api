package com.epam.reportportal.base.core.tms.controller;

import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_EDIT_PROJECT;
import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_VIEW_PROJECT;

import com.epam.reportportal.base.core.tms.dto.AddTestCaseToLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.DuplicateTmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestCaseCountRS;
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
import com.epam.reportportal.base.core.tms.service.TmsManualLaunchService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsFolderSubtreeFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolderTestItem;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.util.OffsetRequest;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.resolver.FilterFor;
import com.epam.reportportal.base.ws.resolver.PagingOffset;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for managing TMS Manual Launches.
 */
@RestController
@RequestMapping("/v1/project/{projectKey}/launch/manual")
@RequiredArgsConstructor
@Tag(name = "TMS Manual Launch Controller", description = "Operations for managing TMS Manual Launches")
public class TmsManualLaunchController {

  private static final String SELECTION_NOTE = " Instead of IDs and folders, a \"select all\" "
      + "selection (the filter parameters of the Test Case Library list and the unchecked IDs) "
      + "adds the test cases of the list like a folder, with the same limit.";

  private final TmsManualLaunchService tmsManualLaunchService;
  private final ProjectExtractor projectExtractor;

  @PostMapping
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Create a new TMS Manual Launch",
      description = "Adds the test cases given by testCaseIds and/or the whole subtrees of folderIds; "
          + "when both are empty, adds all test cases of the test plan. An unknown folder returns "
          + "404; more distinct test cases (testCaseIds and folder test cases together) than "
          + "rp.tms.add-by-folder.max-test-cases.launch (default 5000) return 400. testPlan links "
          + "an existing plan (id) or creates a new plan in the same transaction (name and "
          + "milestoneId, optional description and attributes); id together with new-plan fields, "
          + "or a new plan without name or milestoneId, returns 400. Create only links the plan: "
          + "test cases join it when they are executed, as before." + SELECTION_NOTE
  )
  public CreateTmsManualLaunchRS createManualLaunch(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Valid @RequestBody CreateTmsManualLaunchRQ request,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.create(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        user,
        request
    );
  }

  @GetMapping
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(summary = "Get Manual Launches by criteria")
  public Page<TmsManualLaunchRS> getManualLaunches(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @FilterFor(Launch.class) Filter filter,
      @PagingOffset(sortable = Launch.class) OffsetRequest pageable,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.getManualLaunches(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        filter,
        pageable
    );
  }

  @GetMapping("/{launchId}")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(summary = "Get Manual Launch by ID")
  public TmsManualLaunchRS getManualLaunchById(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.getById(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId
    );
  }

  @DeleteMapping("/{launchId}")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(summary = "Delete Manual Launch by ID")
  public void deleteManualLaunch(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @AuthenticationPrincipal ReportPortalUser user) {
    tmsManualLaunchService.delete(
        projectExtractor
            .extractMembershipDetails(user, projectKey),
        launchId,
        user
    );
  }

  @PatchMapping("/{launchId}")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Patch Manual Launch",
      description = "testCaseIds are added to the launch; more distinct test cases than "
          + "rp.tms.add-by-folder.max-test-cases.launch (default 5000) return 400. testPlan "
          + "links an existing plan (id), creates and links a new plan (name and milestoneId, "
          + "optional description and attributes), or unlinks the launch (empty object). When "
          + "the launch is linked to another plan, its test cases are added to that plan; on "
          + "unlink the previous plan keeps its test cases, and the launch's executions stop "
          + "counting toward its coverage."
  )
  public TmsManualLaunchRS patchManualLaunch(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @Valid @RequestBody TmsManualLaunchRQ request,
      @AuthenticationPrincipal ReportPortalUser user) {

    return tmsManualLaunchService.patch(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        user,
        launchId,
        request
    );
  }

  @DeleteMapping
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(summary = "Batch delete Manual Launches")
  public BatchManualLaunchOperationResultRS batchDeleteManualLaunches(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "List of Launch IDs to delete", required = true)
      @RequestBody BatchDeleteManualLaunchesRQ batchDeleteManualLaunchesRQ,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.batchDeleteManualLaunches(
        projectExtractor
            .extractMembershipDetails(user, projectKey),
        batchDeleteManualLaunchesRQ,
        user
    );
  }

  /**
   * Duplicates a manual launch with all or a filtered part of its test cases.
   *
   * @param projectKey the project key
   * @param launchId   the source launch ID
   * @param request    the new launch and the test case filter
   * @param user       authenticated user
   * @return the created launch
   */
  @PostMapping("/{launchId}/duplicate")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Duplicate a Manual Launch",
      description = "Creates a manual launch with new executions (To run) of the test cases of the "
          + "source launch, taken as they are now in the Test Case Library. Results, comments and "
          + "attachments are not copied, and the source launch is not changed. Without "
          + "testCaseFilter all test cases are copied. With it, only those whose execution has one "
          + "of the statuses AND one of the priorities; a group with nothing in it does not "
          + "filter, and both groups empty give an empty launch. testPlan works as in create, a "
          + "new plan included, in one transaction. A Quick launch returns 400."
  )
  public CreateTmsManualLaunchRS duplicateManualLaunch(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Source launch ID", required = true)
      @PathVariable Long launchId,
      @Valid @RequestBody DuplicateTmsManualLaunchRQ request,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.duplicate(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        user,
        launchId,
        request
    );
  }

  /**
   * Counts the executions of a manual launch by status and by priority.
   *
   * @param projectKey the project key
   * @param launchId   the launch ID
   * @param user       authenticated user
   * @return the counts, 0 included
   */
  @GetMapping("/{launchId}/test-case/count")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(
      summary = "Count the executions of a Manual Launch by status and priority",
      description = "Returns the number of executions of every status and every priority, "
          + "0 included. Used by the filter of Duplicate launch."
  )
  public TmsManualLaunchTestCaseCountRS countManualLaunchTestCases(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.countTestCases(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId
    );
  }

  @PostMapping("/{launchId}/test-case")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Add single test case to Manual Launch",
      description = "A test case already in the launch is skipped: the request succeeds with "
          + "skippedCount 1 and successCount 0. An unknown test case returns 400."
  )
  public BatchTestCaseOperationResultRS addTestCaseToLaunch(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @Valid @RequestBody AddTestCaseToLaunchRQ request,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.addTestCaseToLaunch(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId,
        request
    );
  }

  @PostMapping("{launchId}/test-case/batch")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Batch add multiple test cases to Manual Launch",
      description = "Adds test cases by their IDs and/or the whole subtrees of folders (folderIds). "
          + "Test cases already in the launch, given by ID or through a folder, are skipped "
          + "(skippedCount, skippedTestCaseIds); unknown or repeated IDs are reported as errors. "
          + "totalCount = successCount + skippedCount + failureCount. "
          + "An unknown folder returns 404; "
          + "more distinct test cases (testCaseIds and folder test cases together) than "
          + "rp.tms.add-by-folder.max-test-cases.launch (default 5000) return 400. "
          + "All-or-nothing: nothing is written when the request fails." + SELECTION_NOTE
  )
  public BatchTestCaseOperationResultRS addTestCasesToLaunch(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @Valid @RequestBody BatchAddTestCasesToLaunchRQ request,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.addTestCasesToLaunch(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId,
        request
    );
  }

  @GetMapping("{launchId}/folder")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(summary = "Get folders of launch")
  public Page<TmsTestFolderRS> getLaunchFolders(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @FilterFor(TmsTestFolderTestItem.class) Filter filter,
      @PagingOffset(sortable = TmsTestFolderTestItem.class) OffsetRequest pageable,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.getLaunchFolders(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId,
        filter,
        pageable
    );
  }

  @GetMapping("/{launchId}/test-case/execution")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(summary = "Get all test case executions of launch")
  public Page<TmsTestCaseExecutionRS> getLaunchTestCaseExecutions(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @FilterFor(TmsTestCaseExecution.class) Filter filter,
      @PagingOffset(sortable = TmsTestCaseExecution.class) OffsetRequest pageable,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.getLaunchTestCaseExecutions(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId,
        TmsFolderSubtreeFilterSupport.withLaunchFolderSubtree(filter, launchId),
        pageable
    );
  }

  @GetMapping("/{launchId}/test-case/execution/{executionId}")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(summary = "Get specific test case execution of launch")
  public TmsTestCaseExecutionRS getTestCaseExecution(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @Parameter(description = "Execution ID", required = true)
      @PathVariable Long executionId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.getTestCaseExecution(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId,
        executionId
    );
  }

  @DeleteMapping("/{launchId}/test-case/execution/{executionId}")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(summary = "Delete specific test case execution from launch")
  public void deleteTestCaseExecution(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @Parameter(description = "Execution ID", required = true)
      @PathVariable Long executionId,
      @AuthenticationPrincipal ReportPortalUser user) {
    tmsManualLaunchService.deleteTestCaseExecution(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId,
        executionId
    );
  }

  @DeleteMapping("/{launchId}/test-case/execution")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(summary = "Batch delete test case executions from launch",
      description = "Deletes executions by their IDs, or by a \"select all\" selection: the "
          + "filter parameters of the execution list of the launch and the unchecked IDs. A "
          + "selection without executions or over rp.tms.select-all.max-executions (default "
          + "5000) returns 400.")
  public BatchDeleteTestCaseExecutionsResultRS batchDeleteTestCaseExecutions(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @Valid @RequestBody BatchDeleteTestCaseExecutionsRQ request,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.batchDeleteTestCaseExecutions(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId,
        request
    );
  }

  @GetMapping("/{launchId}/test-case/{testCaseId}/execution")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(summary = "Get all executions of specific test case in launch")
  public Page<TmsTestCaseExecutionRS> getTestCaseExecutionsInLaunch(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @Parameter(description = "Test Case ID", required = true)
      @PathVariable Long testCaseId,
      @PagingOffset OffsetRequest offsetRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.getTestCaseExecutionsInLaunchForTestCase(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId,
        testCaseId,
        offsetRequest
    );
  }

  @PatchMapping("/{launchId}/test-case/execution/{executionId}")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(summary = "Patch specific test case execution")
  public TmsTestCaseExecutionRS patchTestCaseExecution(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @Parameter(description = "Execution ID", required = true)
      @PathVariable Long executionId,
      @Valid @RequestBody TmsTestCaseExecutionRQ request,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.patchTestCaseExecution(
        projectExtractor
            .extractMembershipDetails(user, projectKey),
        launchId,
        executionId,
        request,
        user
    );
  }

  @PutMapping("/{launchId}/test-case/execution/{executionId}/comment")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(summary = "Put test case execution comment")
  public TmsTestCaseExecutionCommentRS putTestCaseExecutionComment(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @Parameter(description = "Execution ID", required = true)
      @PathVariable Long executionId,
      @Valid @RequestBody TmsTestCaseExecutionCommentRQ request,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.putTestCaseExecutionComment(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId,
        executionId,
        request
    );
  }

  @PatchMapping("/{launchId}/test-case/execution/{executionId}/comment")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(summary = "Patch test case execution comment")
  public TmsTestCaseExecutionCommentRS patchTestCaseExecutionComment(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @Parameter(description = "Execution ID", required = true)
      @PathVariable Long executionId,
      @Valid @RequestBody TmsTestCaseExecutionCommentRQ request,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsManualLaunchService.patchTestCaseExecutionComment(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId,
        executionId,
        request
    );
  }

  @DeleteMapping("/{launchId}/test-case/execution/{executionId}/comment")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(summary = "Delete test case execution comment")
  public void deleteTestCaseExecutionComment(
      @Parameter(description = "Project key", required = true)
      @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true)
      @PathVariable Long launchId,
      @Parameter(description = "Execution ID", required = true)
      @PathVariable Long executionId,
      @AuthenticationPrincipal ReportPortalUser user) {
    tmsManualLaunchService.deleteTestCaseExecutionComment(
        projectExtractor
            .extractMembershipDetails(user, projectKey)
            .getProjectId(),
        launchId,
        executionId
    );
  }
}