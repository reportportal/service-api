package com.epam.reportportal.base.core.tms.controller;

import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_EDIT_PROJECT;
import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_VIEW_PROJECT;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_CASE_DESCRIPTION;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_CASE_EXPECTED_RESULT;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_CASE_INSTRUCTIONS;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_CASE_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_CASE_PRECONDITION;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestFolderCriteriaConstant.CRITERIA_TMS_TEST_FOLDER_TEST_CASE_REQUIREMENT;

import com.epam.reportportal.base.core.tms.dto.DuplicateTmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderExportFileType;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestFolderRS;
import com.epam.reportportal.base.core.tms.dto.batch.BatchReorderTestCasesRQ;
import com.epam.reportportal.base.core.tms.service.TmsTestCaseService;
import com.epam.reportportal.base.core.tms.service.TmsTestFolderService;
import com.epam.reportportal.base.infrastructure.persistence.commons.EntityUtils;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsContentSearchFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsRequirementFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestFolder;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.util.OffsetRequest;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.resolver.FilterFor;
import com.epam.reportportal.base.ws.resolver.PagingOffset;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller for managing test folders within a project. Provides endpoints to create, update,
 * retrieve, and list test folders. All endpoints are secured and require administrator privileges.
 */
@RestController
@RequestMapping("/v1/project/{projectKey}/tms/folder")
@Tag(name = "Test Folder", description = "Tms Test Folder API collection")
@RequiredArgsConstructor
public class TmsTestFolderController {

  private static final String TEST_CASE_REQUIREMENT_FILTER_PARAM =
      "filter." + Condition.CNT + CRITERIA_TMS_TEST_FOLDER_TEST_CASE_REQUIREMENT;
  private static final String NEGATED_TEST_CASE_REQUIREMENT_FILTER_PARAM =
      "filter." + Condition.NEGATIVE_MARKER + Condition.CNT
          + CRITERIA_TMS_TEST_FOLDER_TEST_CASE_REQUIREMENT;

  private final TmsTestFolderService tmsTestFolderService;
  private final TmsTestCaseService tmsTestCaseService;
  private final ProjectExtractor projectExtractor;

