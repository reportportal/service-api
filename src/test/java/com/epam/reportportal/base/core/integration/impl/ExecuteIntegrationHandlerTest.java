package com.epam.reportportal.base.core.integration.impl;

import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.api.model.PluginCommandContext;
import com.epam.reportportal.api.model.PluginCommandRQ;
import com.epam.reportportal.base.core.integration.ExecuteIntegrationHandler;
import com.epam.reportportal.base.core.plugin.PluginBox;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationTypeRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationUserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.PluginTypeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.Integration;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.OrganizationUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.extension.ReportPortalExtensionPoint;
import com.epam.reportportal.extension.builtin.BuiltinCommandResolver;
import com.epam.reportportal.extension.command.ExtensionCommand;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

public class ExecuteIntegrationHandlerTest {

  private final IntegrationRepository integrationRepository = mock(IntegrationRepository.class);
  private final IntegrationTypeRepository integrationTypeRepository = mock(IntegrationTypeRepository.class);
  private final BuiltinCommandResolver builtinCommandResolver = mock(BuiltinCommandResolver.class);
  private final PluginBox pluginBox = mock(PluginBox.class);
  private final ProjectRepository projectRepository = mock(ProjectRepository.class);
  private final ProjectExtractor projectExtractor = mock(ProjectExtractor.class);
  private final OrganizationUserRepository organizationUserRepository = mock(OrganizationUserRepository.class);

  private final ExecuteIntegrationHandler executeIntegrationHandler = new ExecuteIntegrationHandlerImpl(
      integrationRepository, integrationTypeRepository, builtinCommandResolver, pluginBox, projectRepository,
      projectExtractor, organizationUserRepository);

