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

import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.FILTER;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.LAUNCH;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.OWNED_ENTITY;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.PATTERN_TEMPLATE_TEST_ITEM;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_CASE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_CASE_EXECUTION;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_CASE_EXECUTION_COMMENT;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_CASE_EXECUTION_COMMENT_ATTACHMENT;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_MILESTONE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_FOLDER;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_PLAN;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_PLAN_TEST_CASE;

import com.epam.reportportal.base.core.dashboard.DeleteDashboardHandler;
import com.epam.reportportal.base.core.filter.DeleteUserFilterHandler;
import com.epam.reportportal.base.core.launch.DeleteLaunchHandler;
import com.epam.reportportal.base.core.project.settings.DeleteProjectSettingsHandler;
import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCasesRQ;
import com.epam.reportportal.base.core.tms.service.TmsAttachmentService;
import com.epam.reportportal.base.core.tms.service.TmsManualLaunchService;
import com.epam.reportportal.base.core.tms.service.TmsMilestoneService;
import com.epam.reportportal.base.core.tms.service.TmsTestCaseService;
import com.epam.reportportal.base.core.tms.service.TmsTestPlanService;
import com.epam.reportportal.base.core.tms.service.TmsTestFolderService;
import com.epam.reportportal.base.demodata.world.model.DemoDashboards;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoPackSettings;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.DashboardRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.IssueEntityRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.PatternTemplateRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.WidgetRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.dashboard.Dashboard;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.pattern.PatternTemplate;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectIssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.widget.Widget;
import com.epam.reportportal.base.infrastructure.persistence.entity.widget.WidgetType;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.Record2;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes what one demo pack wrote in a project, found by markers and pack identities only, in one transaction:
 * <ol>
 *   <li>launches whose uuid is one of the pack's marker uuids ({@link DemoUuids#launchUuid}), through
 *   {@link DeleteLaunchHandler}, which also queues their attachments for deletion;</li>
 *   <li>dashboards and filters with a pack name (also with a suffix {@code _<n>}, see {@link DemoNames}) that
 *   carry the {@code managed-by} marker, through their handlers; a filter that a widget outside the demo data still
 *   uses is kept;</li>
 *   <li>pattern rules with a pack name, type and value that match no item any more;</li>
 *   <li>defect sub-types with a pack group and long name that no item and no widget uses any more;</li>
 *   <li>TMS runs (manual launches with a pack run name and the marker uuid prefix) and the screenshots of their
 *   results, then marked pack plans that no other run uses, then pack milestones that hold no plan any more;</li>
 *   <li>TMS library cases with a pack external id that no test plan and no execution uses, then the marked
 *   top-level pack folders (also with a suffix) that are empty.</li>
 * </ol>
 * Tickets are shared by all projects; the database deletes a ticket when its last issue link goes
 * ({@code after_ticket_delete} on {@code issue_ticket}), so tickets other launches still link survive.
 *
 * <p>A sub-type still in use is kept, not reassigned: deleting it would move other people's defect decisions to the
 * group's built-in type and change their statistics and widgets, which a demo cleanup must never do. The kept objects
 * are listed in the result. Unmarked objects are never touched, and no storage container is removed: files go only
 * through the launch deletion's attachment queue.
 */
@Service
@RequiredArgsConstructor
public class DemoWorldDeleteService {

  private static final Logger LOGGER = LoggerFactory.getLogger(DemoWorldDeleteService.class);

  private final DemoWorldReader reader;
  private final LaunchRepository launchRepository;
  private final DeleteLaunchHandler deleteLaunchHandler;
  private final DashboardRepository dashboardRepository;
  private final DeleteDashboardHandler deleteDashboardHandler;
  private final DeleteUserFilterHandler deleteFilterHandler;
  private final WidgetRepository widgetRepository;
  private final PatternTemplateRepository patternTemplateRepository;
  private final IssueEntityRepository issueEntityRepository;
  private final ProjectRepository projectRepository;
  private final DeleteProjectSettingsHandler deleteSettingsHandler;
  private final TmsTestCaseService caseService;
  private final TmsManualLaunchService manualLaunchService;
  private final TmsAttachmentService attachmentService;
  private final TmsTestPlanService planService;
  private final TmsMilestoneService milestoneService;
  private final TmsTestFolderService folderService;
  private final DSLContext dsl;

