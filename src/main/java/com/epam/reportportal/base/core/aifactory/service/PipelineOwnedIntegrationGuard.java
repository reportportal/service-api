package com.epam.reportportal.base.core.aifactory.service;

import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationTypeRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.Integration;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationType;
import com.epam.reportportal.base.util.ProjectExtractor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Keeps the integration of a pipeline's CI connection under the same rule on the generic integration endpoints as on
 * the {@code /ci-connection} endpoints: only an Administrator or an Organization Manager may change or delete it.
 * <p>
 * Without it a project Editor, who may not touch {@code /ci-connection}, could still point the integration at another
 * host or delete it through {@code PUT} or {@code DELETE /v1/integration/{projectKey}/{integrationId}}.
 * <p>
 * Example: integration 12 was created by saving the CI connection of pipeline 3 (it carries {@code ownerPipelineId}).
 * An Editor calling {@code PUT /v1/integration/my_project/12} gets 403; the same call for an integration that
 * belongs to no pipeline goes through as before.
 */
@Component
@RequiredArgsConstructor
public class PipelineOwnedIntegrationGuard {

  private final PipelineCiConnectionService ciConnectionService;
  private final IntegrationRepository integrationRepository;
  private final IntegrationTypeRepository integrationTypeRepository;
  private final ProjectExtractor projectExtractor;

  /**
   * Refuses the change or deletion of one project integration when it belongs to a pipeline's CI connection and the
   * user is not allowed to manage that connection.
   *
   * @throws com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException ACCESS_DENIED (403)
   */
  public void assertCanChange(ReportPortalUser user, String projectKey, Long integrationId) {
    var membership = projectExtractor.extractMembershipDetails(user, projectKey);
    integrationRepository.findByIdAndProjectId(integrationId, membership.getProjectId())
        .filter(PipelineOwnedIntegrationGuard::belongsToPipeline)
        .ifPresent(owned -> ciConnectionService.assertCanConfigure(user, membership));
  }

  /**
   * Refuses the deletion of every project integration of a type when one of them belongs to a pipeline's CI connection
   * and the user is not allowed to manage that connection.
   * <p>
   * Example: {@code DELETE /v1/integration/my_project/all/gitlab-ci} by an Editor, while the project's only GitLab CI
   * integration is the one of pipeline 3: 403.
   */
  public void assertCanDeleteAllOfType(ReportPortalUser user, String projectKey, String integrationTypeName) {
    var membership = projectExtractor.extractMembershipDetails(user, projectKey);
    integrationTypeRepository.findByName(integrationTypeName)
        .map((IntegrationType type) -> integrationRepository.findAllByProjectIdAndTypeOrderByCreationDateDesc(
            membership.getProjectId(), type))
        .filter(integrations -> integrations.stream().anyMatch(PipelineOwnedIntegrationGuard::belongsToPipeline))
        .ifPresent(owned -> ciConnectionService.assertCanConfigure(user, membership));
  }

  private static boolean belongsToPipeline(Integration integration) {
    return integration.getParams() != null && integration.getParams().getParams() != null
        && integration.getParams().getParams().containsKey(PipelineCiConnectionService.PARAM_OWNER_PIPELINE);
  }
}
