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

import com.epam.reportportal.base.demodata.world.DemoWorldDashboardWriter.WrittenDashboards;
import com.epam.reportportal.base.demodata.world.DemoWorldDeleteService.DeleteResult;
import com.epam.reportportal.base.demodata.world.DemoWorldSettingsWriter.AppliedSettings;
import com.epam.reportportal.base.demodata.world.DemoWorldTmsLibraryWriter.TmsLibrary;
import com.epam.reportportal.base.demodata.world.DemoWorldTmsService.TmsRuns;
import com.epam.reportportal.base.demodata.world.model.DemoCalendar;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.OptionalLong;
import java.util.stream.LongStream;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Generates the start pack of the demo world into a project, the per-project "Generate demo data" button, and deletes
 * it again.
 *
 * <p>Every pre-check runs before the first write: the world is valid ({@link DemoWorldValidator}, checked once per
 * instance), no marker launch of the pack exists in the project (409), and no unmarked filter, dashboard or TMS
 * folder has a pack name (409). The names come from {@link DemoNames}: outside the projects of the demo world every
 * name starts with "Demo ", and a filter, dashboard or top-level folder whose name a user's object has gets a suffix
 * {@code _1}, {@code _2}, so the name check finds no clash there. Then, in the writing order of FORMAT.md:
 * settings, TMS library, launches with their defect decisions, dashboards, TMS plans and runs. Dates are offsets from
 * the moment of the call.
 *
 * <p>When a step fails, what the call wrote is removed through {@link DemoWorldDeleteService} before the error is
 * rethrown. What that cannot undo: project attributes the pack set (pattern analysis stays on), files already queued
 * for deletion, activity events, and a pre-existing sub-type, pattern rule or empty milestone with a pack name and no
 * other use, which the delete cannot tell from the pack's own.
 */
@Service
@RequiredArgsConstructor
public class DemoWorldGenerator {

  /**
   * How many days T0 may move back for runs pinned to a day; a world that needs more is broken.
   */
  private static final int MAX_DAYS_BACK = 366;

  /**
   * The pack the per-project button writes.
   */
  public static final String START_PACK = "start";

  /**
   * The pack of the "Full demo" at project level, Quality Hub's demo data.
   */
  public static final String HERO_PACK = "hero";

  private static final Logger LOGGER = LoggerFactory.getLogger(DemoWorldGenerator.class);

  private final DemoWorldReader reader;
  private final DemoWorldSettingsWriter settingsWriter;
  private final DemoWorldTmsLibraryWriter libraryWriter;
  private final DemoWorldLaunchService launchService;
  private final DemoWorldDashboardWriter dashboardWriter;
  private final DemoWorldTmsService tmsService;
  private final DemoWorldDeleteService deleteService;
  private final DemoNames names;
  private final Clock clock = Clock.systemUTC();
  @PersistenceContext
  private EntityManager entityManager;
  private volatile List<String> problems;

  /**
   * @param createDashboard {@code false} to skip the filters and dashboards
   * @param user            the user the data is made by and owned by
   * @param membership      the target project
   * @return what was written
   * @throws ReportPortalException       409 when the pack is already in the project or a name clashes with an
   *                                     unmarked object
   * @throws GenerationFailedException a step failed; the cause is the original error, the data was rolled back as
   *                                     far as possible
   */
  public Generated generate(boolean createDashboard, ReportPortalUser user, MembershipDetails membership) {
    return generate(createDashboard, user, membership, DemoProgress.NONE);
  }

  /**
   * As {@link #generate(boolean, ReportPortalUser, MembershipDetails)}, reporting the steps.
   *
   * @param createDashboard {@code false} to skip the filters and dashboards
   * @param user            the user the data is made by and owned by
   * @param membership      the target project
   * @param progress        told about each step and each launch
   * @return what was written
   */
  public Generated generate(boolean createDashboard, ReportPortalUser user, MembershipDetails membership,
      DemoProgress progress) {
    if (!names.isWorldProject(membership) && isThere(START_PACK, membership)) {
      throw new ReportPortalException(ErrorType.DEMO_DATA_CONFLICT,
          "Demo data is already in the project. Delete it to generate it again.");
    }
    return generate(START_PACK, createDashboard, user, membership, progress);
  }

