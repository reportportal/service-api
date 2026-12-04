package com.epam.reportportal.base.core.aifactory.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationTypeRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.Integration;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationParams;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.ProjectExtractor;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PipelineOwnedIntegrationGuardTest {

  private static final String PROJECT_KEY = "my_project";
  private static final Long PROJECT_ID = 3L;
  private static final Long INTEGRATION_ID = 12L;

  @Mock
  private PipelineCiConnectionService ciConnectionService;
  @Mock
  private IntegrationRepository integrationRepository;
  @Mock
  private IntegrationTypeRepository integrationTypeRepository;
  @Mock
  private ProjectExtractor projectExtractor;
  @Mock
  private ReportPortalUser user;
  @Mock
  private MembershipDetails membership;

  @InjectMocks
  private PipelineOwnedIntegrationGuard sut;

  @BeforeEach
  void setUp() {
    when(projectExtractor.extractMembershipDetails(user, PROJECT_KEY)).thenReturn(membership);
    when(membership.getProjectId()).thenReturn(PROJECT_ID);
  }

  @Test
  void assertCanChange_ForAnIntegrationOfAPipeline_ShouldRequireTheRightToConfigureTheConnection() {
    when(integrationRepository.findByIdAndProjectId(INTEGRATION_ID, PROJECT_ID))
        .thenReturn(Optional.of(integration(Map.of("ownerPipelineId", 5L, "url", "https://gitlab.example.com"))));
    doThrow(new ReportPortalException(ErrorType.ACCESS_DENIED, "Only an Organization Manager"))
        .when(ciConnectionService).assertCanConfigure(user, membership);

    assertThrows(ReportPortalException.class, () -> sut.assertCanChange(user, PROJECT_KEY, INTEGRATION_ID));
  }

  @Test
  void assertCanChange_ForAnIntegrationOfNoPipeline_ShouldLetTheCallerThrough() {
    when(integrationRepository.findByIdAndProjectId(INTEGRATION_ID, PROJECT_ID))
        .thenReturn(Optional.of(integration(Map.of("url", "https://jira.example.com"))));

    sut.assertCanChange(user, PROJECT_KEY, INTEGRATION_ID);

    verify(ciConnectionService, never()).assertCanConfigure(any(), any());
  }

  @Test
  void assertCanChange_ForAnUnknownIntegration_ShouldLeaveItToTheHandlerToAnswerNotFound() {
    when(integrationRepository.findByIdAndProjectId(INTEGRATION_ID, PROJECT_ID)).thenReturn(Optional.empty());

    sut.assertCanChange(user, PROJECT_KEY, INTEGRATION_ID);

    verify(ciConnectionService, never()).assertCanConfigure(any(), any());
  }

  @Test
  void assertCanDeleteAllOfType_WhenOneOfThemBelongsToAPipeline_ShouldRequireTheRightToConfigure() {
    var type = new IntegrationType();
    when(integrationTypeRepository.findByName("gitlab-ci")).thenReturn(Optional.of(type));
    when(integrationRepository.findAllByProjectIdAndTypeOrderByCreationDateDesc(PROJECT_ID, type))
        .thenReturn(List.of(integration(Map.of("url", "a")), integration(Map.of("ownerPipelineId", 5L))));
    doThrow(new ReportPortalException(ErrorType.ACCESS_DENIED, "Only an Organization Manager"))
        .when(ciConnectionService).assertCanConfigure(user, membership);

    assertThrows(ReportPortalException.class, () -> sut.assertCanDeleteAllOfType(user, PROJECT_KEY, "gitlab-ci"));
  }

  @Test
  void assertCanDeleteAllOfType_WhenNoneBelongsToAPipeline_ShouldLetTheCallerThrough() {
    var type = new IntegrationType();
    when(integrationTypeRepository.findByName("jira")).thenReturn(Optional.of(type));
    when(integrationRepository.findAllByProjectIdAndTypeOrderByCreationDateDesc(PROJECT_ID, type))
        .thenReturn(List.of(integration(Map.of("url", "a"))));

    sut.assertCanDeleteAllOfType(user, PROJECT_KEY, "jira");

    verify(ciConnectionService, never()).assertCanConfigure(any(), any());
  }

  private static Integration integration(Map<String, Object> params) {
    var integration = new Integration();
    integration.setParams(new IntegrationParams(params));
    return integration;
  }
}
