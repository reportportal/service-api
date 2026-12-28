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

import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.DASHBOARD;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.FILTER;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.OWNED_ENTITY;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_FOLDER;

import com.epam.reportportal.base.demodata.world.model.DemoDashboards;
import com.epam.reportportal.base.demodata.world.model.DemoOrg;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoPackSettings;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.Record2;
import org.springframework.stereotype.Service;

/**
 * The names a pack gets in a project.
 *
 * <p>A project of the demo world ({@code org.json}, found by its slug) gets the pack's own names: the world is
 * written as exported. Any other project gets every name with the prefix {@value #PREFIX}: launches, filters,
 * dashboards, TMS folders, cases, milestones, plans, runs and pattern rules. Widgets keep their names. When the
 * prefixed name of a filter, a dashboard or a top-level TMS folder is taken by an object that is not demo data, the
 * demo object gets the suffix {@code _1}, {@code _2} and so on; the user's object is never changed.
 *
 * <p>The deletion finds filters, dashboards and folders by the marker and the name with or without such a suffix, so
 * it does not need to know which suffix a generation chose.
 */
@Service
@RequiredArgsConstructor
public class DemoNames {

  /**
   * Put before every name of demo data in a project that is not a project of the demo world.
   */
  public static final String PREFIX = "Demo ";

  /**
   * The longest suffix a name may get, for the length checks.
   */
  static final String LONGEST_SUFFIX = "_99";

  private static final Pattern SUFFIX = Pattern.compile("_[1-9][0-9]*");

  private final DemoWorldReader reader;
  private final ProjectRepository projectRepository;
  private final DSLContext dsl;

  /**
   * @param membership the project
   * @return {@code true} when the project is one of the demo world, which keeps the pack's own names
   */
  public boolean isWorldProject(MembershipDetails membership) {
    Set<String> slugs = reader.org().projects().stream().map(DemoOrg.Project::slug).collect(Collectors.toSet());
    return projectRepository.findById(membership.getProjectId()).map(Project::getSlug).filter(slugs::contains)
        .isPresent();
  }

  /**
   * The pack with the names it has in the project, without suffixes: what the status and the deletion look for.
   *
   * @param pack       the pack as bundled
   * @param membership the project
   * @return the pack as it is named in the project
   */
  public DemoPack inProject(DemoPack pack, MembershipDetails membership) {
    return isWorldProject(membership) ? pack : prefixed(pack);
  }

  /**
   * The pack with the names a generation writes: {@link #inProject} plus a suffix for each filter, dashboard and
   * top-level TMS folder whose name an object outside the demo data has.
   *
   * @param pack       the pack as bundled
   * @param membership the target project
   * @return the pack to write
   */
  public DemoPack forWriting(DemoPack pack, MembershipDetails membership) {
    if (isWorldProject(membership)) {
      return pack;
    }
    DemoPack named = prefixed(pack);
    long projectId = membership.getProjectId();
    String objectMarker = reader.org().markers().dashboardsAndFilters();
    String folderMarker = reader.org().markers().folderDescriptionPrefix();
    Set<String> filters = taken(dsl.select(FILTER.NAME, FILTER.DESCRIPTION).from(FILTER).join(OWNED_ENTITY)
        .on(OWNED_ENTITY.ID.eq(FILTER.ID)).where(OWNED_ENTITY.PROJECT_ID.eq(projectId)).fetch(), objectMarker, false);
    Set<String> dashboards = taken(dsl.select(DASHBOARD.NAME, DASHBOARD.DESCRIPTION).from(DASHBOARD).join(OWNED_ENTITY)
        .on(OWNED_ENTITY.ID.eq(DASHBOARD.ID)).where(OWNED_ENTITY.PROJECT_ID.eq(projectId)).fetch(), objectMarker,
        false);
    Set<String> folders = taken(dsl.select(TMS_TEST_FOLDER.NAME, TMS_TEST_FOLDER.DESCRIPTION).from(TMS_TEST_FOLDER)
        .where(TMS_TEST_FOLDER.PROJECT_ID.eq(projectId).and(TMS_TEST_FOLDER.PARENT_ID.isNull())).fetch(),
        folderMarker, true);
    Map<String, String> filterNames = free(named.dashboards().filters().stream().map(DemoDashboards.Filter::name)
        .toList(), filters);
    Map<String, String> dashboardNames = free(named.dashboards().dashboards().stream()
        .map(DemoDashboards.Dashboard::name).toList(), dashboards);
    Map<String, String> folderNames = free(named.tms().folders().stream().map(DemoTms.Folder::name).toList(),
        folders);
    DemoDashboards d = named.dashboards();
    DemoDashboards renamedDashboards = new DemoDashboards(
        d.filters().stream().map(f -> new DemoDashboards.Filter(filterNames.get(f.name()), f.description(),
            f.conditions(), f.orders())).toList(),
        d.dashboards().stream().map(b -> new DemoDashboards.Dashboard(dashboardNames.get(b.name()), b.description(),
            b.widgets().stream().map(w -> withFilters(w, n -> filterNames.getOrDefault(n, n))).toList())).toList());
    DemoTms t = named.tms();
    DemoTms renamedTms = new DemoTms(t.attributes(),
        t.folders().stream().map(f -> new DemoTms.Folder(f.ref(), folderNames.get(f.name()), f.description()))
            .toList(), t.cases(), t.milestones(), t.plans(), t.runs());
    return new DemoPack(named.name(), named.settings(), renamedDashboards, renamedTms, named.launchFiles(),
        named.namePrefix());
  }

