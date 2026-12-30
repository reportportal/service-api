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

package com.epam.reportportal.base.core.item.impl;

import static com.epam.reportportal.base.infrastructure.persistence.commons.Predicates.equalTo;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers.formattedSupplier;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.FORBIDDEN_OPERATION;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.LAUNCH_NOT_FOUND;

import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchAccessQueries;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import org.springframework.stereotype.Service;

/**
 * Checks project and launch access for the current user.
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
@Service
public class LaunchAccessValidatorImpl implements LaunchAccessValidator {

  private final LaunchAccessQueries launchAccessQueries;

  public LaunchAccessValidatorImpl(LaunchAccessQueries launchAccessQueries) {
    this.launchAccessQueries = launchAccessQueries;
  }

  @Override
  //TODO separate project validation from launch state validation (mode)
  public void validate(Launch launch, MembershipDetails membershipDetails,
      ReportPortalUser user) {
    validate(launch.getId(), launch.getProjectId(), membershipDetails, user);
  }

  @Override
  public void validate(Long launchId, MembershipDetails membershipDetails,
      ReportPortalUser user) {
    Long launchProjectId = launchAccessQueries.findProjectId(launchId)
        .orElseThrow(() -> new ReportPortalException(LAUNCH_NOT_FOUND, launchId));
    validate(launchId, launchProjectId, membershipDetails, user);
  }

  private void validate(Long launchId, Long launchProjectId, MembershipDetails membershipDetails,
      ReportPortalUser user) {
    if (user.getUserRole() != UserRole.ADMINISTRATOR) {
      expect(launchProjectId, equalTo(membershipDetails.getProjectId())).verify(
          FORBIDDEN_OPERATION,
          formattedSupplier(
              "Specified launch with id '{}' not referenced to specified project with id '{}'",
              launchId,
              membershipDetails.getProjectId()
          )
      );
    }
  }

}