  /**
   * @param pack       the pack whose objects are deleted
   * @param user       the user the deletion is made by
   * @param membership the project
   * @return what was deleted and what was kept
   */
  @Transactional
  public DeleteResult delete(DemoPack pack, ReportPortalUser user, MembershipDetails membership) {
    List<String> kept = new ArrayList<>();
    String marker = reader.org().markers().dashboardsAndFilters();
    int launches = deleteLaunches(pack, user, membership);
    int dashboards = deleteDashboards(pack.dashboards(), marker, user, membership);
    // the usage checks below read the database directly, so the deletions so far must be in it
    launchRepository.flush();
    int filters = deleteFilters(pack.dashboards(), marker, user, membership, kept);
    int patterns = deletePatterns(pack.settings(), user, membership, kept);
    int subtypes = deleteSubtypes(pack.settings(), user, membership, kept);
    int runs = deleteRuns(pack.tms(), user, membership);
    int plans = deletePlans(pack.tms(), membership, kept);
    int milestones = deleteMilestones(pack.tms(), membership, kept);
    int cases = deleteCases(pack.tms(), user, membership, kept);
    int folders = deleteFolders(pack.tms(), user, membership, kept);
    DeleteResult result = new DeleteResult(launches, dashboards, filters, patterns, subtypes,
        new TmsCounts(runs, plans, milestones, cases, folders), List.copyOf(kept));
    LOGGER.info("Demo pack '{}' deleted from project '{}': {}", pack.name(), membership.getProjectKey(), result);
    return result;
  }

  /**
   * Whether the pack was written in the project: one of its launches, one of its TMS runs or one of its dashboards is
   * there, found by the markers only the generator writes. The library, milestones, plans and settings do not count:
   * a bigger demo world in the project shares them with the pack.
   *
   * @param pack       the pack
   * @param membership the project
   * @return {@code true} when the pack was written in the project
   */
  public boolean isWritten(DemoPack pack, MembershipDetails membership) {
    return !launchIds(pack, membership).isEmpty() || !runIds(pack.tms(), membership).isEmpty()
        || !markedDashboards(pack.dashboards(), reader.org().markers().dashboardsAndFilters(), membership).isEmpty();
  }

  /**
   * Whether anything the pack writes is still in the project: a launch, a run, a dashboard, a filter, a library case, a
   * top-level folder, a milestone, a plan or a pattern rule of the pack. Unlike {@link #isWritten}, this also counts
   * what a bigger demo world shares with the pack, so it is for projects that only ever get one pack.
   *
   * @param pack       the pack, named as in the project
   * @param membership the project
   * @return {@code true} while an object of the pack is in the project
   */
  public boolean anyLeft(DemoPack pack, MembershipDetails membership) {
    long projectId = membership.getProjectId();
    DemoTms tms = pack.tms();
    String objectMarker = reader.org().markers().dashboardsAndFilters();
    return isWritten(pack, membership)
        || !markedFilters(pack.dashboards(), objectMarker, membership).isEmpty()
        || !markedFolders(tms, membership).isEmpty()
        || dsl.fetchExists(TMS_TEST_CASE, TMS_TEST_CASE.PROJECT_ID.eq(projectId)
        .and(TMS_TEST_CASE.EXTERNAL_ID.in(tms.cases().stream().map(DemoTms.Case::externalId).toList())))
        || dsl.fetchExists(TMS_MILESTONE, TMS_MILESTONE.PROJECT_ID.eq(projectId)
        .and(TMS_MILESTONE.NAME.in(tms.milestones().stream().map(DemoTms.Milestone::name).toList())))
        || dsl.fetchExists(TMS_TEST_PLAN, TMS_TEST_PLAN.PROJECT_ID.eq(projectId)
        .and(TMS_TEST_PLAN.NAME.in(tms.plans().stream().map(DemoTms.Plan::name).toList()))
        .and(TMS_TEST_PLAN.DESCRIPTION.startsWith(reader.org().markers().planDescriptionPrefix())))
        || anyPattern(pack.settings(), membership);
  }

