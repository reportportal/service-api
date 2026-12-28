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

package com.epam.reportportal.base.demodata.world;

import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Writes the launches of a demo pack into a project, one launch file and one transaction at a time, in file order
 * (launch numbers follow it).
 *
 * <p>A pack is written once per project: when a launch with one of the pack's marker uuids already exists in the
 * project, nothing is written and the call fails with {@link ErrorType#RESOURCE_ALREADY_EXISTS} (409) until the demo
 * data is deleted.
 */
@Service
@RequiredArgsConstructor
public class DemoWorldLaunchService {

  private final DemoWorldReader reader;
  private final DemoWorldLaunchWriter writer;
  private final LaunchRepository launchRepository;

  /**
   * @param pack       the pack
   * @param clock      T0 of this generation
   * @param caseIds    case key to the text that replaces its {@code ${case:KEY}} placeholder
   * @param user       the owner of the launches
   * @param membership the target project
   * @return ids of the written launches, in file order
   * @throws ReportPortalException 409 when a launch of the pack already exists in the project
   */
  public List<Long> writeLaunches(DemoPack pack, DemoClock clock, UnaryOperator<String> caseIds,
      ReportPortalUser user, MembershipDetails membership) {
    checkNotWritten(pack, membership);
    List<Long> ids = new ArrayList<>();
    reader.launches(pack).forEach(file -> ids.add(writer.write(file, clock, caseIds, user, membership)));
    return ids;
  }

  private void checkNotWritten(DemoPack pack, MembershipDetails membership) {
    reader.launches(pack).map(file -> DemoWorldLaunchWriter.launchUuid(file, membership))
        .filter(uuid -> launchRepository.findByUuid(uuid).isPresent())
        .findFirst()
        .ifPresent(uuid -> {
          throw new ReportPortalException(ErrorType.RESOURCE_ALREADY_EXISTS,
              "demo launch " + uuid + " in project " + membership.getProjectKey());
        });
  }
}