  /**
   * Writes one pack of the world into a project.
   *
   * @param packName        the pack, one of {@link DemoWorldReader#packs()}
   * @param createDashboard {@code false} to skip the filters and dashboards
   * @param user            the user the data is made by and owned by
   * @param membership      the target project
   * @param progress        told about each step and each launch
   * @return what was written
   */
  public Generated generate(String packName, boolean createDashboard, ReportPortalUser user,
      MembershipDetails membership, DemoProgress progress) {
    DemoPack pack = names.forWriting(reader.pack(packName), membership);
    checkBeforeWriting(pack, createDashboard, user, membership);
    DemoClock demoClock = clockFor(pack, membership);
    try {
      progress.step("settings");
      AppliedSettings settings = settingsWriter.apply(pack.settings(), user, membership);
      progress.step("library");
      TmsLibrary library = libraryWriter.write(pack.tms(), user, membership);
      progress.step("launches");
      List<Long> launchIds = launchService.writeLaunches(pack, demoClock, library.displayIdOf(), settings, user,
          membership, progress);
      WrittenDashboards dashboards = null;
      if (createDashboard) {
        progress.step("dashboards");
        dashboards = dashboardWriter.write(pack.dashboards(), user, membership);
      }
      progress.step("tms");
      TmsRuns runs = tmsService.write(pack.tms(), library, demoClock, user, membership);
      Long dashboardId = dashboards == null || pack.dashboards().dashboards().isEmpty() ? null
          : dashboards.dashboardIds().get(pack.dashboards().dashboards().getFirst().name());
      return new Generated(launchIds, dashboardId, dashboards, runs);
    } catch (RuntimeException e) {
      DeleteResult removed = rollBack(pack, user, membership, e);
      throw new GenerationFailedException(removed, e);
    }
  }

  /**
   * The clock of one generation of a pack: T0 is moved so that the latest event of the pack (the end of its newest
   * launch, or the start of a TMS run on a night after it) is the generation moment. The pack then looks fresh, with
   * its newest launch at the top of the launches, and nothing of it is in the future. Offsets from T0 move by the same
   * amount, so those times keep their order and distances; runs and milestones pinned to a calendar day move by whole
   * days, with day zero of T0.
   */
  private DemoClock clockFor(DemoPack pack, MembershipDetails membership) {
    Instant now = clock.instant();
    List<Long> launchEnds = pack.launchFiles().stream().map(reader::launchEndOffsetMs).toList();
    DemoClock demoClock = clockFor(now, reader.calendar(), launchEnds,
        pack.tms() == null ? List.of() : pack.tms().runs());
    LOGGER.info("Demo pack '{}' in project '{}': T0 {} (generated at {})", pack.name(), membership.getProjectKey(),
        demoClock.t0(), now);
    return demoClock;
  }