  /**
   * @param actual the name of an object in the project
   * @param name   the name of the pack's object in the project, without a suffix
   * @return {@code true} when the object has that name, with or without a suffix {@code _<number>}
   */
  public static boolean matches(String actual, String name) {
    return actual != null && (actual.equals(name)
        || actual.startsWith(name + "_") && SUFFIX.matcher(actual.substring(name.length())).matches());
  }

  /**
   * @param actual an object name in the project
   * @param names  names of the pack's objects in the project, without suffixes
   * @return {@code true} when the object has one of the names, with or without a suffix
   */
  public static boolean matchesAny(String actual, Collection<String> names) {
    return names.stream().anyMatch(name -> matches(actual, name));
  }

  /**
   * The pack with the prefix on every name: launches (through {@link DemoPack#namePrefix()}), filters (and the
   * widgets' references to them), dashboards, TMS folders, cases, milestones, plans, runs and pattern rules.
   *
   * @param pack the pack as bundled
   * @return the prefixed pack
   */
  public static DemoPack prefixed(DemoPack pack) {
    UnaryOperator<String> p = name -> PREFIX + name;
    DemoDashboards d = pack.dashboards();
    DemoDashboards dashboards = new DemoDashboards(
        d.filters().stream().map(f -> new DemoDashboards.Filter(p.apply(f.name()), f.description(), f.conditions(),
            f.orders())).toList(),
        d.dashboards().stream().map(b -> new DemoDashboards.Dashboard(p.apply(b.name()), b.description(),
            b.widgets().stream().map(w -> withFilters(w, p)).toList())).toList());
    DemoTms t = pack.tms();
    DemoTms tms = new DemoTms(t.attributes(),
        t.folders().stream().map(f -> new DemoTms.Folder(f.ref(), p.apply(f.name()), f.description())).toList(),
        t.cases().stream().map(c -> new DemoTms.Case(c.ref(), c.externalId(), p.apply(c.name()), c.folder(),
            c.priority(), c.description(), c.kind(), c.attributes(), c.codeRef(), c.preconditions(),
            c.estimateMinutes(), c.steps())).toList(),
        t.milestones().stream().map(m -> new DemoTms.Milestone(m.ref(), p.apply(m.name()), m.type(), m.status(),
            m.startDayOffset(), m.endDayOffset(), m.autoStatus())).toList(),
        t.plans().stream().map(l -> new DemoTms.Plan(l.ref(), p.apply(l.name()), l.description(), l.milestone(),
            l.attributes(), l.cases())).toList(),
        t.runs().stream().map(r -> new DemoTms.Run(r.ref(), p.apply(r.name()), r.plan(), r.kind(), r.build(),
            r.startOffsetMs(), r.startDayOffset(), r.startHoursUtc(), r.attributes(), r.cases(), r.results(),
            r.description())).toList());
    DemoPackSettings s = pack.settings();
    DemoPackSettings settings = new DemoPackSettings(s.projectAttributes(), s.defectTypes(),
        s.patterns().stream().map(r -> new DemoPackSettings.Pattern(p.apply(r.name()), r.type(), r.value(),
            r.enabled())).toList());
    return new DemoPack(pack.name(), settings, dashboards, tms, pack.launchFiles(), PREFIX);
  }

  private static DemoDashboards.Widget withFilters(DemoDashboards.Widget w, UnaryOperator<String> rename) {
    List<String> filters = w.filters() == null ? null : w.filters().stream().map(rename).toList();
    return new DemoDashboards.Widget(w.name(), w.type(), w.description(), filters, w.fields(), w.itemsCount(),
        w.allowEmpty(), w.options(), w.layout());
  }

  /**
   * Names of the project's objects that are not demo data.
   */
  private static Set<String> taken(List<Record2<String, String>> objects, String marker, boolean markerIsPrefix) {
    return objects.stream().filter(o -> {
      String description = o.value2();
      boolean marked = description != null
          && (markerIsPrefix ? description.startsWith(marker) : description.contains(marker));
      return !marked;
    }).map(Record2::value1).collect(Collectors.toSet());
  }

  /**
   * @return name to the first of {@code name}, {@code name_1}, {@code name_2}, ... that no object outside the demo data
   *     has
   */
  private static Map<String, String> free(List<String> names, Set<String> taken) {
    Map<String, String> result = new HashMap<>();
    for (String name : names) {
      String candidate = name;
      for (int i = 1; taken.contains(candidate); i++) {
        candidate = name + "_" + i;
      }
      result.put(name, candidate);
    }
    return result;
  }
}
