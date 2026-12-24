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

import com.epam.reportportal.base.demodata.world.DemoWorldTmsLibraryWriter.TmsLibrary;
import com.epam.reportportal.base.demodata.world.DemoWorldTmsRunWriter.TmsCalendar;
import com.epam.reportportal.base.demodata.world.model.DemoTicket;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Writes the TMS calendar and runs of a pack (FORMAT.md step 6, after the library, the launches and the dashboards):
 * the milestones and plans in one transaction, then each run in its own transaction ({@link DemoWorldTmsRunWriter}).
 */
@Service
@RequiredArgsConstructor
public class DemoWorldTmsService {

  private final DemoWorldReader reader;
  private final DemoWorldTmsRunWriter runWriter;

  /**
   * @param tms        the pack's TMS data
   * @param library    the written library
   * @param clock      T0 of this generation
   * @param user       the user the runs are made by
   * @param membership the target project
   * @return the written calendar and the manual launch id of every run ref
   */
  public TmsRuns write(DemoTms tms, TmsLibrary library, DemoClock clock, ReportPortalUser user,
      MembershipDetails membership) {
    TmsCalendar calendar = runWriter.writePlans(tms, library, clock, membership);
    Map<String, DemoTicket> tickets = reader.tickets().stream()
        .collect(Collectors.toMap(DemoTicket::key, Function.identity()));
    DemoWorldTmsRunWriter.RunContext ctx = new DemoWorldTmsRunWriter.RunContext(tms, library, calendar, tickets, clock,
        user, membership);
    Map<String, Long> runs = new LinkedHashMap<>();
    for (DemoTms.Run run : tms.runs()) {
      runs.put(run.ref(), runWriter.writeRun(run, ctx));
    }
    return new TmsRuns(calendar, Map.copyOf(runs));
  }

  /**
   * The written TMS calendar and runs.
   *
   * @param calendar  milestones and plans
   * @param launchIds run ref to the id of its manual launch
   */
  public record TmsRuns(TmsCalendar calendar, Map<String, Long> launchIds) {

  }
}