  /**
   * Two rules decide T0, and the first one wins when they conflict:
   * <ol>
   *   <li>nothing of the pack starts or ends after {@code now};</li>
   *   <li>the latest launch end or start of a run on a night is at {@code now}.</li>
   * </ol>
   * A run pinned to a day always starts at day zero of T0 plus its days and hours, so {@code compare --t0} with the
   * logged T0 gives the same start. When such a run would start after {@code now}, T0 is moved back to the last
   * second of the previous day zero (day zero changes at {@code anchorBackSeconds} after midnight UTC), until no run
   * is in the future; the other times of the pack then end before {@code now}.
   *
   * @param now        the generation moment
   * @param calendar   the world's calendar
   * @param launchEnds {@code endOffsetMs} of every launch of the pack
   * @param runs       the TMS runs of the pack
   * @return the clock of the generation; T0 is truncated to seconds, so it is never after {@code now}
   */
  static DemoClock clockFor(Instant now, DemoCalendar calendar, List<Long> launchEnds, List<DemoTms.Run> runs) {
    List<DemoTms.Run> allRuns = runs == null ? List.of() : runs;
    OptionalLong latestOffset = LongStream.concat(launchEnds.stream().mapToLong(Long::longValue),
            allRuns.stream().filter(run -> run.startOffsetMs() != null).mapToLong(DemoTms.Run::startOffsetMs))
        .max();
    DemoClock demoClock = DemoClock.of(latestOffset.isPresent() ? now.minusMillis(latestOffset.getAsLong()) : now,
        calendar);
    List<DemoTms.Run> pinned = allRuns.stream().filter(run -> run.startOffsetMs() == null).toList();
    for (int days = 0; days <= MAX_DAYS_BACK; days++) {
      DemoClock current = demoClock;
      if (pinned.stream().noneMatch(run -> current.runStart(run).isAfter(now))) {
        return demoClock;
      }
      Instant lastSecondOfPreviousDay = demoClock.dayZero().plusSeconds(calendar.nightStart().anchorBackSeconds())
          .minusSeconds(1);
      demoClock = DemoClock.of(lastSecondOfPreviousDay, calendar);
    }
    throw new IllegalStateException("A TMS run of the demo world starts more than " + MAX_DAYS_BACK
        + " days after day zero");
  }

  /**
   * Deletes the start pack, while anything of it is in the project ({@link DemoWorldDeleteService#anyLeft}). In a
   * project of the demo world it is deleted only when its launches, runs or dashboards are there: the other objects it
   * marks belong to the bigger pack of that project too.
   *
   * @param user       the user the deletion is made by
   * @param membership the project
   * @return what was deleted and what was kept
   */
  public DeleteResult delete(ReportPortalUser user, MembershipDetails membership) {
    if (!isThere(START_PACK, membership)) {
      LOGGER.info("Demo pack '{}' is not generated in project '{}'; nothing deleted", START_PACK,
          membership.getProjectKey());
      return DeleteResult.none();
    }
    return delete(START_PACK, user, membership);
  }

  /**
   * Deletes the pack by its markers, also where it was not generated: the world uses it for the packs it wrote.
   *
   * @param packName   the pack
   * @param user       the user the deletion is made by
   * @param membership the project
   * @return what was deleted and what was kept
   */
  public DeleteResult delete(String packName, ReportPortalUser user, MembershipDetails membership) {
    return deleteService.delete(names.inProject(reader.pack(packName), membership), user, membership);
  }

  /**
   * @param packName   the pack
   * @param membership the project
   * @return {@code true} when the pack's launches, runs or dashboards are in the project
   */
  public boolean isWritten(String packName, MembershipDetails membership) {
    return deleteService.isWritten(names.inProject(reader.pack(packName), membership), membership);
  }

  /**
   * Whether a project pack is in the project, as the project's Demo Data page shows it: the hero pack while its
   * launches, runs or dashboards are there; the start pack while any of its objects is there, so that its Delete
   * removes what is left after objects were deleted by hand. In a project of the demo world the start pack counts
   * like the hero pack: its library belongs to the bigger pack of that project too.
   *
   * @param packName   the pack
   * @param membership the project
   * @return {@code true} when the pack is in the project
   */
  public boolean isThere(String packName, MembershipDetails membership) {
    return START_PACK.equals(packName) && !names.isWorldProject(membership) ? anyLeft(packName, membership)
        : isWritten(packName, membership);
  }

  /**
   * @param packName   the pack
   * @param membership the project
   * @return {@code true} while any object of the pack is in the project
   */
  public boolean anyLeft(String packName, MembershipDetails membership) {
    return deleteService.anyLeft(names.inProject(reader.pack(packName), membership), membership);
  }