  private boolean anyPattern(DemoPackSettings settings, MembershipDetails membership) {
    if (settings.patterns().isEmpty()) {
      return false;
    }
    List<PatternTemplate> project = patterns(membership);
    return settings.patterns().stream().anyMatch(pattern -> project.stream().anyMatch(p -> isPackPattern(p, pattern)));
  }

  private List<Long> launchIds(DemoPack pack, MembershipDetails membership) {
    return reader.launches(pack).map(file -> DemoWorldLaunchWriter.launchUuid(file, membership))
        .map(launchRepository::findByUuid).flatMap(Optional::stream)
        .filter(launch -> launch.getProjectId().equals(membership.getProjectId()))
        .map(Launch::getId).toList();
  }

  private int deleteLaunches(DemoPack pack, ReportPortalUser user, MembershipDetails membership) {
    List<Long> ids = launchIds(pack, membership);
    ids.forEach(id -> deleteLaunchHandler.deleteLaunch(id, membership, user));
    return ids.size();
  }

  private int deleteDashboards(DemoDashboards dashboards, String marker, ReportPortalUser user,
      MembershipDetails membership) {
    List<Dashboard> marked = markedDashboards(dashboards, marker, membership);
    marked.forEach(d -> deleteDashboardHandler.deleteDashboard(d.getId(), membership, user));
    return marked.size();
  }

  private List<Dashboard> markedDashboards(DemoDashboards dashboards, String marker, MembershipDetails membership) {
    Set<String> names = dashboards.dashboards().stream().map(DemoDashboards.Dashboard::name)
        .collect(Collectors.toSet());
    return dashboardRepository.findAllByProjectId(membership.getProjectId()).stream()
        .filter(d -> DemoNames.matchesAny(d.getName(), names) && isMarked(d.getDescription(), marker)).toList();
  }

  private int deleteFilters(DemoDashboards dashboards, String marker, ReportPortalUser user,
      MembershipDetails membership, List<String> kept) {
    List<Widget> widgets = widgetRepository.findAllByProjectIdAndWidgetTypeIn(membership.getProjectId(),
        Arrays.stream(WidgetType.values()).map(WidgetType::getType).toList());
    int deleted = 0;
    for (var filter : markedFilters(dashboards, marker, membership)) {
      Long id = filter.value1();
      if (widgets.stream().anyMatch(w -> w.getFilters().stream().anyMatch(f -> f.getId().equals(id)))) {
        kept.add("filter '" + filter.value2() + "': used by a widget outside the demo data");
        continue;
      }
      deleteFilterHandler.deleteFilter(id, membership, user);
      deleted++;
    }
    return deleted;
  }

  /**
   * Filters of the project with a pack name, with or without a suffix, that carry the marker: id and name.
   */
  private List<Record2<Long, String>> markedFilters(DemoDashboards dashboards, String marker,
      MembershipDetails membership) {
    List<String> names = dashboards.filters().stream().map(DemoDashboards.Filter::name).toList();
    return dsl.select(FILTER.ID, FILTER.NAME, FILTER.DESCRIPTION).from(FILTER).join(OWNED_ENTITY)
        .on(OWNED_ENTITY.ID.eq(FILTER.ID)).where(OWNED_ENTITY.PROJECT_ID.eq(membership.getProjectId())).fetch()
        .stream().filter(f -> DemoNames.matchesAny(f.value2(), names) && isMarked(f.value3(), marker))
        .map(f -> f.into(FILTER.ID, FILTER.NAME)).toList();
  }

  private int deletePatterns(DemoPackSettings settings, ReportPortalUser user, MembershipDetails membership,
      List<String> kept) {
    int deleted = 0;
    List<PatternTemplate> project = patterns(membership);
    for (DemoPackSettings.Pattern pattern : settings.patterns()) {
      Optional<PatternTemplate> existing = project.stream().filter(p -> isPackPattern(p, pattern)).findFirst();
      if (existing.isEmpty()) {
        continue;
      }
      Long id = existing.get().getId();
      if (dsl.fetchExists(PATTERN_TEMPLATE_TEST_ITEM, PATTERN_TEMPLATE_TEST_ITEM.PATTERN_ID.eq(id))) {
        kept.add("pattern rule '" + pattern.name() + "': matches items outside the demo data");
        continue;
      }
      deleteSettingsHandler.deletePatternTemplate(membership.getProjectKey(), user, id);
      deleted++;
    }
    return deleted;
  }

