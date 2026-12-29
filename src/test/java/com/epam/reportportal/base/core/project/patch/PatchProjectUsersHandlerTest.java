/*
 * Copyright 2026 EPAM Systems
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

package com.epam.reportportal.base.core.project.patch;

import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.api.model.PatchOperation;
import com.epam.reportportal.base.core.events.domain.ProjectUsersUpdatedEvent;
import com.epam.reportportal.base.core.events.domain.UnassignUserEvent;
import com.epam.reportportal.base.core.project.ProjectService;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectUserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationRepositoryCustom;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.EventAction;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.OrganizationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.Organization;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.OrganizationUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.ProjectUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

/**
 * Project membership changes on a personal organization's project: the owner can be removed from the project like any
 * other member, and only the project assignment goes (organization membership is not touched).
 */
class PatchProjectUsersHandlerTest {

  private static final Long ORG_ID = 1L;
  private static final Long PROJECT_ID = 10L;
  private static final Long OWNER_ID = 7L;
  private static final Long MEMBER_ID = 8L;

  private final UserRepository userRepository = mock(UserRepository.class);
  private final ProjectService projectService = mock(ProjectService.class);
  private final ProjectUserRepository projectUserRepository = mock(ProjectUserRepository.class);
  private final OrganizationRepositoryCustom organizationRepository = mock(OrganizationRepositoryCustom.class);
  private final ProjectRepository projectRepository = mock(ProjectRepository.class);
  private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
  private final ProjectUserAssignmentHelper assignmentHelper = mock(ProjectUserAssignmentHelper.class);

  private PatchProjectUsersHandler handler;

  @BeforeEach
  void setUp() {
    handler = new PatchProjectUsersHandler(userRepository, projectService, projectUserRepository,
        JsonMapper.builder().build(), organizationRepository, projectRepository, eventPublisher, assignmentHelper);

    var organization = new Organization();
    organization.setId(ORG_ID);
    organization.setName("owner_personal");
    organization.setOrganizationType(OrganizationType.PERSONAL);
    organization.setOwnerId(OWNER_ID);
    when(organizationRepository.findById(ORG_ID)).thenReturn(Optional.of(organization));

    var project = new Project();
    project.setId(PROJECT_ID);
    project.setName("owner_personal");
    project.setOrganizationId(ORG_ID);
    when(projectRepository.findById(PROJECT_ID)).thenReturn(Optional.of(project));

    when(projectUserRepository.findUserIdsByProjectId(PROJECT_ID)).thenReturn(List.of(OWNER_ID, MEMBER_ID));

    var principal = getRpUser("admin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER, ProjectRole.EDITOR,
        PROJECT_ID);
    SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(principal, "x"));
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  private static PatchOperation operation(Object value) {
    var op = new PatchOperation();
    op.setValue(value);
    return op;
  }

  @Test
  void replaceWithoutOwnerRemovesOnlyTheOwnersProjectAssignment() {
    var member = new User();
    member.setId(MEMBER_ID);
    var memberOrgUser = new OrganizationUser();
    memberOrgUser.setUser(member);
    var memberProjectUser = new ProjectUser().withUser(member);
    when(projectUserRepository.deleteByProjectIdAndUserIdNotInReturningUserIds(PROJECT_ID, List.of(MEMBER_ID)))
        .thenReturn(List.of(OWNER_ID));
    when(userRepository.findAllById(List.of(MEMBER_ID))).thenReturn(List.of(member));
    when(projectUserRepository.findAllByProjectIdAndUserIdIn(PROJECT_ID, List.of(MEMBER_ID)))
        .thenReturn(List.of(memberProjectUser));
    when(assignmentHelper.getOrgUserIds(ORG_ID)).thenReturn(List.of(OWNER_ID, MEMBER_ID));
    when(assignmentHelper.getOrCreateOrgUser(any(), any()))
        .thenReturn(new ProjectUserAssignmentHelper.OrgUserResult(memberOrgUser, false));
    when(assignmentHelper.evaluateProjectRole(any(), any())).thenReturn(ProjectRole.EDITOR);

    handler.replace(operation(List.of(Map.of("id", MEMBER_ID))), ORG_ID, PROJECT_ID);

    verify(projectUserRepository).deleteByProjectIdAndUserIdNotInReturningUserIds(PROJECT_ID, List.of(MEMBER_ID));
    assertOnlyProjectUnassignEvent(List.of(MEMBER_ID));
  }

  @Test
  void emptyReplaceRemovesAllProjectAssignmentsIncludingOwner() {
    handler.replace(operation(List.of()), ORG_ID, PROJECT_ID);

    verify(projectUserRepository).deleteAllByProjectId(PROJECT_ID);
    assertOnlyProjectUnassignEvent(List.of());
  }

