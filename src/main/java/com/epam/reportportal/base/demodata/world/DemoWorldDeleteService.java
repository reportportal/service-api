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

import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.PATTERN_TEMPLATE_TEST_ITEM;

import com.epam.reportportal.base.core.dashboard.DeleteDashboardHandler;
import com.epam.reportportal.base.core.filter.DeleteUserFilterHandler;
import com.epam.reportportal.base.core.launch.DeleteLaunchHandler;
import com.epam.reportportal.base.core.project.settings.DeleteProjectSettingsHandler;
import com.epam.reportportal.base.demodata.world.model.DemoDashboards;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoPackSettings;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.DashboardRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.IssueEntityRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.PatternTemplateRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserFilterRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.WidgetRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.dashboard.Dashboard;
import com.epam.reportportal.base.infrastructure.persistence.entity.filter.UserFilter;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes what one demo pack wrote in a project, found by markers and pack identities only, in one transaction:
 * <ol>
 *   <li>launches whose uuid is one of the pack's marker uuids ({@link DemoUuids#launchUuid}), through
 *   {@link DeleteLaunchHandler}, which also queues their attachments for deletion;</li>
 *   <li>dashboards and filters with a pack name that carry the {@code managed-by} marker, through their handlers; a
 *   filter that a widget outside the demo data still uses is kept;</li>
 *   <li>pattern rules with a pack name, type and value that match no item any more;</li>
 *   <li>defect sub-types with a pack group and long name that no item and no widget uses any more.</li>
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
  private final UserFilterRepository filterRepository;
  private final DeleteUserFilterHandler deleteFilterHandler;
  private final WidgetRepository widgetRepository;
  private final PatternTemplateRepository patternTemplateRepository;
  private final IssueEntityRepository issueEntityRepository;
  private final ProjectRepository projectRepository;
  private final DeleteProjectSettingsHandler deleteSettingsHandler;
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
    DeleteResult result = new DeleteResult(launches, dashboards, filters, patterns, subtypes, List.copyOf(kept));
    LOGGER.info("Demo pack '{}' deleted from project '{}': {}", pack.name(), membership.getProjectKey(), result);
    return result;
  }

  private int deleteLaunches(DemoPack pack, ReportPortalUser user, MembershipDetails membership) {
    List<Long> ids = reader.launches(pack).map(file -> DemoWorldLaunchWriter.launchUuid(file, membership))
        .map(launchRepository::findByUuid).flatMap(Optional::stream)
        .filter(launch -> launch.getProjectId().equals(membership.getProjectId()))
        .map(Launch::getId).toList();
    ids.forEach(id -> deleteLaunchHandler.deleteLaunch(id, membership, user));
    return ids.size();
  }

  private int deleteDashboards(DemoDashboards dashboards, String marker, ReportPortalUser user,
      MembershipDetails membership) {
    Set<String> names = dashboards.dashboards().stream().map(DemoDashboards.Dashboard::name)
        .collect(Collectors.toSet());
    List<Dashboard> marked = dashboardRepository.findAllByProjectId(membership.getProjectId()).stream()
        .filter(d -> names.contains(d.getName()) && isMarked(d.getDescription(), marker)).toList();
    marked.forEach(d -> deleteDashboardHandler.deleteDashboard(d.getId(), membership, user));
    return marked.size();
  }

  private int deleteFilters(DemoDashboards dashboards, String marker, ReportPortalUser user,
      MembershipDetails membership, List<String> kept) {
    List<Widget> widgets = widgetRepository.findAllByProjectIdAndWidgetTypeIn(membership.getProjectId(),
        Arrays.stream(WidgetType.values()).map(WidgetType::getType).toList());
    int deleted = 0;
    for (DemoDashboards.Filter filter : dashboards.filters()) {
      Optional<UserFilter> existing = filterRepository.findByNameAndProjectId(filter.name(), membership.getProjectId())
          .filter(f -> isMarked(f.getDescription(), marker));
      if (existing.isEmpty()) {
        continue;
      }
      Long id = existing.get().getId();
      if (widgets.stream().anyMatch(w -> w.getFilters().stream().anyMatch(f -> f.getId().equals(id)))) {
        kept.add("filter '" + filter.name() + "': used by a widget outside the demo data");
        continue;
      }
      deleteFilterHandler.deleteFilter(id, membership, user);
      deleted++;
    }
    return deleted;
  }

  private int deletePatterns(DemoPackSettings settings, ReportPortalUser user, MembershipDetails membership,
      List<String> kept) {
    int deleted = 0;
    List<PatternTemplate> project = new ArrayList<>(
        patternTemplateRepository.findAllByProjectIdAndEnabled(membership.getProjectId(), true));
    project.addAll(patternTemplateRepository.findAllByProjectIdAndEnabled(membership.getProjectId(), false));
    for (DemoPackSettings.Pattern pattern : settings.patterns()) {
      Optional<PatternTemplate> existing = project.stream()
          .filter(p -> p.getName().equalsIgnoreCase(pattern.name()) && p.getValue().equals(pattern.value())
              && p.getTemplateType().name().equals(pattern.type()))
          .findFirst();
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
   * @param kept       objects kept because something outside the demo data still uses them, as sentences shown to users
   */
  public record DeleteResult(int launches, int dashboards, int filters, int patterns, int subtypes,
                             List<String> kept) {

    /**
     * @return {@code true} when nothing was deleted
     */
    public boolean isEmpty() {
      return launches + dashboards + filters + patterns + subtypes == 0;
    }
  }
}
