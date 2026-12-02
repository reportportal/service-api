/*
 * Copyright 2019 EPAM Systems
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

package com.epam.reportportal.base.core.user.impl;

import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.ProjectUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@ExtendWith(MockitoExtension.class)
class GetUserHandlerImplTest {

  @Mock
  private UserRepository userRepository;

  @Mock
  private ProjectRepository projectRepository;

  @InjectMocks
  private GetUserHandlerImpl handler;

  @Test
  void getNotExistedUserByUsername() {
    when(userRepository.findByLogin("not_exist")).thenReturn(Optional.empty());

    final ReportPortalException exception = assertThrows(
        ReportPortalException.class,
        () -> handler.getUser("not_exist",
            getRpUser("test", UserRole.ADMINISTRATOR, OrganizationRole.MEMBER, ProjectRole.VIEWER, 1L))
    );
    assertEquals("User 'not_exist' not found.", exception.getMessage());
  }

  @Test
  void getNotExistedUserByLoggedInUser() {
    when(userRepository.findByLogin("not_exist")).thenReturn(Optional.empty());

    final ReportPortalException exception = assertThrows(
        ReportPortalException.class,
        () -> handler.getUser(getRpUser("not_exist", UserRole.USER, OrganizationRole.MANAGER, ProjectRole.VIEWER, 1L))
    );
    assertEquals("User 'not_exist' not found.", exception.getMessage());
  }

  @Test
  void getUserProjectsSelfCheckDoesNotQueryUserRepository() {
    when(projectRepository.findUserProjects("jdoe")).thenReturn(List.of());

    assertEquals(0, handler.getUserProjects("jdoe",
        getRpUser("jdoe", UserRole.USER, OrganizationRole.MEMBER, ProjectRole.VIEWER, 1L)).size());

    verifyNoInteractions(userRepository);
  }

  @Test
  void getUserProjectsOfAnotherUserIsDeniedForNonAdministrator() {
    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.getUserProjects("other",
            getRpUser("jdoe", UserRole.USER, OrganizationRole.MEMBER, ProjectRole.VIEWER, 1L)));

    assertEquals(ErrorType.ACCESS_DENIED, exception.getErrorType());
    verifyNoInteractions(userRepository);
  }

  @Test
  void getUserProjectsOfAnyUserIsAllowedForAdministrator() {
    when(projectRepository.findUserProjects("other")).thenReturn(List.of());

    assertEquals(0, handler.getUserProjects("other",
        getRpUser("admin", UserRole.ADMINISTRATOR, OrganizationRole.MEMBER, ProjectRole.VIEWER, 1L)).size());
  }

  @Test
  void getUserProjectsLooksUpLoginInLowerCase() {
    User user = new User();
    user.setLogin("default");
    Project project = new Project();
    project.setName("default_personal");
    ProjectUser projectUser = new ProjectUser();
    projectUser.setUser(user);
    projectUser.setProject(project);
    projectUser.setProjectRole(ProjectRole.EDITOR);
    project.setUsers(Set.of(projectUser));
    when(projectRepository.findUserProjects("default")).thenReturn(List.of(project));

    var projects = handler.getUserProjects("DEFAULT",
        getRpUser("default", UserRole.USER, OrganizationRole.MEMBER, ProjectRole.EDITOR, 1L));

    assertEquals(Set.of("default_personal"), projects.keySet());
    assertEquals("EDITOR", projects.get("default_personal").getProjectRole());
  }
}