  @Test
  void explicitRemoveOfOwnerRemovesOnlyTheOwnersProjectAssignment() {
    when(projectUserRepository.findUserIdsByProjectIdAndUserIdIn(PROJECT_ID, List.of(OWNER_ID)))
        .thenReturn(Set.of(OWNER_ID));
    when(projectUserRepository.deleteByProjectIdAndUserIdsReturningUserIds(PROJECT_ID, List.of(OWNER_ID)))
        .thenReturn(List.of(OWNER_ID));
    when(userRepository.findAllById(List.of(OWNER_ID))).thenReturn(List.of(user(OWNER_ID, "owner")));

    handler.remove(operation(List.of(Map.of("id", OWNER_ID))), ORG_ID, PROJECT_ID);

    verify(projectUserRepository).deleteByProjectIdAndUserIdsReturningUserIds(PROJECT_ID, List.of(OWNER_ID));
    assertUserUnassignEvent(captureEvents(1).getFirst(), OWNER_ID, "owner");
  }

  @Test
  void removeOfSeveralUsersPublishesAnEventForEachUser() {
    var userIds = List.of(OWNER_ID, MEMBER_ID);
    when(projectUserRepository.findUserIdsByProjectIdAndUserIdIn(PROJECT_ID, userIds))
        .thenReturn(Set.copyOf(userIds));
    when(projectUserRepository.deleteByProjectIdAndUserIdsReturningUserIds(PROJECT_ID, userIds)).thenReturn(userIds);
    when(userRepository.findAllById(userIds)).thenReturn(List.of(user(OWNER_ID, "owner"), user(MEMBER_ID, "member")));

    handler.remove(operation(List.of(Map.of("id", OWNER_ID), Map.of("id", MEMBER_ID))), ORG_ID, PROJECT_ID);

    verify(projectUserRepository).deleteByProjectIdAndUserIdsReturningUserIds(PROJECT_ID, userIds);
    var events = captureEvents(2);
    assertUserUnassignEvent(events.getFirst(), OWNER_ID, "owner");
    assertUserUnassignEvent(events.getLast(), MEMBER_ID, "member");
  }

  @Test
  void removeDoesNotPublishAnEventForUserAlreadyRemovedByConcurrentRequest() {
    var userIds = List.of(OWNER_ID, MEMBER_ID);
    when(projectUserRepository.findUserIdsByProjectIdAndUserIdIn(PROJECT_ID, userIds))
        .thenReturn(Set.copyOf(userIds));
    when(projectUserRepository.deleteByProjectIdAndUserIdsReturningUserIds(PROJECT_ID, userIds))
        .thenReturn(List.of(MEMBER_ID));
    when(userRepository.findAllById(List.of(MEMBER_ID))).thenReturn(List.of(user(MEMBER_ID, "member")));

    handler.remove(operation(List.of(Map.of("id", OWNER_ID), Map.of("id", MEMBER_ID))), ORG_ID, PROJECT_ID);

    assertUserUnassignEvent(captureEvents(1).getFirst(), MEMBER_ID, "member");
  }

  /**
   * The only event is the project unassignment: no organization membership event is published, and the handler has no
   * way to delete organization users.
   */
  private void assertOnlyProjectUnassignEvent(List<Long> expectedAfter) {
    var event = assertInstanceOf(ProjectUsersUpdatedEvent.class, captureEvents(1).getFirst());
    assertEquals(EventAction.UNASSIGN, event.getAction());
    assertEquals(List.of(OWNER_ID, MEMBER_ID), event.getBefore());
    assertEquals(expectedAfter, event.getAfter());
  }

  private static User user(Long id, String login) {
    var user = new User();
    user.setId(id);
    user.setLogin(login);
    return user;
  }

  private void assertUserUnassignEvent(ApplicationEvent actual, Long expectedUserId, String expectedLogin) {
    var event = assertInstanceOf(UnassignUserEvent.class, actual);
    assertEquals(expectedUserId, event.getUserActivityResource().getId());
    assertEquals(expectedLogin, event.getUserActivityResource().getFullName());
    assertEquals(PROJECT_ID, event.getUserActivityResource().getDefaultProjectId());
    assertEquals(ORG_ID, event.getOrganizationId());
    assertEquals("admin", event.getUserLogin());
  }

  private List<ApplicationEvent> captureEvents(int expectedEvents) {
    var captor = ArgumentCaptor.forClass(ApplicationEvent.class);
    verify(eventPublisher, times(expectedEvents)).publishEvent(captor.capture());
    verifyNoMoreInteractions(eventPublisher);
    return captor.getAllValues();
  }
}