  private static final String EMAIL = "email";
  private static final String TEST_CONNECTION = "testConnection";
  private static final Long INTEGRATION_ID = 5L;
  private static final Long PROJECT_ID = 10L;
  private static final Long ORG_ID = 1L;

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  private ReportPortalUser authenticate(UserRole role) {
    ReportPortalUser user = getRpUser("user", role, OrganizationRole.MEMBER, ProjectRole.VIEWER, PROJECT_ID);
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null));
    return user;
  }

  private ExtensionCommand<Object> mockBuiltinCommand(Integration integration) {
    ExtensionCommand<Object> command = mock(ExtensionCommand.class);
    when(integrationTypeRepository.existsByPluginTypeAndName(PluginTypeEnum.BUILT_IN, EMAIL)).thenReturn(true);
    when(builtinCommandResolver.resolve(EMAIL, TEST_CONNECTION)).thenReturn((ExtensionCommand) command);
    when(integrationRepository.findById(INTEGRATION_ID)).thenReturn(Optional.of(integration));
    return command;
  }

  private static Integration integration(String typeName, Long projectId, Long orgId) {
    IntegrationType type = new IntegrationType();
    type.setName(typeName);
    Integration integration = new Integration();
    integration.setId(INTEGRATION_ID);
    integration.setType(type);
    integration.setOrganizationId(orgId);
    if (projectId != null) {
      Project project = new Project();
      project.setId(projectId);
      integration.setProject(project);
    }
    return integration;
  }

  private void mockProject() {
    Project project = new Project();
    project.setId(PROJECT_ID);
    project.setKey("project-key");
    project.setOrganizationId(ORG_ID);
    when(projectRepository.findById(PROJECT_ID)).thenReturn(Optional.of(project));
  }

  private static MembershipDetails membership(OrganizationRole orgRole, ProjectRole projectRole) {
    MembershipDetails details = new MembershipDetails();
    details.setOrgId(ORG_ID);
    details.setOrgRole(orgRole);
    details.setProjectId(PROJECT_ID);
    details.setProjectRole(projectRole);
    return details;
  }

  private static PluginCommandRQ request(PluginCommandContext context) {
    return new PluginCommandRQ().context(context);
  }

  @Test
  void extensionCommandOnForeignProjectIntegrationIsDenied() {
    ReportPortalUser user = authenticate(UserRole.USER);
    Integration integration = integration(EMAIL, PROJECT_ID, null);
    ExtensionCommand<Object> command = mockBuiltinCommand(integration);
    mockProject();
    when(projectExtractor.findMembershipDetails(user, "project-key")).thenReturn(Optional.empty());

    ReportPortalException ex = assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION,
            request(new PluginCommandContext().integrationId(INTEGRATION_ID))));

    assertEquals(ErrorType.ACCESS_DENIED, ex.getErrorType());
    verify(command, never()).executeCommand(any(Integration.class), any(PluginCommandRQ.class));
  }

  @Test
  void extensionCommandWithContextProjectNotMatchingIntegrationIsDenied() {
    authenticate(UserRole.ADMINISTRATOR);
    ExtensionCommand<Object> command = mockBuiltinCommand(integration(EMAIL, PROJECT_ID, null));

    ReportPortalException ex = assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION,
            request(new PluginCommandContext().integrationId(INTEGRATION_ID).projectId(99L))));

    assertEquals(ErrorType.ACCESS_DENIED, ex.getErrorType());
    verify(command, never()).executeCommand(any(Integration.class), any(PluginCommandRQ.class));
  }

  @Test
  void extensionCommandWithoutDeclaredRoleRequiresProjectEditor() {
    ReportPortalUser user = authenticate(UserRole.USER);
    ExtensionCommand<Object> command = mockBuiltinCommand(integration(EMAIL, PROJECT_ID, null));
    mockProject();
    when(projectExtractor.findMembershipDetails(user, "project-key"))
        .thenReturn(Optional.of(membership(OrganizationRole.MEMBER, ProjectRole.VIEWER)));

    PluginCommandRQ rq = request(new PluginCommandContext().integrationId(INTEGRATION_ID));
    ReportPortalException ex = assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION, rq));
    assertEquals(ErrorType.ACCESS_DENIED, ex.getErrorType());

    when(projectExtractor.findMembershipDetails(user, "project-key"))
        .thenReturn(Optional.of(membership(OrganizationRole.MEMBER, ProjectRole.EDITOR)));
    executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION, rq);
    verify(command).executeCommand(any(Integration.class), any(PluginCommandRQ.class));
  }

  @Test
  void extensionCommandOnForeignOrganizationIntegrationIsDenied() {
    ReportPortalUser user = authenticate(UserRole.USER);
    ExtensionCommand<Object> command = mockBuiltinCommand(integration(EMAIL, null, ORG_ID));
    when(organizationUserRepository.findByUserIdAndOrganization_Id(user.getUserId(), ORG_ID))
        .thenReturn(Optional.empty());

    ReportPortalException ex = assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION,
            request(new PluginCommandContext().integrationId(INTEGRATION_ID))));

    assertEquals(ErrorType.ACCESS_DENIED, ex.getErrorType());
    verify(command, never()).executeCommand(any(Integration.class), any(PluginCommandRQ.class));
  }

  @Test
  void extensionCommandWithIntegrationOfAnotherPluginIsRejected() {
    authenticate(UserRole.ADMINISTRATOR);
    ExtensionCommand<Object> command = mockBuiltinCommand(integration("jira", PROJECT_ID, null));

    ReportPortalException ex = assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION,
            request(new PluginCommandContext().integrationId(INTEGRATION_ID))));

    assertEquals(ErrorType.INTEGRATION_NOT_FOUND, ex.getErrorType());
    verify(command, never()).executeCommand(any(Integration.class), any(PluginCommandRQ.class));
  }

  private ReportPortalException executeGlobalWithoutContext() {
    return assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION,
            request(new PluginCommandContext().integrationId(INTEGRATION_ID))));
  }

  @Test
  void globalIntegrationWithoutContextIsDeniedForNonAdministrator() {
    authenticate(UserRole.USER);
    ExtensionCommand<Object> command = mockBuiltinCommand(integration(EMAIL, null, null));

    assertEquals(ErrorType.ACCESS_DENIED, executeGlobalWithoutContext().getErrorType());
    verify(command, never()).executeCommand(any(Integration.class), any(PluginCommandRQ.class));
    verifyNoInteractions(projectRepository, organizationUserRepository);
  }

  @Test
  void globalIntegrationWithoutContextIsAllowedForAdministrator() {
    authenticate(UserRole.ADMINISTRATOR);
    ExtensionCommand<Object> command = mockBuiltinCommand(integration(EMAIL, null, null));

    executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION,
        request(new PluginCommandContext().integrationId(INTEGRATION_ID)));

    verify(command).executeCommand(any(Integration.class), any(PluginCommandRQ.class));
    verifyNoInteractions(projectRepository, organizationUserRepository);
  }

  private ExtensionCommand<Object> mockCommonCommand(String pluginName, String commandName) {
    when(integrationTypeRepository.existsByPluginTypeAndName(PluginTypeEnum.BUILT_IN, pluginName)).thenReturn(false);
    ExtensionCommand<Object> command = mock(ExtensionCommand.class);
    ReportPortalExtensionPoint pluginInstance = mock(ReportPortalExtensionPoint.class);
    when(pluginInstance.getCommonExtensionCommand(commandName)).thenReturn((ExtensionCommand) command);
    when(pluginBox.getInstance(pluginName, ReportPortalExtensionPoint.class)).thenReturn(Optional.of(pluginInstance));
    return command;
  }

  @Test
  void commonExtensionCommandWithoutProjectOrOrganizationIsDeniedForNonAdministrator() {
    authenticate(UserRole.USER);
    ExtensionCommand<Object> command = mockCommonCommand("epam", "synchronize");

    ReportPortalException ex = assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand("epam", "synchronize",
            new PluginCommandRQ().putArgumentsItem("userId", 2)));

    assertEquals(ErrorType.ACCESS_DENIED, ex.getErrorType());
    assertTrue(ex.getMessage().contains("requires an administrator"));
    verify(command, never()).executeCommand(any(PluginCommandRQ.class));
  }

  @Test
  void commonExtensionCommandWithEmptyContextIsDeniedForNonAdministrator() {
    authenticate(UserRole.USER);
    ExtensionCommand<Object> command = mockCommonCommand("jira", "search");

    ReportPortalException ex = assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand("jira", "search",
            request(new PluginCommandContext())));

    assertEquals(ErrorType.ACCESS_DENIED, ex.getErrorType());
    verify(command, never()).executeCommand(any(PluginCommandRQ.class));
  }

  @Test
  void commonExtensionCommandWithoutProjectOrOrganizationIsAllowedForAdministrator() {
    authenticate(UserRole.ADMINISTRATOR);
    ExtensionCommand<Object> command = mockCommonCommand("epam", "synchronize");

    executeIntegrationHandler.executeExtensionCommand("epam", "synchronize",
        new PluginCommandRQ().putArgumentsItem("userId", 2));

    verify(command).executeCommand(any(PluginCommandRQ.class));
  }

  @Test
  void globalIntegrationWithProjectContextWorksForProjectEditor() {
    ReportPortalUser user = authenticate(UserRole.USER);
    ExtensionCommand<Object> command = mockBuiltinCommand(integration(EMAIL, null, null));
    mockProject();
    when(projectExtractor.findMembershipDetails(user, "project-key"))
        .thenReturn(Optional.of(membership(OrganizationRole.MEMBER, ProjectRole.EDITOR)));

    executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION,
        request(new PluginCommandContext().integrationId(INTEGRATION_ID).projectId(PROJECT_ID)));

    verify(command).executeCommand(any(Integration.class), any(PluginCommandRQ.class));
  }

  /**
   * What the UI sends for a global integration on a project page: the integration id with the current project and its
   * organization. A global integration belongs to no project, so the requested one is accepted and the caller's role
   * there is checked.
   */
  @Test
  void globalIntegrationWithProjectAndOrganizationContextWorksForProjectEditorOnly() {
    ReportPortalUser user = authenticate(UserRole.USER);
    ExtensionCommand<Object> command = mockBuiltinCommand(integration(EMAIL, null, null));
    mockProject();
    PluginCommandRQ rq = request(
        new PluginCommandContext().integrationId(INTEGRATION_ID).projectId(PROJECT_ID).orgId(ORG_ID));

    when(projectExtractor.findMembershipDetails(user, "project-key"))
        .thenReturn(Optional.of(membership(OrganizationRole.MEMBER, ProjectRole.VIEWER)));
    assertEquals(ErrorType.ACCESS_DENIED, assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION, rq)).getErrorType());
    verify(command, never()).executeCommand(any(Integration.class), any(PluginCommandRQ.class));

    when(projectExtractor.findMembershipDetails(user, "project-key"))
        .thenReturn(Optional.of(membership(OrganizationRole.MEMBER, ProjectRole.EDITOR)));
    executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION, rq);
    verify(command).executeCommand(any(Integration.class), any(PluginCommandRQ.class));
  }

  /**
   * What the UI sends for a global integration on an organization page: the integration id with the organization.
   */
  @Test
  void globalIntegrationWithOrganizationContextWorksForOrganizationMember() {
    ReportPortalUser user = authenticate(UserRole.USER);
    ExtensionCommand<Object> command = mockBuiltinCommand(integration(EMAIL, null, null));
    OrganizationUser member = new OrganizationUser();
    member.setOrganizationRole(OrganizationRole.MEMBER);
    when(organizationUserRepository.findByUserIdAndOrganization_Id(user.getUserId(), ORG_ID))
        .thenReturn(Optional.of(member));

    executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION,
        request(new PluginCommandContext().integrationId(INTEGRATION_ID).orgId(ORG_ID)));

    verify(command).executeCommand(any(Integration.class), any(PluginCommandRQ.class));
  }

  /**
   * What the UI sends for the EPAM plugin's synchronize on the profile page: the current project. A command that
   * declares no project role needs {@link ProjectRole#EDITOR} there.
   */
  @Test
  void commonExtensionCommandWithProjectContextWorksForProjectEditor() {
    ReportPortalUser user = authenticate(UserRole.USER);
    ExtensionCommand<Object> command = mockCommonCommand("epam", "synchronize");
    mockProject();
    when(projectExtractor.findMembershipDetails(user, "project-key"))
        .thenReturn(Optional.of(membership(OrganizationRole.MEMBER, ProjectRole.EDITOR)));

    executeIntegrationHandler.executeExtensionCommand("epam", "synchronize",
        request(new PluginCommandContext().projectId(PROJECT_ID).orgId(ORG_ID)).putArgumentsItem("userId", 2));

    verify(command).executeCommand(any(PluginCommandRQ.class));
  }

  @Test
  void missingIntegrationAndDeniedIntegrationLookIdenticalToNonAdministrator() {
    authenticate(UserRole.USER);
    mockBuiltinCommand(integration(EMAIL, null, null));
    when(integrationRepository.findById(404L)).thenReturn(Optional.empty());

    ReportPortalException missing = assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION,
            request(new PluginCommandContext().integrationId(404L))));
    ReportPortalException denied = assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION,
            request(new PluginCommandContext().integrationId(INTEGRATION_ID))));

    assertEquals(ErrorType.ACCESS_DENIED, missing.getErrorType());
    assertEquals(denied.getErrorType(), missing.getErrorType());
    assertEquals(denied.getMessage(), missing.getMessage());
  }

  @Test
  void missingIntegrationIsReportedPreciselyToAdministrator() {
    authenticate(UserRole.ADMINISTRATOR);
    mockBuiltinCommand(integration(EMAIL, null, null));
    when(integrationRepository.findById(404L)).thenReturn(Optional.empty());

    ReportPortalException ex = assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand(EMAIL, TEST_CONNECTION,
            request(new PluginCommandContext().integrationId(404L))));

    assertEquals(ErrorType.INTEGRATION_NOT_FOUND, ex.getErrorType());
  }

  @Test
  void commonExtensionCommandOnForeignProjectIsDenied() {
    ReportPortalUser user = authenticate(UserRole.USER);
    when(integrationTypeRepository.existsByPluginTypeAndName(PluginTypeEnum.BUILT_IN, "jira")).thenReturn(false);
    ExtensionCommand<Object> command = mock(ExtensionCommand.class);
    ReportPortalExtensionPoint pluginInstance = mock(ReportPortalExtensionPoint.class);
    when(pluginInstance.getCommonExtensionCommand("search")).thenReturn((ExtensionCommand) command);
    when(pluginBox.getInstance("jira", ReportPortalExtensionPoint.class)).thenReturn(Optional.of(pluginInstance));
    mockProject();
    when(projectExtractor.findMembershipDetails(user, "project-key")).thenReturn(Optional.empty());

    PluginCommandRQ rq = new PluginCommandRQ().putArgumentsItem("projectId", PROJECT_ID);
    ReportPortalException ex = assertThrows(ReportPortalException.class,
        () -> executeIntegrationHandler.executeExtensionCommand("jira", "search", rq));

    assertEquals(ErrorType.ACCESS_DENIED, ex.getErrorType());
    verify(command, never()).executeCommand(any(PluginCommandRQ.class));
  }

}
