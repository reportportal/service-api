/*
 * Copyright 2025 EPAM Systems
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

import static com.epam.reportportal.api.model.OrgRole.MANAGER;
import static com.epam.reportportal.base.infrastructure.persistence.commons.Predicates.equalTo;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers.formattedSupplier;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.BAD_REQUEST_ERROR;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.ORGANIZATION_NOT_FOUND;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.USER_ALREADY_ASSIGNED;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.USER_NOT_FOUND;
import static com.epam.reportportal.base.util.OffsetUtils.responseWithPageParameters;
import static com.epam.reportportal.base.util.OrganizationUserValidator.validateUserRoles;
import static com.epam.reportportal.base.util.OrganizationUserValidator.validateUserType;
import static com.epam.reportportal.base.util.SecurityContextUtils.getPrincipal;
import static com.epam.reportportal.base.ws.converter.converters.OrganizationConverter.ORG_USER_ACCOUNT_TO_ORG_USER;
import static com.epam.reportportal.base.ws.converter.converters.OrganizationUserConverter.MEMBERSHIP_TO_ORG_USER_PROJECT;
import static java.util.function.Predicate.isEqual;

import com.epam.reportportal.api.model.OrgRole;
import com.epam.reportportal.api.model.OrgUserAssignment;
import com.epam.reportportal.api.model.OrgUserProjectPage;
import com.epam.reportportal.api.model.OrgUserUpdateRequest;
import com.epam.reportportal.api.model.OrganizationUsersPage;
import com.epam.reportportal.api.model.ProjectRole;
import com.epam.reportportal.api.model.UserAssignmentResponse;
import com.epam.reportportal.api.model.UserProjectInfo;
import com.epam.reportportal.base.core.events.domain.AssignUserEvent;
import com.epam.reportportal.base.core.events.domain.ChangeRoleEvent;
import com.epam.reportportal.base.core.organization.OrganizationUserService;
import com.epam.reportportal.base.core.organization.OrganizationUsersHandler;
import com.epam.reportportal.base.core.project.ProjectUserService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Queryable;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectUserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationRepositoryCustom;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationUserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationUsersRepositoryCustom;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.OrganizationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.Organization;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationUserAccount;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.OrganizationUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.ProjectUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.OrganizationUserValidator;
import com.epam.reportportal.base.util.SecurityContextUtils;
import com.epam.reportportal.base.ws.converter.converters.UserConverter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


@Service
@Slf4j
@RequiredArgsConstructor
public class OrganizationUsersHandlerImpl implements OrganizationUsersHandler {

  private final OrganizationUsersRepositoryCustom organizationUsersRepositoryCustom;
  private final ProjectRepository projectRepository;
  private final UserRepository userRepository;
  private final ProjectUserRepository projectUserRepository;
  private final ProjectUserService projectUserService;
  private final OrganizationUserRepository organizationUserRepository;
  private final OrganizationRepositoryCustom organizationRepositoryCustom;
  private final OrganizationUserService organizationUserService;
  private final ApplicationEventPublisher eventPublisher;


  @Override
  @Transactional(readOnly = true)
  public OrganizationUsersPage getOrganizationUsers(Queryable filter, Pageable pageable) {
    Page<OrganizationUserAccount> organizationUserAccounts =
        organizationUsersRepositoryCustom.findByFilter(filter, pageable);

    List<com.epam.reportportal.api.model.OrganizationUser> items =
        organizationUserAccounts.getContent()
            .stream()
            .map(orgUserAccount -> ORG_USER_ACCOUNT_TO_ORG_USER.apply(orgUserAccount))
            .toList();

    OrganizationUsersPage organizationUsersPage =
        new OrganizationUsersPage()
            .items(items);

    return responseWithPageParameters(organizationUsersPage, pageable,
        organizationUserAccounts.getTotalElements());
  }

  @Override
  @Transactional
  public UserAssignmentResponse assignUser(Long orgId, OrgUserAssignment request) {
    var principal = SecurityContextUtils.getPrincipal();

    User assignedUser = userRepository.findById(request.getId())
        .orElseThrow(() -> new ReportPortalException(USER_NOT_FOUND, request.getId()));
    var organization = organizationRepositoryCustom.findById(orgId)
        .orElseThrow(() -> new ReportPortalException(ORGANIZATION_NOT_FOUND, orgId));
    validateUserType(organization, assignedUser);

    var orgUserExists = organizationUserRepository.findByUserIdAndOrganization_Id(
        assignedUser.getId(), orgId).isPresent();
    expect(orgUserExists, equalTo(false)).verify(USER_ALREADY_ASSIGNED,
        request.getId(),
        formattedSupplier("organization '{}'", orgId)
    );

    saveOrganizationUser(organization, assignedUser, request.getOrgRole().getValue());

    publishAssignUserEvent(principal, assignedUser, orgId, null);

    var projects = getDeduplicatedProjectList(request);

    // validate projects
    projects.forEach(project -> {
      var projectEntity = requireProjectInOrganization(project.getId(), orgId);

      var projectUser = projectUserRepository
          .findProjectUserByUserIdAndProjectId(request.getId(), project.getId());
      expect(projectUser.isPresent(), isEqual(false))
          .verify(ErrorType.PROJECT_ALREADY_EXISTS, projectEntity.getKey());

      projectUserRepository.save(new ProjectUser()
          .withProject(projectEntity)
          .withProjectRole(com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole
              .valueOf(project.getProjectRole().toString()))
          .withUser(assignedUser));

      publishAssignUserEvent(principal, assignedUser, orgId, projectEntity.getId());
    });

    return new UserAssignmentResponse()
        .message("User %s has been successfully assigned".formatted(assignedUser.getLogin()));
  }

  @Override
  @Transactional
  public void unassignUser(Long orgId, Long unassignUserId) {
    var principal = getPrincipal();

    OrganizationUser organizationUser = organizationUserRepository.findByUserIdAndOrganization_Id(unassignUserId, orgId)
        .orElseThrow(() -> new ReportPortalException(NOT_FOUND, "User %s assignment".formatted(unassignUserId)));

    validateUserRoles(principal, organizationUser);
    validateUserType(organizationUser.getOrganization(), organizationUser.getUser());
    validatePersonalOrganization(organizationUser.getOrganization(), organizationUser.getUser());

    organizationUserService.removeOrganizationUserEntry(organizationUser, principal);
  }

  @Override
  @Transactional
  public OrgUserProjectPage findUserProjectsInOrganization(Long userId, Long organizationId,
      Pageable pageable) {
    OrgUserProjectPage orgUserProjectPage = new OrgUserProjectPage();

    Page<MembershipDetails> userProjectsInOrganization = projectUserRepository
        .findUserProjectsInOrganization(userId, organizationId, pageable);
    orgUserProjectPage.items(
        userProjectsInOrganization.getContent().stream().map(MEMBERSHIP_TO_ORG_USER_PROJECT)
            .collect(
                Collectors.toList()));

    return responseWithPageParameters(orgUserProjectPage, pageable,
        userProjectsInOrganization.getTotalElements());
  }

  private void validatePersonalOrganization(Organization organization, User userToUnassign) {
    if (organization.getOrganizationType().equals(OrganizationType.PERSONAL)
        && isPersonalOrganization(organization, userToUnassign)) {
      throw new ReportPortalException(ErrorType.ACCESS_DENIED,
          "User %s cannot be unassigned from personal organization".formatted(userToUnassign.getId()));
    }
  }

  private boolean isPersonalOrganization(Organization organization, User userToUnassign) {
    return organization.getOwnerId().equals(userToUnassign.getId());
  }

  public void saveOrganizationUser(Organization organization, User assignedUser, String role) {
    var organizationUser = new OrganizationUser();
    organizationUser.setOrganization(organization);
    organizationUser.setUser(assignedUser);
    organizationUser.setOrganizationRole(OrganizationRole.valueOf(role));
    organizationUserRepository.save(organizationUser);
  }

  private List<UserProjectInfo> getDeduplicatedProjectList(OrgUserAssignment request) {
    Map<Long, com.epam.reportportal.api.model.ProjectRole> projectRoleMap = new ConcurrentHashMap<>();
    request.getProjects().stream()
        .map(project -> {
          if (request.getOrgRole() != null && request.getOrgRole().equals(MANAGER)) {
            return project.projectRole(ProjectRole.EDITOR);
          }
          return project;
        })
        .forEach(project -> {
          if (projectRoleMap.get(project.getId()) == null) {
            projectRoleMap.put(project.getId(), project.getProjectRole());
          } else {
            if (project.getProjectRole().equals(ProjectRole.EDITOR)) {
              projectRoleMap.replace(project.getId(), ProjectRole.EDITOR);
            }
          }
        });
    return projectRoleMap.entrySet().stream()
        .map(entry -> new UserProjectInfo()
            .id(entry.getKey())
            .projectRole(entry.getValue()))
        .toList();
  }

  @Override
  @Transactional
  public void updateOrganizationUserDetails(Long orgId, Long userId,
      OrgUserUpdateRequest orgUserUpdateRequest) {

    Organization organization = organizationRepositoryCustom.findById(orgId)
        .orElseThrow(() -> new ReportPortalException(ORGANIZATION_NOT_FOUND, orgId));
    User user = userRepository.findById(userId)
        .orElseThrow(() -> new ReportPortalException(USER_NOT_FOUND, userId));
    Optional<OrganizationUser> userOrganization = organizationUserRepository.findByUserIdAndOrganization_Id(
        userId, orgId);

    if (userOrganization.isEmpty()) {
      // only a user being added is checked; an existing member (e.g. a legacy UPSA user of an EXTERNAL
      // organization) must stay editable, as with PATCH
      validateUserType(organization, user);
    }

    assignToOrganization(orgUserUpdateRequest, userOrganization, organization, user);

    List<UserProjectInfo> projects = orgUserUpdateRequest.getProjects();
    List<Long> projectsId = projects.stream().map(UserProjectInfo::getId).toList();

    assignToProjects(orgId, projects, user, orgUserUpdateRequest.getOrgRole().equals(MANAGER));

    unassignUserProject(orgId, userId, projectsId);
  }

  private void unassignUserProject(Long orgId, Long userId, List<Long> projectsId) {
    Set<Long> currentUserProjectIds = projectUserRepository.findUserProjectIdsInOrganization(
        userId, orgId);

    List<Long> projectIdsToUnassign = currentUserProjectIds.stream()
        .filter(projectId -> !projectsId.contains(projectId))
        .toList();

    projectUserService.deleteByUserIdAndProjectIds(orgId, userId, projectIdsToUnassign);
  }

  private void assignToProjects(Long orgId, List<UserProjectInfo> projects, User user, boolean isManager) {
    projects.forEach(project -> requireProjectInOrganization(project.getId(), orgId));

    for (UserProjectInfo userProjectInfo : projects) {
      Optional<ProjectUser> projectUserOptional = projectUserRepository.findProjectUserByUserIdAndProjectId(
          user.getId(), userProjectInfo.getId());
      Project project = requireProjectInOrganization(userProjectInfo.getId(), orgId);

      ProjectUser projectUser = projectUserOptional.orElse(new ProjectUser());
      var oldRole = projectUser.getProjectRole();

      projectUser.setUser(user);
      projectUser.setProject(project);
      if (userProjectInfo.getProjectRole() == null) {
        userProjectInfo.setProjectRole(ProjectRole.VIEWER);
      }
      if (isManager) {
        userProjectInfo.setProjectRole(ProjectRole.EDITOR);
      }
      var newRole = com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole.valueOf(
          userProjectInfo.getProjectRole().getValue());
      projectUser.setProjectRole(newRole);
      projectUserRepository.save(projectUser);

      if (projectUserOptional.isEmpty()) {
        publishAssignUserEvent(getPrincipal(), user, orgId, project.getId());
      } else if (oldRole != newRole) {
        var principal = getPrincipal();
        eventPublisher.publishEvent(new ChangeRoleEvent(
            UserConverter.TO_ACTIVITY_RESOURCE.apply(user, project.getId()),
            oldRole.getRoleName(), newRole.getRoleName(),
            principal.getUserId(), principal.getUsername(), orgId
        ));
      }
    }
  }

  private void assignToOrganization(OrgUserUpdateRequest orgUserUpdateRequest,
      Optional<OrganizationUser> userOrganization, Organization organization, User assignedUser) {
    validateManagerChangingRole(orgUserUpdateRequest.getOrgRole(), assignedUser, userOrganization);

    OrganizationUser organizationUser = userOrganization.orElse(new OrganizationUser());
    if (organizationUser.getOrganization() == null) {
      organizationUser.setOrganization(organization);
    }
    organizationUser.setUser(assignedUser);
    organizationUser.setOrganizationRole(OrganizationRole.valueOf(
        orgUserUpdateRequest.getOrgRole().getValue()));
    organizationUserRepository.save(organizationUser);

    if (userOrganization.isEmpty()) {
      publishAssignUserEvent(getPrincipal(), assignedUser, organization.getId(), null);
    }
  }

  /**
   * Publishes an assignment event for a project, or for the organization itself if {@code projectId} is null.
   */
  private void publishAssignUserEvent(ReportPortalUser principal, User user, Long orgId, Long projectId) {
    eventPublisher.publishEvent(new AssignUserEvent(
        UserConverter.TO_ACTIVITY_RESOURCE.apply(user, projectId),
        principal.getUserId(), principal.getUsername(), orgId
    ));
  }

  private Project requireProjectInOrganization(Long projectId, Long orgId) {
    var projectEntity = projectRepository.findById(projectId)
        .orElseThrow(() -> new ReportPortalException(NOT_FOUND, "Project " + projectId));
    expect(projectEntity.getOrganizationId(), equalTo(orgId)).verify(BAD_REQUEST_ERROR,
        formattedSupplier("Project '{}' does not belong to organization {}", projectId, orgId)
    );
    return projectEntity;
  }

  private void validateManagerChangingRole(OrgRole newOrgRole, User assignedUser,
      Optional<OrganizationUser> userOrganization) {
    OrganizationUserValidator.validateManagerChangingRole(SecurityContextUtils.getPrincipal(), assignedUser.getId(),
        userOrganization.map(OrganizationUser::getOrganizationRole).orElse(null),
        OrganizationRole.valueOf(newOrgRole.getValue()));
  }
}
