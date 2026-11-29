package com.epam.reportportal.base.core.tms.controller;

import static com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole.MANAGER;
import static com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole.EDITOR;
import static com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole.ADMINISTRATOR;

import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.UploadAttachmentRS;
import com.epam.reportportal.base.core.tms.service.TmsAttachmentService;
import com.epam.reportportal.base.core.tms.service.TmsExecutionResultLinkService;
import com.epam.reportportal.base.core.tms.service.TmsManualLaunchService;
import com.epam.reportportal.base.infrastructure.persistence.commons.EntityUtils;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.ProjectExtractor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.EnumSet;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Public endpoints used by an external system to write the result of one manual test case execution. Access is granted
 * by a signed link issued via {@link TmsExecutionResultLinkController}; the issuer's access is re-checked on each call.
 *
 * <p>CORS is enabled so a browser-based client can call these endpoints. Credentials are not used (the signature is in
 * the URL), so a wildcard origin is safe; restrict it with {@code rp.tms.execution-link.cors.allowed-origins}.
 */
@RestController
@RequestMapping("/v1/public/tms/project/{projectKey}/launch/{launchId}/execution/{executionId}")
@CrossOrigin(origins = "${rp.tms.execution-link.cors.allowed-origins:*}",
    methods = {RequestMethod.POST, RequestMethod.PATCH, RequestMethod.OPTIONS},
    allowedHeaders = "*", maxAge = 3600)
@Tag(name = "Public TMS Execution Result",
    description = "Write the result of a manual test case execution via a signed link")
public class PublicTmsExecutionResultController {

  /**
   * Statuses an external system may set. Active statuses are rejected: moving a finished execution back to an active
   * status creates a retry item, which is not what a repeated result delivery should do.
   */
  private static final EnumSet<StatusEnum> ALLOWED_STATUSES =
      EnumSet.of(StatusEnum.PASSED, StatusEnum.FAILED, StatusEnum.SKIPPED);

  private final TmsExecutionResultLinkService linkService;
  private final UserRepository userRepository;
  private final ProjectExtractor projectExtractor;
  private final TmsAttachmentService tmsAttachmentService;
  private final TmsManualLaunchService tmsManualLaunchService;

  // @Lazy: TmsManualLaunchServiceImpl sits in an existing circular chain of TMS services; resolving it while this
  // controller is created (earlier than TmsManualLaunchController) makes that chain fail to start.
  public PublicTmsExecutionResultController(TmsExecutionResultLinkService linkService,
      UserRepository userRepository, ProjectExtractor projectExtractor,
      TmsAttachmentService tmsAttachmentService,
      @Lazy TmsManualLaunchService tmsManualLaunchService) {
    this.linkService = linkService;
    this.userRepository = userRepository;
    this.projectExtractor = projectExtractor;
    this.tmsAttachmentService = tmsAttachmentService;
    this.tmsManualLaunchService = tmsManualLaunchService;
  }

  @PostMapping(value = "/attachment", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(summary = "Upload an attachment for a test case execution via a signed link")
  public UploadAttachmentRS uploadAttachment(@PathVariable String projectKey,
      @PathVariable Long launchId, @PathVariable Long executionId,
      @RequestParam(value = "uid", required = false) Long userId,
      @RequestParam(value = "exp", required = false) Long exp,
      @RequestParam(value = "sig", required = false) String signature,
      @RequestParam("file") MultipartFile file) {
    var access = authorize(projectKey, launchId, executionId, userId, exp, signature);
    // fails with NOT_FOUND if the execution is not part of this launch/project
    tmsManualLaunchService.getTestCaseExecution(access.membership().getProjectId(), launchId,
        executionId);
    return tmsAttachmentService.uploadAttachment(access.membership().getProjectId(), file);
  }

  @PatchMapping("/result")
  @Operation(summary = "Set the result of a test case execution via a signed link",
      description = "Idempotent: repeating the same request leaves the same state. Only PASSED, FAILED and SKIPPED are "
          + "accepted. If executionComment is sent it replaces the previous comment and attachment list; an empty "
          + "executionComment is rejected (it would delete the comment).")
  public TmsTestCaseExecutionRS patchResult(@PathVariable String projectKey,
      @PathVariable Long launchId, @PathVariable Long executionId,
      @RequestParam(value = "uid", required = false) Long userId,
      @RequestParam(value = "exp", required = false) Long exp,
      @RequestParam(value = "sig", required = false) String signature,
      @Valid @RequestBody TmsTestCaseExecutionRQ request) {
    var access = authorize(projectKey, launchId, executionId, userId, exp, signature);
    validate(request);
    return tmsManualLaunchService.patchTestCaseExecution(access.membership(), launchId,
        executionId, request, access.user());
  }

  private static void validate(TmsTestCaseExecutionRQ request) {
    var status = request.getStatus() == null ? null
        : StatusEnum.fromValue(request.getStatus()).orElse(null);
    if (status == null || !ALLOWED_STATUSES.contains(status)) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "status must be one of " + ALLOWED_STATUSES);
    }
    var comment = request.getExecutionComment();
    if (comment != null && comment.getComment() == null && comment.getAttachments() == null) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "executionComment must contain a comment or attachments; omit it to keep the current one");
    }
  }

  /**
   * Verifies the signature, then re-checks that the issuer is still enabled and may edit the project.
   */
  private Access authorize(String projectKey, Long launchId, Long executionId, Long userId,
      Long exp, String signature) {
    var key = EntityUtils.normalizeId(projectKey);
    var payload = linkService.verify(key, launchId, executionId, userId, exp, signature);

    var user = userRepository.findReportPortalUser(payload.userId())
        .filter(ReportPortalUser::isEnabled)
        .orElseThrow(PublicTmsExecutionResultController::accessDenied);

    MembershipDetails membership;
    if (ADMINISTRATOR.equals(user.getUserRole())) {
      membership = projectExtractor.extractProjectDetailsAdmin(payload.projectKey());
    } else {
      membership = projectExtractor.findMembershipDetails(payload.userId(), payload.projectKey())
          .filter(details -> MANAGER == details.getOrgRole() || EDITOR == details.getProjectRole())
          .orElseThrow(PublicTmsExecutionResultController::accessDenied);
    }
    return new Access(user, membership);
  }

  private static ReportPortalException accessDenied() {
    return new ReportPortalException(ErrorType.ACCESS_DENIED,
        "Please check the list of your available projects.");
  }

  private record Access(ReportPortalUser user, MembershipDetails membership) {

  }
}
