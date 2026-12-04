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

package com.epam.reportportal.base.core.user.impl;

import static com.epam.reportportal.api.model.InvitationStatus.ACTIVATED;
import static com.epam.reportportal.base.core.user.impl.CreateUserHandlerImpl.INTERNAL_BID_TYPE;
import static com.epam.reportportal.base.infrastructure.persistence.commons.Predicates.equalTo;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers.formattedSupplier;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.BAD_REQUEST_ERROR;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.INCORRECT_REQUEST;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;
import static com.epam.reportportal.base.util.ControllerUtils.safeParseLong;
import static com.epam.reportportal.base.util.SecurityContextUtils.getPrincipal;
import static com.epam.reportportal.base.util.email.EmailRulesValidator.NORMALIZE_EMAIL;
import static com.epam.reportportal.base.ws.converter.builders.UserBuilder.USER_LAST_LOGIN;
import static com.epam.reportportal.base.ws.converter.converters.UserConverter.TO_ACTIVITY_RESOURCE;
import static java.util.Optional.ofNullable;
import static java.util.function.Predicate.isEqual;

import com.epam.reportportal.api.model.Invitation;
import com.epam.reportportal.api.model.InvitationActivation;
import com.epam.reportportal.api.model.InvitationRequest;
import com.epam.reportportal.api.model.UserProjectInfo;
import com.epam.reportportal.base.auth.authenticator.UserAuthenticator;
import com.epam.reportportal.base.core.events.domain.AssignUserEvent;
import com.epam.reportportal.base.core.events.domain.UserCreatedEvent;
import com.epam.reportportal.base.core.launch.util.LinkGenerator;
import com.epam.reportportal.base.core.organization.OrganizationUserService;
import com.epam.reportportal.base.core.user.PasswordPolicyService;
import com.epam.reportportal.base.core.user.UserInvitationService;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectUserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserCreationBidRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationRepositoryCustom;
import com.epam.reportportal.base.infrastructure.persistence.entity.Metadata;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.OrganizationUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.ProjectUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserCreationBid;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserType;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.ws.converter.converters.InvitationConverter;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Implementation of {@link UserInvitationHandler}.
 *
 * @author <a href="mailto:Siarhei_Hrabko@epam.com">Siarhei Hrabko</a>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserInvitationHandler {

  private final HttpServletRequest httpServletRequest;
  private final UserCreationBidRepository userCreationBidRepository;
  private final UserRepository userRepository;
  private final ApplicationEventPublisher eventPublisher;
  private final UserAuthenticator userAuthenticator;
  private final ProjectUserRepository projectUserRepository;
  private final OrganizationUserService organizationUserService;
  private final OrganizationRepositoryCustom organizationRepositoryCustom;
  private final ProjectRepository projectRepository;
  private final PasswordEncoder passwordEncoder;
  private final UserInvitationService userInvitationService;
  private final LinkGenerator linkGenerator;
  private final PasswordPolicyService passwordPolicyService;

  /**
   * Sends invitation for external user or assigns existing user on organizations and projects.
   *
   * @param invitationRq Invitation request
   * @return Operation result
   */
  public Invitation createUserInvitation(InvitationRequest invitationRq) {
    log.debug("User '{}' is trying to create invitation for user '{}'",
        getPrincipal().getUsername(),
        invitationRq.getEmail());
    mergeDuplicatedProjects(invitationRq);
    var userOptional = userRepository.findByEmail(NORMALIZE_EMAIL.apply(invitationRq.getEmail()));
    if (userOptional.isPresent()) {
      return userOptional
          .map(user -> userInvitationService.assignUser(invitationRq, user))
          .get();
    } else {
      return userInvitationService.sendInvitation(invitationRq);
    }
  }

  /**
   * Collapses repeated projects within each organization into a single entry with the highest
   * requested project role.
   */
  private void mergeDuplicatedProjects(InvitationRequest invitationRq) {
    invitationRq.getOrganizations().forEach(org -> {
      var merged = new LinkedHashMap<Long, UserProjectInfo>();
      org.getProjects().forEach(project -> merged.merge(project.getId(), project,
          (existing, candidate) -> hasHigherRole(candidate, existing) ? candidate : existing));
      org.setProjects(new ArrayList<>(merged.values()));
    });
  }

  private boolean hasHigherRole(UserProjectInfo candidate, UserProjectInfo existing) {
    return ProjectRole.valueOf(candidate.getProjectRole().getValue())
        .higherThan(ProjectRole.valueOf(existing.getProjectRole().getValue()));
  }

  /**
   * Retrieve an invitation by its ID.
   *
   * @param invitationId the ID of the invitation to retrieve
   * @return the invitation corresponding to the given ID
   */
  public Invitation getInvitation(String invitationId) {
    var bid = userCreationBidRepository.findById(invitationId)
        .orElseThrow(() -> new ReportPortalException(ErrorType.NOT_FOUND, "User invitation id"));

    var invitation = InvitationConverter.TO_INVITATION.apply(bid);
    invitation.setLink(linkGenerator.generateInvitationUrl(httpServletRequest, bid.getUuid()));
    return invitation;
  }

  /**
   * Activate user invitation.
   *
   * @param invitationActivation Invitation activation request
   * @param invitationId         Invitation ID
   * @return Operation result
   */
  public Invitation activate(InvitationActivation invitationActivation, String invitationId) {
    UserCreationBid bid = userCreationBidRepository
        .findByUuidAndType(invitationId, INTERNAL_BID_TYPE)
        .orElseThrow(() -> new ReportPortalException(INCORRECT_REQUEST,
            "Impossible to register user. UUID expired or already registered."));

    passwordPolicyService.validate(invitationActivation.getPassword());
    validateNoDuplicates(bid.getMetadata());

    var createdUser = saveUser(invitationActivation, bid);
    publishUserCreatedEvent(createdUser);

    assignOrganizationsAndProjects(createdUser, bid.getMetadata(), bid.getInvitingUser());
    userCreationBidRepository.deleteByUuid(bid.getUuid());
    userAuthenticator.authenticate(createdUser);

    return new Invitation()
        .id(UUID.fromString(invitationId))
        .userId(createdUser.getId())
        .fullName(createdUser.getFullName())
        .email(bid.getEmail())
        .status(ACTIVATED);
  }

  private List<Map<String, Object>> getOrganizations(Metadata metadata) {
    return metadata.getMetadata().entrySet()
        .stream()
        .filter(entry -> "organizations".equals(entry.getKey()))
        .map(Map.Entry::getValue)
        .flatMap(a -> ((List<Map<String, Object>>) a).stream())
        .toList();
  }

  private void validateNoDuplicates(Metadata metadata) {
    var orgIds = new HashSet<String>();
    getOrganizations(metadata).forEach(org -> {
      var orgId = String.valueOf(org.get("id"));
      expect(orgIds.add(orgId), isEqual(true)).verify(BAD_REQUEST_ERROR,
          formattedSupplier("Organization '{}' is specified more than once", orgId));

      var projectIds = new HashSet<String>();
      ofNullable((List<Map<String, Object>>) org.get("projects")).orElse(List.of())
          .forEach(project -> {
            var projectId = String.valueOf(project.get("id"));
            expect(projectIds.add(projectId), isEqual(true)).verify(BAD_REQUEST_ERROR,
                formattedSupplier("Project '{}' is specified more than once in organization '{}'",
                    projectId, orgId));
          });
    });
  }

  private void assignOrganizationsAndProjects(User createdUser, Metadata metadata,
      User invitingUser) {
    getOrganizations(metadata).forEach(org -> {
      try {
        Long orgId = safeParseLong(org.get("id").toString());
        var organization = organizationRepositoryCustom.findById(orgId)
            .orElseThrow(
                () -> new ReportPortalException(ErrorType.ORGANIZATION_NOT_FOUND, org.get("id")));
        var orgUser =
            organizationUserService.saveOrganizationUser(organization, createdUser,
                org.get("role").toString());
        publishAssignUserToOrganizationEvent(createdUser, invitingUser, orgId);

        assignProjects(createdUser, org, orgUser, invitingUser);
      } catch (Exception e) {
        log.warn("Failed to assign organization {}. {}", org.get("id").toString(), e.getMessage());
      }
    });
  }

  private void assignProjects(User createdUser, Map<String, Object> orgFields,
      OrganizationUser orgUser, User invitingUser) {
    if (orgFields.get("projects") != null) {
      ((List<Map<String, Object>>) orgFields.get("projects"))
          .forEach(project -> {
            Long projectId = safeParseLong(project.get("id").toString());

            var projectEntity = projectRepository.findById(projectId)
                .orElseThrow(() -> new ReportPortalException(NOT_FOUND, "Project " + projectId));
            expect(projectEntity.getOrganizationId(), equalTo(orgUser.getOrganization().getId()))
                .verify(BAD_REQUEST_ERROR,
                    formattedSupplier("Project '{}' does not belong to organization {}",
                        projectId,
                        orgUser.getOrganization().getName())
                );

            var projectUser = projectUserRepository
                .findProjectUserByUserIdAndProjectId(createdUser.getId(), projectId);
            expect(projectUser.isPresent(), isEqual(false))
                .verify(ErrorType.PROJECT_ALREADY_EXISTS, projectEntity.getKey());

            projectUserRepository.save(new ProjectUser()
                .withProject(projectEntity)
                .withProjectRole(calculateProjectRole(orgUser.getOrganizationRole(),
                    project.get("role").toString()))
                .withUser(createdUser));

            publishAssignUserToProjectEvent(createdUser, invitingUser, projectEntity);
          });
    }
  }

  private ProjectRole calculateProjectRole(OrganizationRole orgRole, String projectRole) {
    return orgRole.equals(OrganizationRole.MANAGER)
        ? ProjectRole.EDITOR
        : ProjectRole.valueOf(projectRole);
  }

  private User saveUser(InvitationActivation activationRq, UserCreationBid bid) {
    var email = NORMALIZE_EMAIL.apply(bid.getEmail());

    return userRepository.findByEmail(email)
        .orElseGet(() -> {
          var user = new User();
          user.setLogin(email);
          user.setEmail(email);
          user.setUuid(UUID.randomUUID());
          user.setFullName(activationRq.getFullName());
          user.setActive(Boolean.TRUE);
          user.setRole(UserRole.USER);
          user.setUserType(UserType.valueOf("INTERNAL"));
          user.setExpired(false);
          Map<String, Object> meta = new HashMap<>();
          meta.put(USER_LAST_LOGIN, Instant.now().toEpochMilli());
          user.setMetadata(new Metadata(meta));
          ofNullable(activationRq.getPassword())
              .ifPresent(password -> user.setPassword(passwordEncoder.encode(password)));
          return userRepository.save(user);
        });
  }

  private void publishUserCreatedEvent(User createdUser) {
    var userCreatedEvent = new UserCreatedEvent(
        TO_ACTIVITY_RESOURCE.apply(createdUser, null)
    );
    eventPublisher.publishEvent(userCreatedEvent);
  }

  private void publishAssignUserToOrganizationEvent(User assignedUser, User invitingUser,
      Long organizationId) {
    var event = new AssignUserEvent(
        TO_ACTIVITY_RESOURCE.apply(assignedUser, null),
        invitingUser.getId(),
        invitingUser.getLogin(),
        organizationId
    );
    eventPublisher.publishEvent(event);
  }

  private void publishAssignUserToProjectEvent(User assignedUser, User invitingUser,
      Project project) {
    var userActivityResource = TO_ACTIVITY_RESOURCE.apply(assignedUser, project.getId());
    var event = new AssignUserEvent(
        userActivityResource,
        invitingUser.getId(),
        invitingUser.getLogin(),
        project.getOrganizationId()
    );
    eventPublisher.publishEvent(event);
  }
}
