package com.epam.reportportal.base.core.tms.controller;

import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_EDIT_PROJECT;
import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_VIEW_PROJECT;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_DESCRIPTION;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_EXPECTED_RESULT;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_INSTRUCTIONS;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_PRECONDITION;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_REQUIREMENT;

import com.epam.reportportal.base.core.tms.dto.DeleteTagsRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseGenerationRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDuplicateTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDuplicateTestCasesRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCaseAttributesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCasesRQ;
import com.epam.reportportal.base.core.tms.dto.batch.BatchPatchTestCasesRS;
import com.epam.reportportal.base.core.tms.pipeline.AutoReadyOnScoresRecorded;
import com.epam.reportportal.base.core.tms.service.TmsTestCaseService;
import com.epam.reportportal.base.core.tms.validation.ValidTestFolderIdForPatchTestCase;
import com.epam.reportportal.base.core.tms.validation.ValidTestFolderIdForUpsertTestCase;
import com.epam.reportportal.base.infrastructure.persistence.commons.EntityUtils;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsContentSearchFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsFolderSubtreeFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsRequirementFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.util.OffsetRequest;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.resolver.FilterFor;
import com.epam.reportportal.base.ws.resolver.PagingOffset;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Controller for managing test cases associated with a project. All endpoints are secured and
 * require administrator privileges. Operations supported include retrieval, creation, updating, and
 * patching test cases.
 */
@RestController
@RequestMapping("/v1/project/{projectKey}/tms/test-case")
@Tag(name = "Test Case", description = "Test Case API collection")
@RequiredArgsConstructor
@Valid
public class TestCaseController {

  private static final String REQUIREMENT_FILTER_PARAM =
      "filter." + Condition.CNT + CRITERIA_TMS_TEST_CASE_REQUIREMENT;
  private static final String NEGATED_REQUIREMENT_FILTER_PARAM =
      "filter." + Condition.NEGATIVE_MARKER + Condition.CNT + CRITERIA_TMS_TEST_CASE_REQUIREMENT;

  private final TmsTestCaseService tmsTestCaseService;

  private final AutoReadyOnScoresRecorded autoReadyOnScoresRecorded;

  private final ProjectExtractor projectExtractor;

  /**
   * Retrieves a specific test case by its ID within a project.
   *
   * @param projectKey The key of the project to which the test case belongs.
   * @param testCaseId The ID of the test case to retrieve.
   * @return A data transfer object ({@link TmsTestCaseRS}) containing details of the test case.
   */
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @GetMapping("/{testCaseId}")
  @Operation(
      summary = "Get a test case by ID",
      description = "Retrieves a specific test case by its ID within a project."
  )
  @ApiResponse(responseCode = "200", description = "Successful operation")
  public TmsTestCaseRS getTestCaseById(@PathVariable("projectKey") String projectKey,
      @PathVariable("testCaseId") final long testCaseId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestCaseService.getById(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        testCaseId
    );
  }

  /**
   * Retrieves test cases associated with a specific project by criteria. Supports filtering,
   * sorting, full-text search and pagination.
   *
   * @param projectKey   The key of the project.
   * @param filter       Optional filter
   * @param user         Authenticated user
   * @return A paginated list of data transfer objects ({@link TmsTestCaseRS}) representing test
   * cases.
   */
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @GetMapping
  @Operation(
      summary = "Get test cases for a project by criteria",
      description = "Retrieves test cases associated with a specific project by criteria. "
          + "Supports filtering, sorting and full-text search."
  )
  @ApiResponse(responseCode = "200", description = "Successful operation")
  public Page<TmsTestCaseRS> getTestCasesByCriteria(
      @PathVariable("projectKey") String projectKey,
      @PagingOffset(sortable = TmsTestCase.class) OffsetRequest offsetRequest,
      @FilterFor(TmsTestCase.class) Filter filter,
      @Parameter(hidden = true) HttpServletRequest request,
      @AuthenticationPrincipal ReportPortalUser user) {
    var projectId = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
        .getProjectId();
    var subtreeFilter = TmsFolderSubtreeFilterSupport.withTestFolderSubtree(filter, projectId);
    return tmsTestCaseService.getTestCasesByCriteria(
        projectId,
        TmsRequirementFilterSupport.withAnyRequirement(
            TmsContentSearchFilterSupport.withAllValues(subtreeFilter, request::getParameterValues,
            CRITERIA_TMS_TEST_CASE_NAME, CRITERIA_TMS_TEST_CASE_DESCRIPTION,
            CRITERIA_TMS_TEST_CASE_PRECONDITION, CRITERIA_TMS_TEST_CASE_INSTRUCTIONS,
            CRITERIA_TMS_TEST_CASE_EXPECTED_RESULT),
            CRITERIA_TMS_TEST_CASE_REQUIREMENT,
            request.getParameterValues(REQUIREMENT_FILTER_PARAM),
            request.getParameterValues(NEGATED_REQUIREMENT_FILTER_PARAM)),
        offsetRequest);
  }

