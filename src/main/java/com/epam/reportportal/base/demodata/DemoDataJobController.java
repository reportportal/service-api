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

package com.epam.reportportal.base.demodata;

import static org.springframework.http.HttpStatus.OK;

import com.epam.reportportal.base.demodata.world.DemoJobStatus;
import com.epam.reportportal.base.demodata.world.DemoWorldJobs;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.organization.OrganizationUserRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.ProjectExtractor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Status of demo world jobs. A job is visible to an administrator and to users who may edit its project, a world job
 * to the managers of its organization; to anybody else it does not exist.
 */
@RestController
@RequestMapping("/v1/demo/jobs")
@PreAuthorize("isAuthenticated()")
@Tag(name = "Demo Data", description = "Demo data API collection")
@RequiredArgsConstructor
class DemoDataJobController {

  private final DemoWorldJobs jobs;
  private final ProjectExtractor projectExtractor;
  private final OrganizationUserRepository organizationUsers;

  @GetMapping("/{id}")
  @ResponseStatus(OK)
  @Operation(summary = "Get the status of a demo data job",
      description = "State, current step, launch progress and, at the end, the counts of what the job wrote or "
          + "removed again.")
  public DemoJobStatus get(@PathVariable UUID id, @AuthenticationPrincipal ReportPortalUser user) {
    DemoJobStatus status = jobs.get(id).orElseThrow(() -> notFound(id));
    if (!UserRole.ADMINISTRATOR.equals(user.getUserRole()) && !(status.projectKey() == null
        ? managesOrganizationOf(user, id) : mayEdit(user, status.projectKey()))) {
      throw notFound(id);
    }
    return status;
  }

  private boolean managesOrganizationOf(ReportPortalUser user, UUID id) {
    return jobs.organizationOf(id)
        .flatMap(orgId -> organizationUsers.findByUserIdAndOrganization_Id(user.getUserId(), orgId))
        .filter(member -> member.getOrganizationRole() == OrganizationRole.MANAGER).isPresent();
  }

  private boolean mayEdit(ReportPortalUser user, String projectKey) {
    try {
      MembershipDetails membership = projectExtractor.extractMembershipDetails(user, projectKey);
      return membership.getOrgRole() == OrganizationRole.MANAGER || membership.getProjectRole() == ProjectRole.EDITOR;
    } catch (ReportPortalException e) {
      return false;
    }
  }

  private static ReportPortalException notFound(UUID id) {
    return new ReportPortalException(ErrorType.NOT_FOUND, "Demo data job " + id);
  }
}