  private List<PatternTemplate> patterns(MembershipDetails membership) {
    List<PatternTemplate> project = new ArrayList<>(
        patternTemplateRepository.findAllByProjectIdAndEnabled(membership.getProjectId(), true));
    project.addAll(patternTemplateRepository.findAllByProjectIdAndEnabled(membership.getProjectId(), false));
    return project;
  }

  private static boolean isPackPattern(PatternTemplate p, DemoPackSettings.Pattern pattern) {
    return p.getName().equalsIgnoreCase(pattern.name()) && p.getValue().equals(pattern.value())
        && p.getTemplateType().name().equals(pattern.type());
  }

  private int deleteSubtypes(DemoPackSettings settings, ReportPortalUser user, MembershipDetails membership,
      List<String> kept) {
    if (settings.defectTypes().isEmpty()) {
      return 0;
    }
    List<Widget> widgets = widgetRepository.findAllByProjectIdAndWidgetTypeIn(membership.getProjectId(),
        Arrays.stream(WidgetType.values()).map(WidgetType::getType).toList());
    List<IssueType> types = projectRepository.findByKey(membership.getProjectKey())
        .orElseThrow(() -> new ReportPortalException(ErrorType.PROJECT_KEY_NOT_FOUND, membership.getProjectKey()))
        .getProjectIssueTypes().stream().map(ProjectIssueType::getIssueType).toList();
    int deleted = 0;
    for (DemoPackSettings.DefectType defectType : settings.defectTypes()) {
      String group = defectType.group().toUpperCase(Locale.ROOT);
      Optional<IssueType> existing = types.stream()
          .filter(t -> t.getLongName().equals(defectType.longName())
              && t.getIssueGroup().getTestItemIssueGroup().getValue().equals(group))
          .findFirst();
      if (existing.isEmpty()) {
        continue;
      }
      IssueType type = existing.get();
      String field = "statistics$defects$" + defectType.group().toLowerCase(Locale.ROOT) + "$" + type.getLocator();
      if (!issueEntityRepository.findAllByIssueTypeId(type.getId()).isEmpty()) {
        kept.add("defect sub-type '" + defectType.longName() + "': used by items outside the demo data");
      } else if (widgets.stream().anyMatch(w -> w.getContentFields().contains(field))) {
        kept.add("defect sub-type '" + defectType.longName() + "': shown by a widget outside the demo data");
      } else {
        deleteSettingsHandler.deleteProjectIssueSubType(membership.getProjectKey(), user, type.getId());
        deleted++;
      }
    }
    return deleted;
  }

  /**
   * Runs of the pack: manual launches with a pack run name and the marker uuid prefix (their uuid also holds T0).
   */
  private List<Long> runIds(DemoTms tms, MembershipDetails membership) {
    List<String> names = tms.runs().stream().map(DemoTms.Run::name).toList();
    return dsl.select(LAUNCH.ID).from(LAUNCH)
        .where(LAUNCH.PROJECT_ID.eq(membership.getProjectId()).and(LAUNCH.NAME.in(names))
            .and(LAUNCH.UUID.startsWith(DemoUuids.PREFIX + "-")).and(LAUNCH.TEST_PLAN_ID.isNotNull()))
        .fetch(LAUNCH.ID);
  }