  /**
   * Creates a new test folder for the specified project.
   *
   * @param projectKey The key of the project to which the folder will be added.
   * @param inputDto   A request payload ({@link TmsTestFolderRQ}) containing details of the test
   *                   folder to create.
   * @return A data transfer object ({@link TmsTestFolderRS}) containing the created folder's
   * details.
   */
  @PostMapping
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Create Test Folder",
      description = "Creates a new test folder within the specified project"
  )
  @ApiResponses(value = {
      @ApiResponse(
          responseCode = "200",
          description = "Test folder successfully created",
          content = @Content(schema = @Schema(implementation = TmsTestFolderRS.class))
      ),
      @ApiResponse(responseCode = "400", description = "Invalid request body"),
      @ApiResponse(responseCode = "500", description = "Internal server error")
  })
  public TmsTestFolderRS createTestFolder(
      @Parameter(description = "Project key", required = true)
      @PathVariable("projectKey") String projectKey,
      @Parameter(description = "Test folder details", required = true)
      @RequestBody final TmsTestFolderRQ inputDto,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestFolderService.create(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        inputDto);
  }

  /**
   * Updates the details of an existing test folder in a project.
   *
   * @param projectKey The key of the project to which the folder belongs.
   * @param folderId   The ID of the folder to update.
   * @param inputDto   A request payload ({@link TmsTestFolderRQ}) containing updated folder
   *                   details.
   * @return A data transfer object ({@link TmsTestFolderRS}) with updated folder information.
   */
  @PutMapping("/{folderId}")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Update Test Folder",
      description = "Completely updates an existing test folder with new details"
  )
  @ApiResponses(value = {
      @ApiResponse(
          responseCode = "200",
          description = "Test folder successfully updated",
          content = @Content(schema = @Schema(implementation = TmsTestFolderRS.class))
      ),
      @ApiResponse(responseCode = "400", description = "Invalid request body"),
      @ApiResponse(responseCode = "500", description = "Internal server error")
  })
  @Deprecated
  public TmsTestFolderRS updateTestFolder(
      @Parameter(description = "Project key", required = true)
      @PathVariable("projectKey") String projectKey,
      @Parameter(description = "Test folder ID", required = true)
      @PathVariable("folderId") Long folderId,
      @Parameter(description = "Updated test folder details", required = true)
      @RequestBody TmsTestFolderRQ inputDto,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestFolderService.update(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        folderId,
        inputDto);
  }

  /**
   * Patches the details of an existing test folder in a project.
   *
   * @param projectKey The key of the project to which the folder belongs.
   * @param folderId   The ID of the folder to update.
   * @param inputDto   A request payload ({@link TmsTestFolderRQ}) containing updated folder
   *                   details.
   * @return A data transfer object ({@link TmsTestFolderRS}) with updated folder information.
   */
  @PatchMapping("/{folderId}")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Patch Test Folder",
      description = "Partially updates an existing test folder with provided details"
  )
  @ApiResponses(value = {
      @ApiResponse(
          responseCode = "200",
          description = "Test folder successfully patched",
          content = @Content(schema = @Schema(implementation = TmsTestFolderRS.class))
      ),
      @ApiResponse(responseCode = "400", description = "Invalid request body"),
      @ApiResponse(responseCode = "404", description = "Test folder not found"),
      @ApiResponse(responseCode = "500", description = "Internal server error")
  })
  public TmsTestFolderRS patchTestFolder(
      @Parameter(description = "Project key", required = true)
      @PathVariable("projectKey") String projectKey,
      @Parameter(description = "Test folder ID", required = true)
      @PathVariable("folderId") Long folderId,
      @Parameter(description = "Partial test folder details for update", required = true)
      @RequestBody final TmsTestFolderRQ inputDto,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestFolderService.patch(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        folderId,
        inputDto);
  }

  /**
   * Fetches details of a specific test folder by its ID.
   *
   * @param projectKey The key of the project to which the folder belongs.
   * @param folderId   The ID of the folder to retrieve.
   * @return A data transfer object ({@link TmsTestFolderRS}) containing folder information.
   */
  @GetMapping("/{folderId}")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(
      summary = "Get Test Folder by ID",
      description = "Retrieves details of a specific test folder"
  )
  @ApiResponses(value = {
      @ApiResponse(
          responseCode = "200",
          description = "Test folder details retrieved successfully",
          content = @Content(schema = @Schema(implementation = TmsTestFolderRS.class))
      ),
      @ApiResponse(responseCode = "404", description = "Test folder not found"),
      @ApiResponse(responseCode = "500", description = "Internal server error")
  })
  public TmsTestFolderRS getTestFolderById(
      @Parameter(description = "Project key", required = true)
      @PathVariable("projectKey") String projectKey,
      @Parameter(description = "Test folder ID", required = true)
      @PathVariable("folderId") Long folderId,
      @AuthenticationPrincipal ReportPortalUser user) {
    return tmsTestFolderService.getById(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        folderId
    );
  }

  /**
   * Retrieves all test folders associated with a project.
   *
   * @param projectKey The key of the project.
   * @return A list of data transfer objects ({@link TmsTestFolderRS}) representing the test
   * folders.
   */
  @GetMapping
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(
      summary = "Get Test Folders by project key",
      description = "Retrieves all test folders associated with a project"
  )
  @ApiResponses(value = {
      @ApiResponse(
          responseCode = "200",
          description = "Test folders retrieved successfully"
      ),
      @ApiResponse(responseCode = "500", description = "Internal server error")
  })
  public Page<TmsTestFolderRS> getFoldersByCriteria(
      @Parameter(description = "Project key", required = true)
      @PathVariable("projectKey") String projectKey,
      @FilterFor(TmsTestFolder.class) Filter filter,
      @Parameter(hidden = true) HttpServletRequest request,
      @AuthenticationPrincipal ReportPortalUser user,
      @Parameter(description = "Pagination parameters")
      @PagingOffset(sortable = TmsTestFolder.class) OffsetRequest offsetRequest) {
    return tmsTestFolderService.getFoldersByCriteria(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        TmsRequirementFilterSupport.withAnyRequirement(
            TmsContentSearchFilterSupport.withAllValues(filter, request::getParameterValues,
            CRITERIA_TMS_TEST_FOLDER_TEST_CASE_NAME,
            CRITERIA_TMS_TEST_FOLDER_TEST_CASE_DESCRIPTION,
            CRITERIA_TMS_TEST_FOLDER_TEST_CASE_PRECONDITION,
            CRITERIA_TMS_TEST_FOLDER_TEST_CASE_INSTRUCTIONS,
            CRITERIA_TMS_TEST_FOLDER_TEST_CASE_EXPECTED_RESULT),
            CRITERIA_TMS_TEST_FOLDER_TEST_CASE_REQUIREMENT,
            request.getParameterValues(TEST_CASE_REQUIREMENT_FILTER_PARAM),
            request.getParameterValues(NEGATED_TEST_CASE_REQUIREMENT_FILTER_PARAM)),
        offsetRequest
    );
  }

  /**
   * Deletes a test folder based on its id.
   *
   * @param projectKey The key of the project.
   * @param folderId   The id of the test folder
   */
  @DeleteMapping("/{folderId}")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Delete test folder",
      description = "Removes a test folder and all its subfolders"
  )
  @ApiResponses(value = {
      @ApiResponse(responseCode = "200", description = "Test folder successfully deleted"),
      @ApiResponse(responseCode = "404", description = "Test folder not found"),
      @ApiResponse(responseCode = "500", description = "Internal server error")
  })
  public void deleteTestFolder(
      @Parameter(description = "Project key", required = true)
      @PathVariable("projectKey") String projectKey,
      @AuthenticationPrincipal ReportPortalUser user,
      @Parameter(description = "Test folder ID to delete", required = true)
      @PathVariable("folderId") Long folderId) {
    var membership = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey));
    tmsTestFolderService.delete(
        membership, user, folderId
    );
  }

  /**
   * Exports a test folder and all its subfolders to defined format.
   *
   * @param projectKey The key of the project to which the folder belongs.
   * @param folderId   The ID of the folder to export.
   * @param fileType   The format to export the folder to.
   */
  @GetMapping("/{folderId}/export/{fileType}")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(
      summary = "Export test folder",
      description = "Exports a test folder and all its subfolders to the specified format"
  )
  @ApiResponses(value = {
      @ApiResponse(
          responseCode = "200",
          description = "Test folder exported successfully"
      ),
      @ApiResponse(responseCode = "404", description = "Test folder not found"),
      @ApiResponse(responseCode = "500", description = "Internal server error")
  })
  public void exportFolder(
      @Parameter(description = "Project key", required = true)
      @PathVariable("projectKey") String projectKey,
      @Parameter(description = "Test folder ID to export", required = true)
      @PathVariable("folderId") Long folderId,
      @Parameter(description = "Export file format", required = true)
      @PathVariable("fileType") TmsTestFolderExportFileType fileType,
      @AuthenticationPrincipal ReportPortalUser user,
      HttpServletResponse response) {
    tmsTestFolderService.exportFolderById(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        folderId,
        fileType,
        response
    );
  }

  /**
   * Duplicates a test folder with all its subfolders and test cases.
   *
   * @param projectKey The key of the project to which the folder belongs.
   * @param folderId   The ID of the folder to duplicate.
   * @param inputDto   A request payload containing details for the duplicated folder.
   * @return A data transfer object containing the duplicated folder's details and duplication statistics.
   */
  @PostMapping("/{folderId}/duplicate")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Duplicate test folder",
      description = "Duplicates a test folder with all its subfolders and test cases"
  )
  @ApiResponses(value = {
      @ApiResponse(
          responseCode = "200",
          description = "Test folder successfully duplicated",
          content = @Content(schema = @Schema(implementation = DuplicateTmsTestFolderRS.class))
      ),
      @ApiResponse(responseCode = "400", description = "Invalid request body"),
      @ApiResponse(responseCode = "404", description = "Test folder not found"),
      @ApiResponse(responseCode = "500", description = "Internal server error")
  })
  public DuplicateTmsTestFolderRS duplicateTestFolder(
      @Parameter(description = "Project key", required = true)
      @PathVariable("projectKey") String projectKey,
      @Parameter(description = "Test folder ID to duplicate", required = true)
      @PathVariable("folderId") Long folderId,
      @Parameter(description = "Duplicated folder details", required = true)
      @RequestBody final TmsTestFolderRQ inputDto,
      @AuthenticationPrincipal ReportPortalUser user) {
    var membershipDetails = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey));
    return tmsTestFolderService.duplicateFolder(
        membershipDetails,
        user,
        folderId,
        inputDto
    );
  }

  /**
   * Moves test cases inside the custom order of a folder.
   *
   * @param projectKey     The key of the project to which the folder belongs.
   * @param folderId       The ID of the folder the test cases are placed in directly.
   * @param reorderRequest The test cases to move and the test case to put them before or after.
   */
  @PatchMapping("/{folderId}/test-case/order")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "Reorder test cases in a folder",
      description = "Moves test cases of a folder as one block before or after another test case "
          + "of the same folder. The order is shared by the project and is used by "
          + "sort=position,ASC. Test cases that are not ordered yet come last."
  )
  @ApiResponses(value = {
      @ApiResponse(responseCode = "204", description = "Test cases reordered"),
      @ApiResponse(responseCode = "400", description = "Invalid request body or a test case "
          + "is not in the folder"),
      @ApiResponse(responseCode = "404", description = "Test folder not found")
  })
  public void reorderTestCases(
      @Parameter(description = "Project key", required = true)
      @PathVariable("projectKey") String projectKey,
      @Parameter(description = "Test folder ID", required = true)
      @PathVariable("folderId") Long folderId,
      @Parameter(description = "Test cases to move and the anchor test case", required = true)
      @RequestBody @Valid final BatchReorderTestCasesRQ reorderRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    tmsTestCaseService.reorder(
        projectExtractor
            .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
            .getProjectId(),
        folderId,
        reorderRequest
    );
  }
}
