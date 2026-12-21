package com.epam.reportportal.base.core.tms.controller;

import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_EDIT_PROJECT;
import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_VIEW_PROJECT;

import com.epam.reportportal.base.core.tms.TmsTestCasePriority;
import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.DuplicateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.DuplicateTmsTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsManualLaunchTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsQuickRunRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseInTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.UpdateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchAddTestCasesToPlanRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchTestCaseOperationResultRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchRemoveTestCasesFromPlanRQ;
import com.epam.reportportal.base.core.tms.service.TmsQuickLaunchService;
import com.epam.reportportal.base.core.tms.service.TmsTestPlanService;
import com.epam.reportportal.base.infrastructure.persistence.commons.EntityUtils;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsFolderSubtreeFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestPlan;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.util.OffsetRequest;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.resolver.FilterFor;
import com.epam.reportportal.base.ws.resolver.PagingOffset;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Map;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller for managing test plans within a project. Provides endpoints
 * for creating, retrieving, updating, patching, and deleting test plans.
 * All operations require administrator privileges.
 */
@RestController
@RequestMapping("/v1/project/{projectKey}/tms/test-plan")
@Tag(name = "Test Plan", description = "Test Plan API collection")
@RequiredArgsConstructor
public class TmsTestPlanController {

  private final TmsTestPlanService tmsTestPlanService;
  private final TmsQuickLaunchService tmsQuickLaunchService;
  private final ProjectExtractor projectExtractor;