  /**
   * Runs the pre-checks of a generation without writing, so that a job can be refused before it is queued.
   *
   * @param packName   the pack
   * @param user       the user the data would be made by
   * @param membership the target project
   * @throws ReportPortalException 409 as {@link #generate(String, boolean, ReportPortalUser, MembershipDetails,
   *                               DemoProgress)} would
   */
  public void check(String packName, ReportPortalUser user, MembershipDetails membership) {
    checkBeforeWriting(names.forWriting(reader.pack(packName), membership), true, user, membership);
  }

  private void checkBeforeWriting(DemoPack pack, boolean createDashboard, ReportPortalUser user,
      MembershipDetails membership) {
    List<String> found = problems;
    if (found == null) {
      found = List.copyOf(DemoWorldValidator.validate(reader));
      problems = found;
    }
    if (!found.isEmpty()) {
      throw new ReportPortalException(ErrorType.UNCLASSIFIED_REPORT_PORTAL_ERROR,
          "The demo world at " + reader.getLocation() + " is invalid: " + String.join("; ", found));
    }
    launchService.checkNotWritten(pack, membership);
    settingsWriter.checkSubtypes(pack.settings(), membership);
    if (createDashboard) {
      dashboardWriter.checkNames(pack.dashboards(), user, membership);
    }
    libraryWriter.checkFolders(pack.tms(), membership.getProjectId());
  }

  /**
   * @return what the rollback removed, or {@code null} when the rollback itself failed
   */
  private DeleteResult rollBack(DemoPack pack, ReportPortalUser user, MembershipDetails membership,
      RuntimeException cause) {
    LOGGER.warn("Demo pack '{}' failed in project '{}': {}; removing what was written", pack.name(),
        membership.getProjectKey(), cause.getMessage(), cause);
    try {
      detachWrittenEntities();
      DeleteResult removed = deleteService.delete(pack, user, membership);
      LOGGER.warn("Demo pack '{}' rolled back in project '{}': removed launches {}, dashboards {}, filters {}, "
              + "patterns {}, sub-types {}, TMS {}; kept {}", pack.name(), membership.getProjectKey(),
          removed.launches(), removed.dashboards(), removed.filters(), removed.patterns(), removed.subtypes(),
          removed.tms(), removed.kept());
      return removed;
    } catch (RuntimeException e) {
      LOGGER.error("Rollback of demo pack '{}' in project '{}' failed", pack.name(), membership.getProjectKey(), e);
      cause.addSuppressed(e);
      return null;
    }
  }

  /**
   * A generation that failed after its pre-checks. The server's generic error body carries a short message; the
   * rollback summary is in the log.
   */
  public static class GenerationFailedException extends ReportPortalException {

    private static final String ROLLED_BACK = "Demo data generation failed; the data written by this call was removed";
    private static final String NOT_ROLLED_BACK =
        "Demo data generation failed, and removing the data written by this call failed too; delete the demo data";

    private final transient DeleteResult removed;

    GenerationFailedException(DeleteResult removed, Throwable cause) {
      super(removed != null ? ROLLED_BACK : NOT_ROLLED_BACK, cause);
      this.removed = removed;
    }

    /**
     * @return what the rollback removed, or {@code null} when the rollback failed
     */
    public DeleteResult getRemoved() {
      return removed;
    }

    /**
     * @return {@code true} when the data written by the call was removed again
     */
    public boolean isRolledBack() {
      return removed != null;
    }
  }

  /**
   * The writers' entities may still be attached to the request's persistence context (open session in view); the
   * delete must load them afresh.
   */
  private void detachWrittenEntities() {
    if (TransactionSynchronizationManager.isActualTransactionActive()) {
      entityManager.flush();
    }
    entityManager.clear();
  }

  /**
   * What a generation wrote.
   *
   * @param launchIds   launches, in file order
   * @param dashboardId the pack's first dashboard, or {@code null} when dashboards were skipped
   * @param dashboards  filters and dashboards, or {@code null} when skipped
   * @param runs        TMS calendar and runs
   */
  public record Generated(List<Long> launchIds, Long dashboardId, WrittenDashboards dashboards, TmsRuns runs) {

  }
}