  /**
   * Deletes the runs of the pack and the screenshots of their results.
   */
  private int deleteRuns(DemoTms tms, ReportPortalUser user, MembershipDetails membership) {
    List<Long> ids = runIds(tms, membership);
    List<Long> screenshots = dsl.selectDistinct(TMS_TEST_CASE_EXECUTION_COMMENT_ATTACHMENT.ATTACHMENT_ID)
        .from(TMS_TEST_CASE_EXECUTION_COMMENT_ATTACHMENT)
        .join(TMS_TEST_CASE_EXECUTION_COMMENT)
        .on(TMS_TEST_CASE_EXECUTION_COMMENT.ID.eq(TMS_TEST_CASE_EXECUTION_COMMENT_ATTACHMENT.EXECUTION_COMMENT_ID))
        .join(TMS_TEST_CASE_EXECUTION).on(TMS_TEST_CASE_EXECUTION.ID.eq(TMS_TEST_CASE_EXECUTION_COMMENT.EXECUTION_ID))
        .where(TMS_TEST_CASE_EXECUTION.LAUNCH_ID.in(ids))
        .fetch(TMS_TEST_CASE_EXECUTION_COMMENT_ATTACHMENT.ATTACHMENT_ID);
    ids.forEach(id -> manualLaunchService.delete(membership, id, user));
    launchRepository.flush();
    screenshots.forEach(id -> attachmentService.deleteAttachment(membership.getProjectId(), id));
    return ids.size();
  }

  /**
   * Plans with a pack name and the plan marker; a plan that a run outside the pack still uses is kept.
   */
  private int deletePlans(DemoTms tms, MembershipDetails membership, List<String> kept) {
    String marker = reader.org().markers().planDescriptionPrefix();
    List<String> names = tms.plans().stream().map(DemoTms.Plan::name).toList();
    int deleted = 0;
    for (var plan : dsl.select(TMS_TEST_PLAN.ID, TMS_TEST_PLAN.NAME, TMS_TEST_PLAN.DESCRIPTION).from(TMS_TEST_PLAN)
        .where(TMS_TEST_PLAN.PROJECT_ID.eq(membership.getProjectId()).and(TMS_TEST_PLAN.NAME.in(names)))
        .fetch()) {
      if (plan.value3() == null || !plan.value3().startsWith(marker)) {
        continue;
      }
      if (dsl.fetchExists(LAUNCH, LAUNCH.TEST_PLAN_ID.eq(plan.value1()))) {
        kept.add("TMS plan '" + plan.value2() + "': has runs outside the demo data");
        continue;
      }
      planService.delete(membership.getProjectId(), plan.value1());
      deleted++;
    }
    launchRepository.flush();
    return deleted;
  }

  /**
   * Milestones with a pack name that hold no plan any more (a milestone has no description to carry a marker, so a
   * milestone with a plan outside the pack is kept).
   */
  private int deleteMilestones(DemoTms tms, MembershipDetails membership, List<String> kept) {
    List<String> names = tms.milestones().stream().map(DemoTms.Milestone::name).toList();
    int deleted = 0;
    for (var milestone : dsl.select(TMS_MILESTONE.ID, TMS_MILESTONE.NAME).from(TMS_MILESTONE)
        .where(TMS_MILESTONE.PROJECT_ID.eq(membership.getProjectId()).and(TMS_MILESTONE.NAME.in(names)))
        .fetch()) {
      if (dsl.fetchExists(TMS_TEST_PLAN, TMS_TEST_PLAN.MILESTONE_ID.eq(milestone.value1()))) {
        kept.add("TMS milestone '" + milestone.value2() + "': holds plans outside the demo data");
        continue;
      }
      milestoneService.delete(membership.getProjectId(), milestone.value1());
      deleted++;
    }
    launchRepository.flush();
    return deleted;
  }