  /**
   * Creates a new test plan, optionally with test cases added in the same operation.
   *
   * @param projectKey The key of the project.
   * @param testPlan  The test plan data ({@link CreateTmsTestPlanRQ}) to be created.
   * @return The details of the created test plan ({@link CreateTmsTestPlanRS}).
   */
  @PostMapping
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Create test plan",
      description = "Creates a test plan in a milestone: milestoneId is required, without it 400 "
          + "is returned. With testCaseIds and/or folderIds (whole subtrees), or "
          + "with a \"select all\" selection of the Test Case Library list instead of them, the "
          + "test cases are added to the new plan in the same transaction, and the response has "
          + "addTestCasesStatistic. If any part fails, nothing is created: an unknown milestone, "
          + "test case or folder returns 404; folders or a selection without test cases or with "
          + "more than rp.tms.add-by-folder.max-test-cases.plan (default 50000) return 400, as "
          + "does a selection combined with testCaseIds or folderIds."
  )
  public CreateTmsTestPlanRS createTestPlan(@PathVariable String projectKey,
      @Valid @RequestBody CreateTmsTestPlanRQ testPlan,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestPlanService.createWithTestCases(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        testPlan);
  }

  /**
   * Retrieves a list of test plans filtered by criteria.
   *
   * @param projectKey      The key of the project.
   * @param filter          Filter (optional).
   * @param offsetRequest   Pagination details.
   * @return Paginated list of test plans matching the criteria ({@link TmsTestPlanRS}).
   */
  @GetMapping
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  public Page<TmsTestPlanRS> getTestPlansByCriteria(
      @PathVariable String projectKey,
      @FilterFor(TmsTestPlan.class) Filter filter,
      @PagingOffset(sortable = TmsTestPlan.class) OffsetRequest offsetRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestPlanService.getByCriteria(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        filter,
        offsetRequest
    );
  }

  /**
   * Updates an existing test plan.
   *
   * @param projectKey The key of the project.
   * @param testPlanId The ID of the test plan to update.
   * @param testPlan   Updated test plan data ({@link UpdateTmsTestPlanRQ}), milestoneId required.
   * @return Updated test plan details ({@link TmsTestPlanRS}).
   */
  @PutMapping("/{id}")
  @Deprecated
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  public TmsTestPlanRS updateTestPlan(@PathVariable String projectKey,
      @PathVariable("id") Long testPlanId,
      @Valid @RequestBody UpdateTmsTestPlanRQ testPlan,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestPlanService.update(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        testPlanId,
        testPlan);
  }

  /**
   * Retrieves a specific test plan by its ID.
   *
   * @param projectKey The key of the project.
   * @param testPlanId The ID of the test plan to retrieve.
   * @return The test plan details ({@link TmsTestPlanRS}).
   */
  @GetMapping("/{id}")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  public TmsTestPlanRS getTestPlanById(@PathVariable String projectKey,
      @PathVariable("id") Long testPlanId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestPlanService.getById(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        testPlanId);
  }

  /**
   * Deletes a test plan from the specified project.
   *
   * @param projectKey The key of the project.
   * @param testPlanId The ID of the test plan to delete.
   */
  @DeleteMapping("/{id}")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  public void deleteTestPlan(@PathVariable String projectKey,
      @PathVariable("id") Long testPlanId,
      @AuthenticationPrincipal ReportPortalUser user) {
    tmsTestPlanService.delete(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        testPlanId);
  }

  /**
   * Applies partial updates to an existing test plan.
   *
   * @param projectKey The key of the project.
   * @param testPlanId The ID of the test plan to patch.
   * @param updatedTestPlan The patch data ({@link TmsTestPlanRQ}).
   * @return The updated test plan details ({@link TmsTestPlanRS}).
   */
  @PatchMapping("/{id}")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  public TmsTestPlanRS patchTestPlan(@PathVariable String projectKey,
      @PathVariable("id") Long testPlanId,
      @RequestBody TmsTestPlanRQ updatedTestPlan,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestPlanService.patch(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        testPlanId,
        updatedTestPlan);
  }

  /**
   * Adds multiple test cases to a test plan.
   *
   * @param projectKey The key of the project.
   * @param testPlanId The ID of the test plan to add test cases to.
   * @param addRequest Request containing test case IDs and/or folder IDs to add to the test plan.
   */
  @PostMapping("/{id}/test-case/batch")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Add test cases to test plan",
      description = "Adds multiple test cases to a test plan by their IDs and/or the whole subtrees "
          + "of folders (folderIds). Test cases already in the plan, given by ID or through a "
          + "folder, are skipped (skippedCount, skippedTestCaseIds); unknown or repeated IDs are "
          + "reported as errors. totalCount = successCount + skippedCount + failureCount. "
          + "An unknown folder returns 404; folders with more test cases than "
          + "rp.tms.add-by-folder.max-test-cases.plan (default 50000) return 400. Instead of IDs "
          + "and folders, a \"select all\" selection (the filter parameters of the Test Case "
          + "Library list and the unchecked IDs) adds the test cases of the list like a folder, "
          + "with the same limit."
  )
  @ApiResponse(responseCode = "204", description = "Test cases added to test plan successfully")
  public BatchTestCaseOperationResultRS addTestCasesToPlan(@PathVariable String projectKey,
      @PathVariable("id") Long testPlanId,
      @Valid @RequestBody BatchAddTestCasesToPlanRQ addRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestPlanService.addTestCasesToPlan(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        testPlanId,
        addRequest);
  }

  /**
   * Removes multiple test cases from a test plan.
   *
   * @param projectKey The key of the project.
   * @param testPlanId The ID of the test plan to remove test cases from.
   * @param removeRequest Request containing test case IDs to remove from the test plan.
   */
  @DeleteMapping("/{id}/test-case/batch")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Remove test cases from test plan",
      description = "Removes multiple test cases from a test plan by their IDs, or by a "
          + "\"select all\" selection: the filter parameters of the test case list of the plan "
          + "and the unchecked IDs. A selection without test cases or over "
          + "rp.tms.select-all.max-test-cases.edit (default 20000) returns 400."
  )
  @ApiResponse(responseCode = "204", description = "Test cases removed from test plan successfully")
  public BatchTestCaseOperationResultRS removeTestCasesFromPlan(@PathVariable String projectKey,
      @PathVariable("id") Long testPlanId,
      @Valid @RequestBody BatchRemoveTestCasesFromPlanRQ removeRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestPlanService.removeTestCasesFromPlan(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        testPlanId,
        removeRequest);
  }

  /**
   * Retrieves test cases added to a test plan with pagination.
   * Returns test cases with only the last execution.
   *
   * @param projectKey    the project key
   * @param testPlanId    the test plan ID
   * @param offsetRequest pagination details
   * @param user          authenticated user
   * @return paginated list of test cases in the test plan
   */
  @GetMapping("/{testPlanId}/test-case")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(
      summary = "Get test cases added to test plan",
      description = "Get test cases added to a test plan by its ID with pagination. "
          + "Returns test cases with only the last execution."
  )
  @ApiResponse(responseCode = "200", description = "Test cases added to test plan")
  public Page<TmsTestCaseInTestPlanRS> getTestCasesAddedToPlan(
      @PathVariable String projectKey,
      @PathVariable("testPlanId") Long testPlanId,
      @FilterFor(TmsTestCase.class) Filter filter,
      @PagingOffset(sortable = TmsTestCase.class) OffsetRequest offsetRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    var projectId = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
        .getProjectId();
    return tmsTestPlanService.getTestCasesAddedToPlan(
        projectId,
        testPlanId,
        TmsFolderSubtreeFilterSupport.withTestFolderSubtree(filter, projectId),
        offsetRequest
    );
  }

  /**
   * Retrieves a single test case in test plan with full execution history.
   *
   * @param projectKey the project key
   * @param testPlanId the test plan ID
   * @param testCaseId the test case ID
   * @param user       authenticated user
   * @return test case with last execution and all executions
   */
  @GetMapping("/{testPlanId}/test-case/{id}")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(
      summary = "Get test case in test plan",
      description = "Get a specific test case in test plan by test case ID. "
          + "Returns test case with both last execution and all executions."
  )
  @ApiResponse(responseCode = "200", description = "Test case in test plan")
  public TmsTestCaseInTestPlanRS getTestCaseInTestPlan(
      @PathVariable String projectKey,
      @PathVariable("testPlanId") Long testPlanId,
      @PathVariable("id") Long testCaseId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestPlanService.getTestCaseInTestPlan(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        testPlanId,
        testCaseId
    );
  }

  /**
   * Runs a test case of the test plan in the Quick launch of the test plan.
   *
   * @param projectKey the project key
   * @param testPlanId the test plan ID
   * @param testCaseId the test case ID
   * @param user       authenticated user
   * @return the Quick launch and the execution of the test case in it
   */
  @PostMapping("/{testPlanId}/test-case/{id}/quick-run")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Quick Run a test case of the test plan",
      description = "Runs the test case in the Quick launch of the test plan: one shared manual "
          + "launch per test plan, linked to it. Creates the Quick launch \"Quick launch for {test "
          + "plan name}\" when the test plan has none (launchCreated = true), adds the test case "
          + "to it when it is not there yet, and sets a new or To run execution to In progress. An "
          + "execution that is In progress, Passed, Failed or Skipped is not changed. Returns 404 "
          + "when the test case is not in the test plan."
  )
  @ApiResponse(responseCode = "200", description = "The execution of the test case in the Quick launch")
  public TmsQuickRunRS quickRunTestCase(
      @PathVariable String projectKey,
      @PathVariable("testPlanId") Long testPlanId,
      @PathVariable("id") Long testCaseId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsQuickLaunchService.quickRun(
        projectExtractor.extractMembershipDetails(user, EntityUtils.normalizeId(projectKey)),
        user,
        testPlanId,
        testCaseId
    );
  }

  @GetMapping("/{id}/folder")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(
      summary = "Get folders where test cases added to test plan",
      description = "Gets folders where test cases added to a test plan by test plan ID."
  )
  @ApiResponse(responseCode = "200", description = "Test folders from test plan")
  public Page<TmsTestFolderRS> getTestFoldersFromPlan(@PathVariable String projectKey,
      @PathVariable("id") Long testPlanId,
      @PagingOffset(sortable = TmsTestFolder.class) OffsetRequest offsetRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestPlanService.getTestFoldersFromPlan(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        testPlanId,
        offsetRequest
    );
  }

  /**
   * Counts the test cases of a test plan by priority.
   *
   * @param projectKey the project key
   * @param testPlanId the test plan ID
   * @param user       authenticated user
   * @return the count of every priority, 0 included
   */
  @GetMapping("/{id}/test-case/count-by-priority")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(
      summary = "Count test cases of test plan by priority",
      description = "Returns the number of test cases of the test plan for every priority, "
          + "0 included. Used by the priority filter of Duplicate test plan."
  )
  @ApiResponse(responseCode = "200", description = "Test case count per priority")
  public Map<TmsTestCasePriority, Long> countTestCasesByPriority(@PathVariable String projectKey,
      @PathVariable("id") Long testPlanId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestPlanService.countTestCasesByPriority(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        testPlanId
    );
  }

  @PostMapping("/{id}/duplicate")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Duplicate test plan",
      description = "Duplicates test plan by test plan ID. The copy links the same test cases of "
          + "the library as the source plan; no test case is copied. With `priorities`, only the "
          + "test cases of these priorities are linked, and an empty list gives an empty copy."
  )
  @ApiResponse(responseCode = "200", description = "Duplicated test plan")
  public DuplicateTmsTestPlanRS duplicateTestPlan(@PathVariable String projectKey,
      @PathVariable("id") Long testPlanId,
      @RequestBody DuplicateTmsTestPlanRQ duplicateTestPlanRQ,
      @AuthenticationPrincipal ReportPortalUser user) {
    var membershipDetails = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey));
    return tmsTestPlanService.duplicate(
        membershipDetails,
        user,
        testPlanId,
        duplicateTestPlanRQ);
  }

  @GetMapping("/name")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(
      summary = "Get test plan names",
      description = "Get a paginated list of test plan IDs and names with optional search by name or display ID."
  )
  @ApiResponse(responseCode = "200", description = "Test plan names retrieved successfully")
  public Page<TmsManualLaunchTestPlanRS> getTestPlanNames(
      @PathVariable String projectKey,
      @RequestParam(required = false) String search,
      @PagingOffset(sortable = TmsTestPlan.class) OffsetRequest offsetRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestPlanService.getTestPlanNames(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        search,
        offsetRequest
    );
  }
}