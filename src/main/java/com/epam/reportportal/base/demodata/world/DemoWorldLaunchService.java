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

import com.epam.reportportal.base.core.launch.DeleteLaunchHandler;
import com.epam.reportportal.base.demodata.world.DemoWorldLaunchWriter.WrittenLaunch;
import com.epam.reportportal.base.demodata.world.DemoWorldSettingsWriter.AppliedSettings;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoTicket;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Writes the launches of a demo pack into a project, in file order (launch numbers follow it). Per launch:
 * <ol>
 *   <li>the launch, its items and logs ({@link DemoWorldLaunchWriter}, one transaction); failed items are left To
 *   Investigate;</li>
 *   <li>pattern analysis of the To Investigate items, when the project has it on, called explicitly since no
 *   {@code LaunchFinishedEvent} is published ({@link DemoWorldAnalysis});</li>
 *   <li>the defect decisions, once ({@link DemoWorldDecisionWriter}, a second transaction);</li>
 *   <li>indexing of the launch logs for the analyzer, when an analyzer is deployed. Auto-analysis itself never runs on
 *   a demo launch.</li>
 * </ol>
 *
 * <p>A pack is written once per project: when a launch with one of the pack's marker uuids already exists in the
 * project, nothing is written and the call fails with {@link ErrorType#RESOURCE_ALREADY_EXISTS} (409) until the demo
 * data is deleted. When a launch fails, the launches this call already wrote are deleted again (and the cleanup is
 * logged), so the user can retry.
 */
@Service
@RequiredArgsConstructor
public class DemoWorldLaunchService {

  private static final Logger LOGGER = LoggerFactory.getLogger(DemoWorldLaunchService.class);

  private final DemoWorldReader reader;
  private final DemoWorldLaunchWriter writer;
  private final DemoWorldDecisionWriter decisionWriter;
  private final LaunchRepository launchRepository;
  private final DeleteLaunchHandler deleteLaunchHandler;
  private final DemoWorldAnalysis analysis;

  /**
   * @param pack       the pack
   * @param clock      T0 of this generation
   * @param caseIds    case key to the text that replaces its {@code ${case:KEY}} placeholder
   * @param settings   the pack settings as applied to the project ({@link DemoWorldSettingsWriter})
   * @param user       the owner of the launches
   * @param membership the target project
   * @return ids of the written launches, in file order
   * @throws ReportPortalException 409 when a launch of the pack already exists in the project; any failure of a
   *                               launch is rethrown after the launches written by this call are deleted
   */
  public List<Long> writeLaunches(DemoPack pack, DemoClock clock, UnaryOperator<String> caseIds,
      AppliedSettings settings, ReportPortalUser user, MembershipDetails membership) {
    return writeLaunches(pack, clock, caseIds, settings, user, membership, DemoProgress.NONE);
  }

  /**
   * As {@link #writeLaunches(DemoPack, DemoClock, UnaryOperator, AppliedSettings, ReportPortalUser,
   * MembershipDetails)}, reporting each written launch.
   *
   * @param pack       the pack
   * @param clock      T0 of this generation
   * @param caseIds    case key to the text that replaces its {@code ${case:KEY}} placeholder
   * @param settings   the pack settings as applied to the project
   * @param user       the owner of the launches
   * @param membership the target project
   * @param progress   told after each launch
   * @return ids of the written launches, in file order
   */
  public List<Long> writeLaunches(DemoPack pack, DemoClock clock, UnaryOperator<String> caseIds,
      AppliedSettings settings, ReportPortalUser user, MembershipDetails membership, DemoProgress progress) {
    checkNotWritten(pack, membership);
    Map<String, DemoTicket> tickets = reader.tickets().stream()
        .collect(Collectors.toMap(DemoTicket::key, Function.identity()));
    List<Long> ids = new ArrayList<>();
    try {
      PackRun run = new PackRun(clock, caseIds, settings, tickets, user, membership);
      int total = pack.launchFiles().size();
      reader.launches(pack).forEach(file -> {
        writeLaunch(file, run, ids);
        progress.launch(ids.size(), total);
      });
    } catch (RuntimeException e) {
      compensate(pack, ids, user, membership, e);
      throw e;
    }
    return ids;
  }

  /**
   * Writes one launch file: launch, analysis, decisions, index. The launch id is added to {@code ids} as soon as the
   * launch is committed, so that a later failure can remove it.
   */
  void writeLaunch(DemoLaunchFile file, PackRun run, List<Long> ids) {
    WrittenLaunch written = writer.write(file, run.clock(), run.caseIds(), run.user(), run.membership());
    ids.add(written.id());
    if (run.settings().patternAnalysis()) {
      analysis.analysePatterns(written.id());
    }
    decisionWriter.write(file, written, run.settings(), run.tickets(), run.caseIds(), run.user(), run.membership());
    analysis.indexLogs(written.id(), run.membership().getProjectId());
  }

  /**
   * What every launch of one pack write shares.
   *
   * @param clock      T0 of this generation
   * @param caseIds    case key to the text that replaces its {@code ${case:KEY}} placeholder
   * @param settings   the pack settings as applied to the project
   * @param tickets    ticket key to the ticket of the registry
   * @param user       the owner of the launches
   * @param membership the target project
   */
  record PackRun(DemoClock clock, UnaryOperator<String> caseIds, AppliedSettings settings,
                 Map<String, DemoTicket> tickets, ReportPortalUser user, MembershipDetails membership) {

  }

  /**
   * @param pack       the pack
   * @param membership the target project
   * @throws ReportPortalException 409 when a launch of the pack already exists in the project
   */
  void checkNotWritten(DemoPack pack, MembershipDetails membership) {
    reader.launches(pack).map(file -> DemoWorldLaunchWriter.launchUuid(file, membership))
        .filter(uuid -> launchRepository.findByUuid(uuid).isPresent())
        .findFirst()
        .ifPresent(uuid -> {
          throw new ReportPortalException(ErrorType.RESOURCE_ALREADY_EXISTS,
              "demo launch " + uuid + " in project " + membership.getProjectKey());
        });
  }

  /**
   * Removes the launches this call wrote before it failed, so that the 409 rule does not block a retry. A launch that
   * failed inside its own transaction was rolled back with it. A cleanup failure is logged and does not hide the
   * original one.
   */
  private void compensate(DemoPack pack, List<Long> written, ReportPortalUser user, MembershipDetails membership,
      RuntimeException cause) {
    LOGGER.warn("Demo pack '{}' failed in project '{}' after {} launch(es): {}; removing them", pack.name(),
        membership.getProjectKey(), written.size(), cause.getMessage());
    for (Long id : written) {
      try {
        deleteLaunchHandler.deleteLaunch(id, membership, user);
        LOGGER.info("Removed demo launch {} of the failed pack '{}'", id, pack.name());
      } catch (RuntimeException e) {
        LOGGER.error("Unable to remove demo launch {} of the failed pack '{}'", id, pack.name(), e);
        cause.addSuppressed(e);
      }
    }
  }
}