  /**
   * Library cases of the pack, by external id; a case that a test plan or an execution outside the pack still uses is
   * kept.
   */
  private int deleteCases(DemoTms tms, ReportPortalUser user, MembershipDetails membership, List<String> kept) {
    List<String> externalIds = tms.cases().stream().map(DemoTms.Case::externalId).toList();
    List<Long> deletable = new ArrayList<>();
    for (var testCase : dsl.select(TMS_TEST_CASE.ID, TMS_TEST_CASE.EXTERNAL_ID).from(TMS_TEST_CASE)
        .where(TMS_TEST_CASE.PROJECT_ID.eq(membership.getProjectId()).and(TMS_TEST_CASE.EXTERNAL_ID.in(externalIds)))
        .fetch()) {
      Long id = testCase.value1();
      if (dsl.fetchExists(TMS_TEST_PLAN_TEST_CASE, TMS_TEST_PLAN_TEST_CASE.TEST_CASE_ID.eq(id))) {
        kept.add("TMS case '" + testCase.value2() + "': in a test plan outside the demo data");
      } else if (dsl.fetchExists(TMS_TEST_CASE_EXECUTION, TMS_TEST_CASE_EXECUTION.TEST_CASE_ID.eq(id))) {
        kept.add("TMS case '" + testCase.value2() + "': executed outside the demo data");
      } else {
        deletable.add(id);
      }
    }
    if (!deletable.isEmpty()) {
      caseService.delete(membership, user, BatchDeleteTestCasesRQ.builder().testCaseIds(deletable).build());
    }
    return deletable.size();
  }

  /**
   * Top-level folders with a pack name and the folder marker that hold no case and no folder any more.
   */
  private int deleteFolders(DemoTms tms, ReportPortalUser user, MembershipDetails membership, List<String> kept) {
    int deleted = 0;
    for (var folder : markedFolders(tms, membership)) {
      Long id = folder.value1();
      if (dsl.fetchExists(TMS_TEST_CASE, TMS_TEST_CASE.TEST_FOLDER_ID.eq(id))
          || dsl.fetchExists(TMS_TEST_FOLDER, TMS_TEST_FOLDER.PARENT_ID.eq(id))) {
        kept.add("TMS folder '" + folder.value2() + "': still holds cases or folders outside the demo data");
        continue;
      }
      folderService.delete(membership, user, id);
      deleted++;
    }
    return deleted;
  }

  /**
   * Top-level folders of the project with a pack name, with or without a suffix, that carry the folder marker.
   */
  private List<Record2<Long, String>> markedFolders(DemoTms tms, MembershipDetails membership) {
    String marker = reader.org().markers().folderDescriptionPrefix();
    List<String> names = tms.folders().stream().map(DemoTms.Folder::name).toList();
    return dsl.select(TMS_TEST_FOLDER.ID, TMS_TEST_FOLDER.NAME, TMS_TEST_FOLDER.DESCRIPTION).from(TMS_TEST_FOLDER)
        .where(TMS_TEST_FOLDER.PROJECT_ID.eq(membership.getProjectId()).and(TMS_TEST_FOLDER.PARENT_ID.isNull()))
        .fetch().stream()
        .filter(f -> DemoNames.matchesAny(f.value2(), names) && f.value3() != null && f.value3().startsWith(marker))
        .map(f -> f.into(TMS_TEST_FOLDER.ID, TMS_TEST_FOLDER.NAME)).toList();
  }

  private static boolean isMarked(String description, String marker) {
    return description != null && description.contains(marker);
  }

  /**
   * What a deletion did.
   *
   * @param launches   launches deleted
   * @param dashboards dashboards deleted
   * @param filters    filters deleted
   * @param patterns   pattern rules deleted
   * @param subtypes   defect sub-types deleted
   * @param tms        TMS objects deleted
   * @param kept       objects kept because something outside the demo data still uses them, as sentences shown to users
   */
  public record DeleteResult(int launches, int dashboards, int filters, int patterns, int subtypes, TmsCounts tms,
                             List<String> kept) {

    /**
     * @return {@code true} when nothing was deleted
     */
    public boolean isEmpty() {
      return launches + dashboards + filters + patterns + subtypes + tms.total() == 0;
    }

    /**
     * @return a deletion that deleted and kept nothing
     */
    public static DeleteResult none() {
      return new DeleteResult(0, 0, 0, 0, 0, new TmsCounts(0, 0, 0, 0, 0), List.of());
    }
  }

  /**
   * TMS objects a deletion removed.
   *
   * @param runs       runs (manual launches)
   * @param plans      test plans
   * @param milestones milestones
   * @param cases      library cases
   * @param folders    library folders
   */
  public record TmsCounts(int runs, int plans, int milestones, int cases, int folders) {

    /**
     * @return the sum of all counts
     */
    public int total() {
      return runs + plans + milestones + cases + folders;
    }
  }
}
