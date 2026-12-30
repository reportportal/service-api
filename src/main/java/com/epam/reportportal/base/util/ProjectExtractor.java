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

package com.epam.reportportal.base.util;

import static com.epam.reportportal.base.infrastructure.persistence.commons.EntityUtils.normalizeId;
import static com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole.ADMINISTRATOR;

import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.GroupMembershipRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectUserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.ArrayList;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Service for extracting project details for a specified user by project name. This service provides methods to extract
 * project details for users, including special handling for administrators.
 *
 * @author Pavel Bortnik
 */
@Service
public class ProjectExtractor {

  private static final String MEMBERSHIP_ATTRIBUTE_PREFIX = ProjectExtractor.class.getName() + ".membership.";

  private final ProjectUserRepository projectUserRepository;
  private final GroupMembershipRepository groupMembershipRepository;

  /**
   * Constructor for ProjectExtractor.
   *
   * @param projectUserRepository     ProjectUserRepository
   * @param groupMembershipRepository GroupMembershipRepository
   */
  @Autowired
  public ProjectExtractor(
      ProjectUserRepository projectUserRepository,
      GroupMembershipRepository groupMembershipRepository
  ) {
    this.projectUserRepository = projectUserRepository;
    this.groupMembershipRepository = groupMembershipRepository;
  }

  /**
   * Extracts project details for specified user by specified project name.
   *
   * @param user       User
   * @param projectKey Project name
   * @return Project Details
   */
  public MembershipDetails extractMembershipDetails(ReportPortalUser user,
      String projectKey) {

    final String normalizedProjectKey = normalizeId(projectKey);
    if (user.getUserRole().equals(ADMINISTRATOR)) {
      return extractProjectDetailsAdmin(projectKey);
    }
    return findMembershipDetails(user, normalizedProjectKey)
        .orElseThrow(() -> new ReportPortalException(ErrorType.ACCESS_DENIED,
            "Please check the list of your available projects."
        ));
  }

  /**
   * Find project details for specified user by specified project name.
   *
   * @param user       User
   * @param projectKey Project unique key
   * @return {@link Optional} with Project Details found in ProjectUserRepository or GroupRepository
   */
  public Optional<MembershipDetails> findMembershipDetails(ReportPortalUser user,
      String projectKey) {
    return findMembershipDetails(user.getUserId(), projectKey);
  }

  /**
   * Find project details for specified user ID by specified project name.
   *
   * <p>A found membership is kept in the current HTTP request, so the permission check and the controller of one request
   * share one database read. Every request reads it again, so an unassignment or a role change is visible to the next
   * request. Without a bound request (message consumers, jobs) nothing is kept: a consumer thread serves many users. A
   * missing membership is not kept either.
   *
   * @param userId     User ID
   * @param projectKey Project unique key
   * @return {@link Optional} with Project Details found in ProjectUserRepository or GroupRepository, a new instance on
   * each call
   */
  public Optional<MembershipDetails> findMembershipDetails(Long userId, String projectKey) {
    RequestAttributes request = RequestContextHolder.getRequestAttributes();
    if (request == null) {
      return loadMembershipDetails(userId, projectKey);
    }
    // the user id has only digits, so the first dot after the prefix always separates it from the key
    String attribute = MEMBERSHIP_ATTRIBUTE_PREFIX + userId + "." + projectKey;
    if (request.getAttribute(attribute, RequestAttributes.SCOPE_REQUEST) instanceof MembershipDetails known) {
      return Optional.of(copyOf(known));
    }
    Optional<MembershipDetails> loaded = loadMembershipDetails(userId, projectKey);
    loaded.ifPresent(details ->
        request.setAttribute(attribute, copyOf(details), RequestAttributes.SCOPE_REQUEST));
    return loaded;
  }

  private Optional<MembershipDetails> loadMembershipDetails(Long userId, String projectKey) {
    return projectUserRepository.findDetailsByUserIdAndProjectKey(userId, projectKey)
        .map(details -> {
          // copy: the list returned by the repository is the instance held in the cache
          var projectRoles = new ArrayList<>(groupMembershipRepository.findUserProjectRoles(
              userId,
              details.getProjectId()
          ));

          Optional.ofNullable(details.getProjectRole()).ifPresent(projectRoles::add);

          var highestRole = projectRoles.stream()
              .max(ProjectRole::compareTo)
              .orElse(null);

          details.setProjectRole(highestRole);
          return details;
        });
  }

  private static MembershipDetails copyOf(MembershipDetails source) {
    return new MembershipDetails(source.getOrgId(), source.getOrgName(), source.getOrgSlug(), source.getOrgRole(),
        source.getProjectId(), source.getProjectName(), source.getProjectKey(), source.getProjectSlug(),
        source.getProjectRole());
  }

  /**
   * Extracts project details for specified user by specified project name If user is ADMINISTRATOR - he is added as a
   * PROJECT_MANAGER to the project.
   *
   * @param projectKey Project unique key
   * @return Project Details
   */
  public MembershipDetails extractProjectDetailsAdmin(String projectKey) {
    return projectUserRepository.findAdminDetailsProjectKey(normalizeId(projectKey))
        .orElseThrow(() -> new ReportPortalException(ErrorType.PROJECT_KEY_NOT_FOUND, projectKey));
  }

}
