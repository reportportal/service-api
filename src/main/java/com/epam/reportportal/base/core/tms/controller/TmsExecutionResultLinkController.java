package com.epam.reportportal.base.core.tms.controller;

import static com.epam.reportportal.base.auth.permissions.Permissions.ALLOWED_TO_EDIT_PROJECT;

import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultLinkRQ;
import com.epam.reportportal.base.core.tms.dto.TmsExecutionResultLinkRS;
import com.epam.reportportal.base.core.tms.service.TmsExecutionResultLinkService;
import com.epam.reportportal.base.core.tms.service.TmsExecutionResultStepsResolver;
import com.epam.reportportal.base.core.tms.service.TmsManualLaunchService;
import com.epam.reportportal.base.infrastructure.persistence.commons.EntityUtils;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.ProjectExtractor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Issues signed links that let an external system (e.g. a device cloud) write the result of one manual test case
 * execution. See {@code PublicTmsExecutionResultController} for the endpoints the links point to.
 */
@RestController
@RequestMapping("/v1/project/{projectKey}/launch/manual")
@Tag(name = "TMS Manual Launch Controller", description = "Operations for managing TMS Manual Launches")
public class TmsExecutionResultLinkController {

  static final String PUBLIC_BASE =
      "/v1/public/tms/project/{projectKey}/launch/{launchId}/execution/{executionId}";

  private final TmsExecutionResultLinkService linkService;
  private final TmsManualLaunchService tmsManualLaunchService;
  private final TmsExecutionResultStepsResolver stepsResolver;
  private final ProjectExtractor projectExtractor;
  private final String publicBaseUrl;

  // @Lazy: see PublicTmsExecutionResultController (existing circular chain of TMS services).
  public TmsExecutionResultLinkController(TmsExecutionResultLinkService linkService,
      @Lazy TmsManualLaunchService tmsManualLaunchService,
      TmsExecutionResultStepsResolver stepsResolver, ProjectExtractor projectExtractor,
      @Value("${rp.tms.execution-link.public-base-url:}") String publicBaseUrl) {
    this.linkService = linkService;
    this.tmsManualLaunchService = tmsManualLaunchService;
    this.stepsResolver = stepsResolver;
    this.projectExtractor = projectExtractor;
    this.publicBaseUrl = StringUtils.hasText(publicBaseUrl)
        ? publicBaseUrl.replaceAll("/+$", "") : "";
  }

  @PostMapping("/{launchId}/test-case/execution/{executionId}/result-link")
  @PreAuthorize(ALLOWED_TO_EDIT_PROJECT)
  @Operation(summary = "Issue a signed link for writing the result of a test case execution",
      description = "The link is bound to the caller: it stops working when the caller is disabled or loses edit access. "
          + "The response also carries the scenario steps to show to the tester. The URLs start with "
          + "rp.tms.execution-link.public-base-url; the call fails with a server error if it is not configured.")
  public TmsExecutionResultLinkRS createResultLink(
      @Parameter(description = "Project key", required = true) @PathVariable String projectKey,
      @Parameter(description = "Launch ID", required = true) @PathVariable Long launchId,
      @Parameter(description = "Execution ID", required = true) @PathVariable Long executionId,
      @Valid @RequestBody(required = false) TmsExecutionResultLinkRQ request,
      @AuthenticationPrincipal ReportPortalUser user) {
    // Relative URLs are useless to an external system, so fail instead of silently issuing them.
    if (publicBaseUrl.isEmpty()) {
      throw new ReportPortalException(ErrorType.TMS_RESULT_LINK_NOT_CONFIGURED,
          "rp.tms.execution-link.public-base-url");
    }
    var membership = projectExtractor.extractMembershipDetails(user, projectKey);
    // fails with NOT_FOUND if the execution is not part of this launch/project
    var execution = tmsManualLaunchService.getTestCaseExecution(membership.getProjectId(),
        launchId, executionId);

    var ttl = request == null || request.getTtlSeconds() == null ? null
        : Duration.ofSeconds(request.getTtlSeconds());
    var key = EntityUtils.normalizeId(membership.getProjectKey());
    var link = linkService.createLink(key, launchId, executionId, user.getUserId(), ttl);

    return new TmsExecutionResultLinkRS(key, launchId, executionId,
        buildUrl("/attachment", key, launchId, executionId, user, link),
        buildUrl("/result", key, launchId, executionId, user, link),
        Instant.ofEpochSecond(link.expiresAtEpochSecond()),
        stepsResolver.resolve(executionId, execution.getManualScenario()));
  }

  private String buildUrl(String suffix, String projectKey, Long launchId, Long executionId,
      ReportPortalUser user, TmsExecutionResultLinkService.SignedLink link) {
    return publicBaseUrl + UriComponentsBuilder.fromPath(TmsExecutionResultLinkController.PUBLIC_BASE + suffix)
        .queryParam("uid", user.getUserId())
        .queryParam("exp", link.expiresAtEpochSecond())
        .queryParam("sig", link.signature())
        .buildAndExpand(projectKey, launchId, executionId)
        .encode()
        .toUriString();
  }
}