  /**
   * Creates a new test case within a specific project.
   *
   * @param projectKey The key of the project to which the new test case will be added.
   * @param inputDto   A request payload ({@link TmsTestCaseRQ}) containing information about the
   *                   test case to create.
   * @return A data transfer object ({@link TmsTestCaseRS}) with details of the created test case.
   */
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @PostMapping
  @Operation(
      summary = "Create a new test case",
      description = "Creates a new test case within a specific project."
  )
  @ApiResponse(responseCode = "200", description = "Test case created successfully")
  public TmsTestCaseRS createTestCase(@PathVariable("projectKey") String projectKey,
      @RequestBody @Valid @ValidTestFolderIdForUpsertTestCase final TmsTestCaseRQ inputDto,
      @AuthenticationPrincipal ReportPortalUser user) {
    var membershipDetails = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey));
    return tmsTestCaseService.create(
        membershipDetails,
        user,
        inputDto
    );
  }

  /**
   * Updates the details of an existing test case in a project.
   *
   * @param projectKey The key of the project to which the test case belongs.
   * @param testCaseId The ID of the test case to update.
   * @param inputDto   A request payload ({@link TmsTestCaseRQ}) containing updated information for
   *                   the test case.
   * @return A data transfer object ({@link TmsTestCaseRS}) with updated details of the test case.
   */
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @PutMapping("/{testCaseId}")
  @Operation(
      summary = "Update a test case",
      description = "Updates the details of an existing test case in a project."
  )
  @Deprecated
  @ApiResponse(responseCode = "200", description = "Test case updated successfully")
  public TmsTestCaseRS updateTestCase(@PathVariable("projectKey") String projectKey,
      @PathVariable("testCaseId") final long testCaseId,
      @RequestBody @Valid @ValidTestFolderIdForUpsertTestCase final TmsTestCaseRQ inputDto,
      @AuthenticationPrincipal ReportPortalUser user) {
    var membership = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey));
    return tmsTestCaseService.update(
        membership,
        user,
        testCaseId,
        inputDto
    );
  }

  /**
   * Applies a set of modifications to an existing test case in a project. Partial updates to the
   * test case's fields can be handled via this endpoint.
   *
   * @param projectKey The key of the project to which the test case belongs.
   * @param testCaseId The ID of the test case to patch.
   * @param inputDto   A request payload ({@link TmsTestCaseRQ}) containing the modifications.
   * @return A data transfer object ({@link TmsTestCaseRS}) with patched details of the test case.
   */
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @PatchMapping("/{testCaseId}")
  @Operation(
      summary = "Partially update a test case",
      description = "Applies a set of modifications to an existing test case in a project."
  )
  @ApiResponse(responseCode = "200", description = "Test case patched successfully")
  public TmsTestCaseRS patchTestCase(@PathVariable("projectKey") String projectKey,
      @PathVariable("testCaseId") final long testCaseId,
      @RequestBody @Valid @ValidTestFolderIdForPatchTestCase final TmsTestCaseRQ inputDto,
      @AuthenticationPrincipal ReportPortalUser user) {
    var membership = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey));
    return tmsTestCaseService.patch(
        membership,
        user,
        testCaseId,
        inputDto
    );
  }

  /**
   * Records AI quality scores and/or generation cost for a test case's current default
   * version. Dedicated endpoint for the AI agent, separate from create/patch — submitting
   * this is what flips {@code origin} to {@code AI} and defaults {@code status} to
   * {@code DRAFT} the first time it happens. When the pipeline that produced the case has
   * Auto-Ready on and the recorded score reaches its threshold, the case is made {@code READY}
   * right away (the answer carries the new status).
   *
   * @param projectKey The key of the project to which the test case belongs.
   * @param testCaseId The ID of the test case to record scores/generation for.
   * @param inputDto   A request payload ({@link TmsTestCaseGenerationRQ}) with quality scores
   *                   and/or generation metadata.
   * @return A data transfer object ({@link TmsTestCaseRS}) with the updated test case.
   */
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @PostMapping("/{testCaseId}/generation")
  @Operation(
      summary = "Record AI quality scores and generation metadata for a test case",
      description = "Records AI quality scores and/or generation cost for a test case's "
          + "current default version, separate from editing its content."
  )
  @ApiResponse(responseCode = "200", description = "Generation data recorded successfully")
  public TmsTestCaseRS applyGeneration(@PathVariable("projectKey") String projectKey,
      @PathVariable("testCaseId") final long testCaseId,
      @RequestBody @Valid final TmsTestCaseGenerationRQ inputDto,
      @AuthenticationPrincipal ReportPortalUser user) {
    var projectId = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
        .getProjectId();
    var response = tmsTestCaseService.applyGeneration(projectId, testCaseId, inputDto);
    // The scores are committed by now. A case of a pipeline with Auto-Ready on is promoted here, whether the
    // producer recorded the scores before or after its Upload stage passed; the answer then shows the new status.
    if (autoReadyOnScoresRecorded.evaluate(projectId, testCaseId)) {
      return tmsTestCaseService.getById(projectId, testCaseId);
    }
    return response;
  }

  /**
   * Deletes a specific test case by its ID within a project.
   *
   * @param projectKey The key of the project to which the test case belongs.
   * @param testCaseId The ID of the test case to delete.
   */
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @DeleteMapping("/{testCaseId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "Delete a test case",
      description = "Deletes a specific test case by its ID within a project."
  )
  @ApiResponse(responseCode = "204", description = "Test case deleted successfully")
  public void deleteTestCase(@PathVariable("projectKey") String projectKey,
      @PathVariable("testCaseId") final long testCaseId,
      @AuthenticationPrincipal ReportPortalUser user) {
    var membership = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey));
    tmsTestCaseService.delete(membership, user, testCaseId);
  }

  /**
   * Deletes multiple test cases by their IDs within a project.
   *
   * @param projectKey    The key of the project.
   * @param deleteRequest The object contains comma-separated list of test case IDs to delete.
   */
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @DeleteMapping("/batch")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "Delete multiple test cases",
      description = "Deletes multiple test cases by their IDs within a project."
  )
  @ApiResponse(responseCode = "204", description = "Test cases deleted successfully")
  public void deleteTestCases(@PathVariable("projectKey") String projectKey,
      @Valid @RequestBody BatchDeleteTestCasesRQ deleteRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    var membership = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey));
    tmsTestCaseService.delete(
        membership, user,
        deleteRequest
    );
  }

  /**
   * Updates multiple test cases at once, particularly useful for changing test case folder for
   * multiple test cases.
   *
   * @param projectKey   The key of the project.
   * @param patchRequest Request body containing update information and comma-separated list of test
   *                     case IDs to update.
   */
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @PatchMapping("/batch")
  @Operation(
      summary = "Partially update multiple test cases",
      description = "Updates multiple test cases at once, "
          + "particularly useful for changing test case folder for multiple test cases."
  )
  @ApiResponse(responseCode = "200", description = "Test cases updated successfully")
  public BatchPatchTestCasesRS batchPatchTestCases(@PathVariable("projectKey") String projectKey,
      @Valid @RequestBody BatchPatchTestCasesRQ patchRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestCaseService.patch(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        patchRequest
    );
  }

  /**
   * Imports test cases from a CSV file into a project.
   *
   * @param projectKey       The key of the project.
   * @param file             The CSV file containing test cases to import.
   * @param testFolderId     Optional parent folder ID.
   * @param testFolderName   Optional parent folder name to create.
   * @return Import result with imported test cases and errors/warnings.
   */
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(
      summary = "Import test cases from CSV",
      description = "Imports test cases from a CSV file into a project. Supports new CSV format with template, summary, path, labels, test steps, and expected result fields."
  )
  @ApiResponse(responseCode = "200", description = "Test cases imported successfully")
  public List<TmsTestFolderRS> importTestCases(@PathVariable("projectKey") String projectKey,
      @RequestPart("file") MultipartFile file,
      @RequestParam(value = "testFolderId", required = false) Long testFolderId,
      @RequestParam(value = "testFolderName", required = false) String testFolderName,
      @AuthenticationPrincipal ReportPortalUser user) {
    var membershipDetails = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey));
    return tmsTestCaseService.importFromFile(
        membershipDetails,
        user,
        testFolderId,
        testFolderName,
        file
    );
  }

  /**
   * Exports test cases from a project to a file. Supports JSON and CSV formats.
   *
   * @param projectKey         The key of the project.
   * @param ids                Comma-separated list of test case IDs to export. If not provided, all
   *                           test cases will be exported.
   * @param format             Format of the export file (JSON or CSV).
   * @param includeAttachments Whether to include attachments in the export (only for JSON format).
   */
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @GetMapping("/export")
  @Operation(
      summary = "Export test cases",
      description = "Exports test cases from a project to a file. Supports JSON and CSV formats."
  )
  @ApiResponse(
      responseCode = "200",
      description = "Test cases exported successfully",
      content = @Content(mediaType = "application/octet-stream")
  )
  public void exportTestCases(@PathVariable("projectKey") String projectKey,
      @RequestParam(value = "ids", required = false) List<Long> ids,
      @RequestParam(value = "format", required = false, defaultValue = "JSON") String format,
      @RequestParam(value = "includeAttachments", required = false, defaultValue = "false") boolean includeAttachments,
      @AuthenticationPrincipal ReportPortalUser user,
      HttpServletResponse response) {
    tmsTestCaseService.exportToFile(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        ids,
        format,
        includeAttachments,
        response
    );
  }

  /**
   * Deletes specific tags from a test case by attribute IDs.
   *
   * @param projectKey    The key of the project.
   * @param testCaseId    The ID of the test case.
   * @param deleteRequest Request containing attribute IDs to delete.
   */
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @DeleteMapping("/{testCaseId}/tags")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "Delete tags from a test case",
      description = "Deletes specific tags from a test case by attribute IDs."
  )
  @ApiResponse(responseCode = "204", description = "Tags deleted successfully")
  public void deleteTagsFromTestCase(@PathVariable("projectKey") String projectKey,
      @PathVariable("testCaseId") final long testCaseId,
      @Valid @RequestBody DeleteTagsRQ deleteRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    tmsTestCaseService.deleteAttributesFromTestCase(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        testCaseId,
        deleteRequest.getTagIds()
    );
  }

  /**
   * Patch specific attributes from multiple test cases.
   *
   * @param projectKey   The key of the project.
   * @param patchRequest Request containing test case IDs and attribute IDs to be patched.
   */
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @PatchMapping("/attributes/batch")
  @ResponseStatus(HttpStatus.OK)
  @Operation(
      summary = "Patch attributes from multiple test cases",
      description = "Patch specific attributes for multiple test cases by their IDs."
  )
  @ApiResponse(responseCode = "200", description = "Attributes patched successfully")
  public void patchTestCaseAttributes(@PathVariable("projectKey") String projectKey,
      @Valid @RequestBody BatchPatchTestCaseAttributesRQ patchRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    tmsTestCaseService.patchTestCaseAttributes(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        patchRequest
    );
  }

  /**
   * Creates duplicates of multiple test cases with all their related data.
   *
   * @param projectKey       The key of the project.
   * @param duplicateRequest Request containing list of test case IDs to duplicate.
   * @return A list of data transfer objects ({@link TmsTestCaseRS}) containing details of the
   * duplicated test cases.
   */
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @PostMapping("/batch/duplicate")
  @Operation(
      summary = "Duplicate multiple test cases",
      description = "Creates full copies of multiple test cases including their default versions, manual scenarios, and attachments."
  )
  @ApiResponse(responseCode = "200", description = "Test cases duplicated successfully")
  public BatchDuplicateTestCasesRS duplicateTestCases(@PathVariable("projectKey") String projectKey,
      @Valid @RequestBody BatchDuplicateTestCasesRQ duplicateRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    var membershipDetails = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey));
    return tmsTestCaseService.duplicate(
        membershipDetails,
        user,
        duplicateRequest
    );
  }
}
