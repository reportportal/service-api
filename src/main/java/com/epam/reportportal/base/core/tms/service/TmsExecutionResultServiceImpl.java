package com.epam.reportportal.base.core.tms.service;

import static com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole.MANAGER;
import static com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole.EDITOR;
import static com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole.ADMINISTRATOR;

import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultLinkParams;
import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentAttachmentRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionCommentAttachmentRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRQ;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.UploadAttachmentRS;
import com.epam.reportportal.base.core.tms.mapper.TmsExecutionResultMapper;
import com.epam.reportportal.base.infrastructure.persistence.commons.EntityUtils;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.ProjectExtractor;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.regex.Pattern;
import lombok.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Default implementation of {@link TmsExecutionResultService}.
 */
@Service
public class TmsExecutionResultServiceImpl implements TmsExecutionResultService {

  /**
   * Statuses an external system may set. Active statuses are rejected: moving a finished execution back to an active
   * status creates a retry item, which is not what a repeated result delivery should do.
   */
  private static final EnumSet<StatusEnum> ALLOWED_STATUSES =
      EnumSet.of(StatusEnum.PASSED, StatusEnum.FAILED, StatusEnum.SKIPPED);

  private static final Pattern ATTACHMENT_ID = Pattern.compile("\\d{1,18}");

  private final TmsExecutionResultLinkService linkService;
  private final UserRepository userRepository;
  private final ProjectExtractor projectExtractor;
  private final TmsManualLaunchService tmsManualLaunchService;
  private final TmsAttachmentService tmsAttachmentService;
  private final TmsExecutionResultStepsResolver stepsResolver;
  private final TmsExecutionResultMapper tmsExecutionResultMapper;
  private final TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository;

  // @Lazy: TmsManualLaunchServiceImpl sits in an existing circular chain of TMS services; resolving it while this
  // service is created makes that chain fail to start.
  public TmsExecutionResultServiceImpl(TmsExecutionResultLinkService linkService,
      UserRepository userRepository, ProjectExtractor projectExtractor,
      @Lazy TmsManualLaunchService tmsManualLaunchService,
      TmsAttachmentService tmsAttachmentService, TmsExecutionResultStepsResolver stepsResolver,
      TmsExecutionResultMapper tmsExecutionResultMapper,
      TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository) {
    this.linkService = linkService;
    this.userRepository = userRepository;
    this.projectExtractor = projectExtractor;
    this.tmsManualLaunchService = tmsManualLaunchService;
    this.tmsAttachmentService = tmsAttachmentService;
    this.stepsResolver = stepsResolver;
    this.tmsExecutionResultMapper = tmsExecutionResultMapper;
    this.tmsTestCaseExecutionRepository = tmsTestCaseExecutionRepository;
  }

  @Override
  public UploadAttachmentRS uploadAttachment(String projectKey, Long launchId, Long executionId,
      TmsExecutionResultLinkParams link, MultipartFile file) {
    var access = authorize(projectKey, launchId, executionId, link);
    var projectId = access.getMembership().getProjectId();
    // fails with NOT_FOUND if the execution is not part of this launch/project
    tmsManualLaunchService.getTestCaseExecution(projectId, launchId, executionId);
    return tmsAttachmentService.uploadAttachment(projectId, file);
  }

  @Override
  @Transactional(readOnly = true)
  public TmsExecutionResultRS getResult(String projectKey, Long launchId, Long executionId,
      TmsExecutionResultLinkParams link) {
    var access = authorize(projectKey, launchId, executionId, link);
    // fails with NOT_FOUND if the execution is not part of this launch/project
    var execution = tmsManualLaunchService.getTestCaseExecution(
        access.getMembership().getProjectId(), launchId, executionId);
    var result = tmsExecutionResultMapper.toExecutionResult(execution);
    result.setSteps(stepsResolver.resolve(executionId, execution.getManualScenario()));
    return result;
  }

  @Override
  @Transactional
  public TmsTestCaseExecutionRS patchResult(String projectKey, Long launchId, Long executionId,
      TmsExecutionResultLinkParams link, TmsTestCaseExecutionRQ request) {
    var access = authorize(projectKey, launchId, executionId, link);
    validate(request);
    var membership = access.getMembership();
    if (hasAttachments(request)) {
      // The merge below reads the attachment list and the patch rewrites it: hold the execution row so that two
      // parallel signed-link requests cannot overwrite each other's files. The regular user PATCH does not take
      // this lock, so a user saving the same execution at the same moment can still win (last writer wins).
      tmsTestCaseExecutionRepository.lockById(executionId);
      var current = tmsManualLaunchService.getTestCaseExecution(membership.getProjectId(), launchId,
          executionId);
      requireUnattachedUploads(membership.getProjectId(), request, current);
      appendToCurrentAttachments(request, current);
    }
    return tmsManualLaunchService.patchTestCaseExecution(membership, launchId, executionId, request,
        access.getUser());
  }

