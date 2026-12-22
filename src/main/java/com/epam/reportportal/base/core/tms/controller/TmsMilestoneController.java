package com.epam.reportportal.base.core.tms.controller;

import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_EDIT_PROJECT;
import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_VIEW_PROJECT;

import com.epam.reportportal.base.core.tms.dto.DuplicateTmsMilestoneRS;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneCreateRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestonePatchRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanMoveRQ;
import com.epam.reportportal.base.core.tms.service.TmsMilestoneService;
import com.epam.reportportal.base.infrastructure.persistence.commons.EntityUtils;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsMilestone;
import com.epam.reportportal.base.model.Page;
import com.epam.reportportal.base.util.OffsetRequest;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.resolver.FilterFor;
import com.epam.reportportal.base.ws.resolver.PagingOffset;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller for managing milestones within a project. Provides endpoints
 * for creating, retrieving, updating, patching, and deleting milestones.
 * All operations require administrator privileges.
 */
@RestController
@RequestMapping("/v1/project/{projectKey}/tms/milestone")
@Tag(name = "Milestone", description = "Milestone API collection")
@RequiredArgsConstructor
public class TmsMilestoneController {

  private final TmsMilestoneService tmsMilestoneService;
  private final ProjectExtractor projectExtractor;

  /**
   * Creates a new milestone.
   *
   * @param projectKey  the key of the project
   * @param milestoneRQ the milestone data ({@link TmsMilestoneCreateRQ}) to be created
   * @param user        authenticated user
   * @return the details of the created milestone ({@link TmsMilestoneRS})
   */
  @PostMapping
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Create milestone",
      description = "Creates a new milestone in the project."
  )
  @ApiResponse(responseCode = "200", description = "Milestone created successfully")
  public TmsMilestoneRS createMilestone(@PathVariable String projectKey,
      @Valid @RequestBody TmsMilestoneCreateRQ milestoneRQ,
      @AuthenticationPrincipal ReportPortalUser user) {
    var projectId = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
        .getProjectId();
    return tmsMilestoneService.create(projectId, milestoneRQ);
  }

  /**
   * Retrieves a specific milestone by its ID.
   *
   * @param projectKey  the key of the project
   * @param milestoneId the ID of the milestone to retrieve
   * @param user        authenticated user
   * @return the milestone details ({@link TmsMilestoneRS})
   */
  @GetMapping("/{id}")
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(
      summary = "Get milestone by ID",
      description = "Retrieves a specific milestone by its ID."
  )
  @ApiResponse(responseCode = "200", description = "Milestone retrieved successfully")
  public TmsMilestoneRS getMilestoneById(@PathVariable String projectKey,
      @PathVariable("id") Long milestoneId,
      @AuthenticationPrincipal ReportPortalUser user) {
    var projectId = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
        .getProjectId();
    return tmsMilestoneService.getById(projectId, milestoneId);
  }

  /**
   * Retrieves a list of milestones with pagination.
   *
   * @param projectKey    the key of the project
   * @param offsetRequest pagination details
   * @param user          authenticated user
   * @return paginated list of milestones ({@link TmsMilestoneRS})
   */
  @GetMapping
  @PreAuthorize(ALLOWED_TO_VIEW_PROJECT)
  @Operation(
      summary = "Get milestones by criteria",
      description = "Retrieves a list of milestones with pagination."
  )
  @ApiResponse(responseCode = "200", description = "Milestones retrieved successfully")
  public Page<TmsMilestoneRS> getMilestonesByCriteria(
      @PathVariable String projectKey,
      @FilterFor(TmsMilestone.class) Filter filter,
      @PagingOffset(sortable = TmsMilestone.class) OffsetRequest offsetRequest,
      @AuthenticationPrincipal ReportPortalUser user) {
    var projectId = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
        .getProjectId();
    return tmsMilestoneService.getAll(projectId, filter, offsetRequest);
  }

  /**
   * Applies partial updates to an existing milestone. Absent properties are kept; an explicit
   * {@code null} {@code startDate} or {@code endDate} clears that date.
   *
   * @param projectKey  the key of the project
   * @param milestoneId the ID of the milestone to patch
   * @param milestoneRQ the patch data ({@link TmsMilestonePatchRQ})
   * @param user        authenticated user
   * @return the updated milestone details ({@link TmsMilestoneRS})
   */
  @PatchMapping("/{id}")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Patch milestone",
      description = "Applies partial updates to an existing milestone. Absent properties are kept; "
          + "an explicit null startDate or endDate clears that date."
  )
  @ApiResponse(responseCode = "200", description = "Milestone updated successfully")
  public TmsMilestoneRS patchMilestone(@PathVariable String projectKey,
      @PathVariable("id") Long milestoneId,
      @Valid @RequestBody TmsMilestonePatchRQ milestoneRQ,
      @AuthenticationPrincipal ReportPortalUser user) {
    var projectId = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
        .getProjectId();
    return tmsMilestoneService.patch(projectId, milestoneId, milestoneRQ);
  }

  /**
   * Deletes a milestone from the specified project.
   *
   * @param projectKey  the key of the project
   * @param milestoneId the ID of the milestone to delete
   * @param user        authenticated user
   */
  @DeleteMapping("/{id}")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Delete milestone",
      description = "Deletes a milestone from the specified project."
  )
  @ApiResponse(responseCode = "204", description = "Milestone deleted successfully")
  public void deleteMilestone(@PathVariable String projectKey,
      @PathVariable("id") Long milestoneId,
      @AuthenticationPrincipal ReportPortalUser user) {
    var projectId = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
        .getProjectId();
    tmsMilestoneService.delete(projectId, milestoneId);
  }

  /**
   * Add a test plan to a milestone.
   *
   * @param projectKey  the key of the project
   * @param milestoneId the ID of the milestone
   * @param testPlanId  the ID of the test plan to remove
   * @param user        authenticated user
   */
  @PostMapping("/{id}/test-plan/{testPlanId}")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Add test plan to milestone",
      description = "Adds a test plan to a milestone by their IDs."
  )
  @ApiResponse(responseCode = "204", description = "Test plan added to milestone successfully")
  public void addTestPlanToMilestone(@PathVariable String projectKey,
      @PathVariable("id") Long milestoneId,
      @PathVariable("testPlanId") Long testPlanId,
      @AuthenticationPrincipal ReportPortalUser user) {
    var projectId = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
        .getProjectId();
    tmsMilestoneService.addTestPlanToMilestone(projectId, milestoneId, testPlanId);
  }

  /**
   * Moves a test plan from a milestone to the target milestone. A test plan always belongs to a
   * milestone, so it is moved instead of being unlinked.
   *
   * @param projectKey  the key of the project
   * @param milestoneId the ID of the milestone the test plan is in
   * @param testPlanId  the ID of the test plan to move
   * @param moveRQ      the move data ({@link TmsTestPlanMoveRQ})
   * @param user        authenticated user
   */
  @PostMapping("/{id}/test-plan/{testPlanId}/move")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Move test plan to another milestone",
      description = "Moves a test plan from a milestone to the target milestone of the same "
          + "project. A test plan always belongs to a milestone, so it is moved instead of being "
          + "unlinked."
  )
  @ApiResponse(responseCode = "200", description = "Test plan moved to the target milestone")
  public void moveTestPlanToMilestone(@PathVariable String projectKey,
      @PathVariable("id") Long milestoneId,
      @PathVariable("testPlanId") Long testPlanId,
      @Valid @RequestBody TmsTestPlanMoveRQ moveRQ,
      @AuthenticationPrincipal ReportPortalUser user) {
    var projectId = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey))
        .getProjectId();
    tmsMilestoneService.moveTestPlanToMilestone(projectId, milestoneId, testPlanId,
        moveRQ.getTargetMilestoneId());
  }

  /**
   * Duplicates an existing milestone.
   *
   * @param projectKey           the key of the project
   * @param milestoneId          the ID of the milestone to duplicate
   * @param duplicateMilestoneRQ the duplicate milestone data ({@link TmsMilestoneCreateRQ})
   * @param user                 authenticated user
   * @return the duplicated milestone details ({@link TmsMilestoneRS})
   */
  @PostMapping("/{id}/duplicate")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(
      summary = "Duplicate milestone",
      description = "Duplicates an existing milestone by its ID."
  )
  @ApiResponse(responseCode = "200", description = "Milestone duplicated successfully")
  public DuplicateTmsMilestoneRS duplicateMilestone(@PathVariable String projectKey,
      @PathVariable("id") Long milestoneId,
      @Valid @RequestBody TmsMilestoneCreateRQ duplicateMilestoneRQ,
      @AuthenticationPrincipal ReportPortalUser user) {
    var membershipDetails = projectExtractor
        .extractMembershipDetails(user, EntityUtils.normalizeId(projectKey));
    return tmsMilestoneService.duplicate(membershipDetails, user, milestoneId, duplicateMilestoneRQ);
  }
}