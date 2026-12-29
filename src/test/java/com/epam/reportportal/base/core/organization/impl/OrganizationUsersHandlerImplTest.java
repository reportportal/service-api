/*
 * Copyright 2024 EPAM Systems
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.reportportal.base.core.organization.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.api.model.OrgRole;
import com.epam.reportportal.api.model.OrgUserUpdateRequest;
import com.epam.reportportal.api.model.ProjectRole;
import com.epam.reportportal.api.model.UserProjectInfo;
import com.epam.reportportal.base.core.events.domain.AssignUserEvent;
import com.epam.reportportal.base.core.events.domain.ChangeRoleEvent;
import com.epam.reportportal.base.core.organization.OrganizationUserService;
import com.epam.reportportal.base.core.project.ProjectUserService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser.OrganizationDetails;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectUserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationRepositoryCustom;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationUserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.OrganizationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.Organization;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.OrganizationUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.ProjectUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.SecurityContextUtils;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

@ExtendWith(MockitoExtension.class)
class OrganizationUsersHandlerImplTest {

  @Mock
  private OrganizationUserRepository organizationUserRepository;

  @Mock
  private OrganizationUserService organizationUserService;

  @Mock
  private OrganizationRepositoryCustom organizationRepositoryCustom;

  @Mock
  private UserRepository userRepository;

  @Mock
  private ProjectRepository projectRepository;

  @Mock
  private ProjectUserRepository projectUserRepository;

  @Mock
  private ProjectUserService projectUserService;

  @Mock
  private ApplicationEventPublisher eventPublisher;

  @InjectMocks
  private OrganizationUsersHandlerImpl organizationUsersHandler;

  private static final Long ORG_ID = 1L;
  private static final Long FOREIGN_ORG_ID = 2L;
  private static final Long FOREIGN_PROJECT_ID = 302L;
  private static final Long USER_ID = 100L;
  private static final String USER_LOGIN = "testuser";
  private static final String USER_EMAIL = "testuser@example.com";

  private Organization organization;
  private OrganizationUser organizationUser;
  private ReportPortalUser reportPortalUser;

  @BeforeEach
  void setUp() {
    User testUser = new User();
    testUser.setId(USER_ID);
    testUser.setLogin(USER_LOGIN);
    testUser.setEmail(USER_EMAIL);
    testUser.setRole(UserRole.USER);

    organization = new Organization();
    organization.setId(ORG_ID);
    organization.setName("Personal Organization");
    organization.setSlug("personal-org");
    organization.setOrganizationType(OrganizationType.PERSONAL);
    organization.setOwnerId(USER_ID);
    organization.setCreatedAt(Instant.now());
    organization.setUpdatedAt(Instant.now());

    organizationUser = new OrganizationUser();
    organizationUser.setUser(testUser);
    organizationUser.setOrganization(organization);
    organizationUser.setOrganizationRole(OrganizationRole.MEMBER);

    Map<String, OrganizationDetails> orgDetails = new HashMap<>();
    OrganizationDetails orgDetail = new OrganizationDetails(
        ORG_ID,
        "Personal Organization",
        OrganizationRole.MEMBER,
        new HashMap<>()
    );
    orgDetails.put(ORG_ID.toString(), orgDetail);

    reportPortalUser = ReportPortalUser.userBuilder()
        .withUserName(USER_LOGIN)
        .withPassword("test")
        .withUserId(USER_ID)
        .withEmail(USER_EMAIL)
        .withUserRole(UserRole.USER)
        .withAuthorities(java.util.Set.of(new SimpleGrantedAuthority(UserRole.USER.getAuthority())))
        .withOrganizationDetails(orgDetails)
        .build();
  }

  @Test
  @DisplayName("User cannot unassign themselves from personal organization")
  void unassignUser_WhenUserTriesToUnassignFromPersonalOrganization_ShouldThrowException() {
    // Given
    when(organizationUserRepository.findByUserIdAndOrganization_Id(USER_ID, ORG_ID))
        .thenReturn(Optional.of(organizationUser));

    try (MockedStatic<SecurityContextUtils> mockedSecurityContext = org.mockito.Mockito.mockStatic(
        SecurityContextUtils.class)) {
      mockedSecurityContext.when(SecurityContextUtils::getPrincipal).thenReturn(reportPortalUser);

      // When & Then
      ReportPortalException exception = assertThrows(ReportPortalException.class,
          () -> organizationUsersHandler.unassignUser(ORG_ID, USER_ID));

      assertEquals(ErrorType.ACCESS_DENIED, exception.getErrorType());
      assertEquals("You do not have enough permissions. User 100 cannot be unassigned from personal organization",
          exception.getMessage());

      verify(organizationUserService, never()).removeOrganizationUserEntry(any(OrganizationUser.class),
          any(ReportPortalUser.class));
    }
  }

  @Test
  @DisplayName("User can unassign themselves from non-personal organization")
  void unassignUser_WhenUserTriesToUnassignFromNonPersonalOrganization_ShouldAllowUnassignment() {
    // Given
    organization.setOrganizationType(OrganizationType.INTERNAL);
    organization.setOwnerId(null);

    when(organizationUserRepository.findByUserIdAndOrganization_Id(USER_ID, ORG_ID))
        .thenReturn(Optional.of(organizationUser));
    doNothing().when(organizationUserService)
        .removeOrganizationUserEntry(eq(organizationUser), any(ReportPortalUser.class));

    try (MockedStatic<SecurityContextUtils> mockedSecurityContext = org.mockito.Mockito.mockStatic(
        SecurityContextUtils.class)) {
      mockedSecurityContext.when(SecurityContextUtils::getPrincipal).thenReturn(reportPortalUser);

      // When
      organizationUsersHandler.unassignUser(ORG_ID, USER_ID);

      // Then
      verify(organizationUserService).removeOrganizationUserEntry(eq(organizationUser), eq(reportPortalUser));
    }
  }

  @Test
  @DisplayName("User can unassign another user from personal organization if they have manager role")
  void unassignUser_WhenManagerTriesToUnassignAnotherUserFromPersonalOrganization_ShouldAllowUnassignment() {
    // Given
    Long differentUserId = 200L;
    User differentUser = new User();
    differentUser.setId(differentUserId);
    differentUser.setLogin("differentuser");
    differentUser.setEmail("differentuser@example.com");

    OrganizationUser differentOrgUser = new OrganizationUser();
    differentOrgUser.setUser(differentUser);
    differentOrgUser.setOrganization(organization);
    differentOrgUser.setOrganizationRole(OrganizationRole.MEMBER);

    Map<String, OrganizationDetails> orgDetails = new HashMap<>();
    OrganizationDetails orgDetail = new OrganizationDetails(
        ORG_ID,
        "Personal Organization",
        OrganizationRole.MANAGER,
        new HashMap<>()
    );
    orgDetails.put(ORG_ID.toString(), orgDetail);

    ReportPortalUser managerUser = ReportPortalUser.userBuilder()
        .withUserName(USER_LOGIN)
        .withPassword("test")
        .withUserId(USER_ID)
        .withEmail(USER_EMAIL)
        .withUserRole(UserRole.USER)
        .withAuthorities(java.util.Set.of(new SimpleGrantedAuthority(UserRole.USER.getAuthority())))
        .withOrganizationDetails(orgDetails)
        .build();

    when(organizationUserRepository.findByUserIdAndOrganization_Id(differentUserId, ORG_ID))
        .thenReturn(Optional.of(differentOrgUser));
    doNothing().when(organizationUserService)
        .removeOrganizationUserEntry(eq(differentOrgUser), any(ReportPortalUser.class));

    try (MockedStatic<SecurityContextUtils> mockedSecurityContext = org.mockito.Mockito.mockStatic(
        SecurityContextUtils.class)) {
      mockedSecurityContext.when(SecurityContextUtils::getPrincipal).thenReturn(managerUser);

      // When
      organizationUsersHandler.unassignUser(ORG_ID, differentUserId);

      // Then
      verify(organizationUserService).removeOrganizationUserEntry(eq(differentOrgUser), eq(managerUser));
    }
  }

  @Test
  @DisplayName("User can unassign themselves from personal organization if they are not the owner")
  void unassignUser_WhenUserTriesToUnassignFromPersonalOrganizationAsNonOwner_ShouldAllowUnassignment() {
    // Given
    organization.setOwnerId(300L);

    when(organizationUserRepository.findByUserIdAndOrganization_Id(USER_ID, ORG_ID))
        .thenReturn(Optional.of(organizationUser));
    doNothing().when(organizationUserService)
        .removeOrganizationUserEntry(eq(organizationUser), any(ReportPortalUser.class));

    try (MockedStatic<SecurityContextUtils> mockedSecurityContext = org.mockito.Mockito.mockStatic(
        SecurityContextUtils.class)) {
      mockedSecurityContext.when(SecurityContextUtils::getPrincipal).thenReturn(reportPortalUser);

      // When
      organizationUsersHandler.unassignUser(ORG_ID, USER_ID);

      // Then
      verify(organizationUserService).removeOrganizationUserEntry(eq(organizationUser), eq(reportPortalUser));
    }
  }

  @Test
  @DisplayName("Update organization user with foreign project ID should fail and not save project user")
  void updateOrganizationUserDetailsWhenForeignProjectIdShouldThrowBadRequest() {
    // Given
    Project foreignProject = new Project();
    foreignProject.setId(FOREIGN_PROJECT_ID);
    foreignProject.setOrganizationId(FOREIGN_ORG_ID);

    when(organizationRepositoryCustom.findById(ORG_ID)).thenReturn(Optional.of(organization));
    when(organizationUserRepository.findByUserIdAndOrganization_Id(USER_ID, ORG_ID))
        .thenReturn(Optional.of(organizationUser));
    when(projectRepository.findById(FOREIGN_PROJECT_ID)).thenReturn(Optional.of(foreignProject));
    User user = organizationUser.getUser();
    OrgUserUpdateRequest updateRequest = new OrgUserUpdateRequest()
        .orgRole(OrgRole.MEMBER)
        .projects(List.of(new UserProjectInfo()
            .id(FOREIGN_PROJECT_ID)
            .projectRole(ProjectRole.EDITOR)));

    when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

    try (MockedStatic<SecurityContextUtils> mockedSecurityContext = org.mockito.Mockito.mockStatic(
        SecurityContextUtils.class)) {
      mockedSecurityContext.when(SecurityContextUtils::getPrincipal).thenReturn(reportPortalUser);

      // When & Then
      ReportPortalException exception = assertThrows(ReportPortalException.class,
          () -> organizationUsersHandler.updateOrganizationUserDetails(ORG_ID, USER_ID, updateRequest));

      assertEquals(ErrorType.BAD_REQUEST_ERROR, exception.getErrorType());
      verify(projectUserRepository, never()).save(any());
    }
  }

  @Test
  @DisplayName("Upsert of a UPSA user into an external organization should be denied")
  void updateOrganizationUserDetailsWhenUpsaUserInExternalOrganizationShouldThrow() {
    organization.setOrganizationType(OrganizationType.EXTERNAL);
    User user = organizationUser.getUser();
    user.setUserType(com.epam.reportportal.base.infrastructure.persistence.entity.user.UserType.UPSA);
    when(organizationRepositoryCustom.findById(ORG_ID)).thenReturn(Optional.of(organization));
    when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
    when(organizationUserRepository.findByUserIdAndOrganization_Id(USER_ID, ORG_ID)).thenReturn(Optional.empty());

    OrgUserUpdateRequest updateRequest = new OrgUserUpdateRequest().orgRole(OrgRole.MEMBER).projects(List.of());

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> organizationUsersHandler.updateOrganizationUserDetails(ORG_ID, USER_ID, updateRequest));
    assertEquals(ErrorType.UPSA_USER_DENIED, exception.getErrorType());
    verify(organizationUserRepository, never()).save(any());
  }

  @Test
  @DisplayName("Upsert of an existing UPSA member of an external organization is allowed")
  void updateOrganizationUserDetailsWhenExistingUpsaMemberInExternalOrganizationShouldSucceed() {
    organization.setOrganizationType(OrganizationType.EXTERNAL);
    User user = organizationUser.getUser();
    user.setUserType(com.epam.reportportal.base.infrastructure.persistence.entity.user.UserType.UPSA);
    when(organizationRepositoryCustom.findById(ORG_ID)).thenReturn(Optional.of(organization));
    when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
    when(organizationUserRepository.findByUserIdAndOrganization_Id(USER_ID, ORG_ID))
        .thenReturn(Optional.of(organizationUser));

    OrgUserUpdateRequest updateRequest = new OrgUserUpdateRequest().orgRole(OrgRole.MEMBER).projects(List.of());

    try (MockedStatic<SecurityContextUtils> mockedSecurityContext = org.mockito.Mockito.mockStatic(
        SecurityContextUtils.class)) {
      mockedSecurityContext.when(SecurityContextUtils::getPrincipal).thenReturn(reportPortalUser);

      organizationUsersHandler.updateOrganizationUserDetails(ORG_ID, USER_ID, updateRequest);

      verify(organizationUserRepository).save(organizationUser);
    }
  }

  @Test
  @DisplayName("Adding a project to an existing member publishes an assign event for the new project only")
  void updateOrganizationUserDetailsShouldPublishEventForNewProjectOnly() {
    Long existingProjectId = 10L;
    Long newProjectId = 11L;
    when(organizationUserRepository.findByUserIdAndOrganization_Id(USER_ID, ORG_ID))
        .thenReturn(Optional.of(organizationUser));
    when(projectUserRepository.findProjectUserByUserIdAndProjectId(USER_ID, existingProjectId))
        .thenReturn(Optional.of(projectUser(
            com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole.VIEWER)));
    when(projectUserRepository.findProjectUserByUserIdAndProjectId(USER_ID, newProjectId))
        .thenReturn(Optional.empty());

    var events = updateProjectsAndCaptureEvents(1, existingProjectId, newProjectId);

    assertAssignEvent(events.getFirst(), newProjectId);
  }

  @Test
  @DisplayName("Adding a user to an organization with a project publishes organization and project assign events")
  void updateOrganizationUserDetailsShouldPublishOrganizationAndProjectEventsForNewMember() {
    Long projectId = 10L;
    organization.setOrganizationType(OrganizationType.INTERNAL);
    when(organizationUserRepository.findByUserIdAndOrganization_Id(USER_ID, ORG_ID)).thenReturn(Optional.empty());
    when(projectUserRepository.findProjectUserByUserIdAndProjectId(USER_ID, projectId)).thenReturn(Optional.empty());

    var events = updateProjectsAndCaptureEvents(2, projectId);

    assertAssignEvent(events.getFirst(), null);
    assertAssignEvent(events.getLast(), projectId);
  }

  @Test
  @DisplayName("Changing a project role publishes a change role event for that project only")
  void updateOrganizationUserDetailsShouldPublishChangeRoleEventForChangedProjectOnly() {
    Long unchangedProjectId = 10L;
    Long changedProjectId = 11L;
    when(organizationUserRepository.findByUserIdAndOrganization_Id(USER_ID, ORG_ID))
        .thenReturn(Optional.of(organizationUser));
    when(projectUserRepository.findProjectUserByUserIdAndProjectId(USER_ID, unchangedProjectId))
        .thenReturn(Optional.of(projectUser(
            com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole.VIEWER)));
    when(projectUserRepository.findProjectUserByUserIdAndProjectId(USER_ID, changedProjectId))
        .thenReturn(Optional.of(projectUser(
            com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole.EDITOR)));

    var events = updateProjectsAndCaptureEvents(1, unchangedProjectId, changedProjectId);

    var event = assertInstanceOf(ChangeRoleEvent.class, events.getFirst());
    assertEquals(USER_ID, event.getUserActivityResource().getId());
    assertEquals(USER_LOGIN, event.getUserActivityResource().getFullName());
    assertEquals(changedProjectId, event.getUserActivityResource().getDefaultProjectId());
    assertEquals("Editor", event.getOldRole());
    assertEquals("Viewer", event.getNewRole());
    assertEquals(ORG_ID, event.getOrganizationId());
    assertEquals(USER_LOGIN, event.getUserLogin());
  }

  private static ProjectUser projectUser(
      com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole role) {
    return new ProjectUser().withProjectRole(role);
  }

  private List<ApplicationEvent> updateProjectsAndCaptureEvents(int expectedEvents, Long... projectIds) {
    when(organizationRepositoryCustom.findById(ORG_ID)).thenReturn(Optional.of(organization));
    when(userRepository.findById(USER_ID)).thenReturn(Optional.of(organizationUser.getUser()));
    for (Long projectId : projectIds) {
      var project = new Project();
      project.setId(projectId);
      project.setOrganizationId(ORG_ID);
      when(projectRepository.findById(projectId)).thenReturn(Optional.of(project));
    }
    var request = new OrgUserUpdateRequest()
        .orgRole(OrgRole.MEMBER)
        .projects(Arrays.stream(projectIds)
            .map(id -> new UserProjectInfo().id(id).projectRole(ProjectRole.VIEWER))
            .toList());

    try (MockedStatic<SecurityContextUtils> mockedSecurityContext = org.mockito.Mockito.mockStatic(
        SecurityContextUtils.class)) {
      mockedSecurityContext.when(SecurityContextUtils::getPrincipal).thenReturn(reportPortalUser);
      organizationUsersHandler.updateOrganizationUserDetails(ORG_ID, USER_ID, request);
    }

    var captor = ArgumentCaptor.forClass(ApplicationEvent.class);
    verify(eventPublisher, times(expectedEvents)).publishEvent(captor.capture());
    return captor.getAllValues();
  }

  private void assertAssignEvent(ApplicationEvent actual, Long expectedProjectId) {
    var event = assertInstanceOf(AssignUserEvent.class, actual);
    assertEquals(USER_ID, event.getUserActivityResource().getId());
    assertEquals(USER_LOGIN, event.getUserActivityResource().getFullName());
    assertEquals(expectedProjectId, event.getUserActivityResource().getDefaultProjectId());
    assertEquals(ORG_ID, event.getOrganizationId());
  }
}