  private static boolean hasAttachments(TmsTestCaseExecutionRQ request) {
    return request.getExecutionComment() != null
        && request.getExecutionComment().getAttachments() != null;
  }

  private static void validate(TmsTestCaseExecutionRQ request) {
    var status = request.getStatus() == null ? null
        : StatusEnum.fromValue(request.getStatus()).orElse(null);
    if (status == null || !ALLOWED_STATUSES.contains(status)) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "status must be one of " + ALLOWED_STATUSES);
    }
    // A result sent through a link is a live one: the times of a past result (an import, for
    // example) are for the members of the project only, through the manual launch API
    if (request.getStartTime() != null || request.getEndTime() != null) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "startTime and endTime cannot be sent through a result link");
    }
    var comment = request.getExecutionComment();
    if (comment == null) {
      return;
    }
    if (comment.getComment() == null && comment.getAttachments() == null) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "executionComment must contain a comment or attachments; omit it to keep the current one");
    }
    if (comment.getAttachments() != null && comment.getAttachments().stream().anyMatch(
        attachment -> attachment == null || attachment.getId() == null
            || !ATTACHMENT_ID.matcher(attachment.getId()).matches())) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "executionComment.attachments must be a list of attachment ids returned by the upload");
    }
  }

  /**
   * An attachment that is not attached to this execution yet must be a fresh upload: still temporary and not linked to
   * anything. Otherwise a link holder could pull evidence of another execution (or any permanent project file) into
   * this one and make it permanent. A missing id, an id of another project and an id of an already attached file are
   * refused with the same message, so the response does not tell which ids exist.
   */
  private void requireUnattachedUploads(Long projectId, TmsTestCaseExecutionRQ request,
      TmsTestCaseExecutionRS current) {
    var attached = new HashSet<Long>();
    if (current.getExecutionComment() != null && current.getExecutionComment().getAttachments() != null) {
      current.getExecutionComment().getAttachments().stream()
          .map(TmsTestCaseExecutionCommentAttachmentRS::getId)
          .filter(Objects::nonNull)
          .forEach(attached::add);
    }
    var fresh = request.getExecutionComment().getAttachments().stream()
        .map(attachment -> Long.parseLong(attachment.getId()))
        .filter(id -> !attached.contains(id))
        .distinct()
        .toList();
    if (fresh.isEmpty()) {
      return;
    }
    var uploads = tmsAttachmentService.findAvailableAttachments(projectId, fresh);
    if (uploads.size() != fresh.size() || uploads.stream().anyMatch(upload -> upload.getExpiresAt() == null)) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "executionComment.attachments must contain only ids returned by the upload for this execution");
    }
  }

  /**
   * The regular execution PATCH replaces the whole attachment list. An external system only knows the files it
   * uploaded itself and must not remove the ones that are already attached, so the request list becomes the current
   * attachments plus the new ones, without duplicates.
   */
  private static void appendToCurrentAttachments(TmsTestCaseExecutionRQ request,
      TmsTestCaseExecutionRS current) {
    var comment = request.getExecutionComment();
    var ids = new LinkedHashSet<String>();
    if (current.getExecutionComment() != null && current.getExecutionComment().getAttachments() != null) {
      current.getExecutionComment().getAttachments().stream()
          .map(TmsTestCaseExecutionCommentAttachmentRS::getId)
          .filter(Objects::nonNull)
          .map(String::valueOf)
          .forEach(ids::add);
    }
    comment.getAttachments().stream()
        .map(TmsTestCaseExecutionCommentAttachmentRQ::getId)
        .map(id -> String.valueOf(Long.parseLong(id)))
        .forEach(ids::add);
    comment.setAttachments(ids.stream().map(TmsTestCaseExecutionCommentAttachmentRQ::new).toList());
  }

  /**
   * Verifies the signature, then re-checks that the issuer is still enabled and may edit the project.
   */
  private Access authorize(String projectKey, Long launchId, Long executionId,
      TmsExecutionResultLinkParams link) {
    var key = EntityUtils.normalizeId(projectKey);
    var payload = linkService.verify(key, launchId, executionId, link.getUid(), link.getExp(),
        link.getSig());

    var user = userRepository.findReportPortalUser(payload.userId())
        .filter(ReportPortalUser::isEnabled)
        .orElseThrow(TmsExecutionResultServiceImpl::accessDenied);

    MembershipDetails membership;
    if (ADMINISTRATOR.equals(user.getUserRole())) {
      membership = projectExtractor.extractProjectDetailsAdmin(payload.projectKey());
    } else {
      membership = projectExtractor.findMembershipDetails(payload.userId(), payload.projectKey())
          .filter(details -> MANAGER == details.getOrgRole() || EDITOR == details.getProjectRole())
          .orElseThrow(TmsExecutionResultServiceImpl::accessDenied);
    }
    return new Access(user, membership);
  }

  private static ReportPortalException accessDenied() {
    return new ReportPortalException(ErrorType.ACCESS_DENIED,
        "Please check the list of your available projects.");
  }

  @Value
  private static class Access {

    ReportPortalUser user;
    MembershipDetails membership;
  }
}
