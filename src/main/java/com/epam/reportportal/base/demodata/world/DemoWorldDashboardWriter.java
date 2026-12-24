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

import com.epam.reportportal.base.core.dashboard.CreateDashboardHandler;
import com.epam.reportportal.base.core.dashboard.UpdateDashboardHandler;
import com.epam.reportportal.base.core.filter.UpdateUserFilterHandler;
import com.epam.reportportal.base.core.widget.CreateWidgetHandler;
import com.epam.reportportal.base.demodata.world.model.DemoDashboards;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.DashboardRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.UserFilterRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectIssueType;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.Position;
import com.epam.reportportal.base.model.Size;
import com.epam.reportportal.base.model.dashboard.AddWidgetRq;
import com.epam.reportportal.base.model.dashboard.CreateDashboardRQ;
import com.epam.reportportal.base.model.dashboard.DashboardResource;
import com.epam.reportportal.base.model.filter.Order;
import com.epam.reportportal.base.model.filter.UpdateUserFilterRQ;
import com.epam.reportportal.base.model.filter.UserFilterCondition;
import com.epam.reportportal.base.model.widget.ContentParameters;
import com.epam.reportportal.base.model.widget.WidgetRQ;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the filters, dashboards and widgets of a demo pack through the filter, widget and dashboard handlers, owned
 * by the generating user, in one transaction:
 * <ol>
 *   <li>launch filters, with the marker line ({@code org.json} {@code markers.dashboardsAndFilters}) appended to their
 *   description;</li>
 *   <li>per dashboard: the dashboard (description with the marker), then each widget, created on its filters (by
 *   name) with its fields expanded by {@link DemoWidgetFields}, and placed with its layout.</li>
 * </ol>
 * Nothing is overwritten: when the project already has a filter, or the user a dashboard, with one of the pack's
 * names, nothing is written and the call fails with {@link ErrorType#RESOURCE_ALREADY_EXISTS} (409).
 */
@Service
@RequiredArgsConstructor
public class DemoWorldDashboardWriter {

  private static final String LAUNCH_FILTER = "launch";

  private final DemoWorldReader reader;
  private final UpdateUserFilterHandler filterHandler;
  private final CreateWidgetHandler widgetHandler;
  private final CreateDashboardHandler createDashboardHandler;
  private final UpdateDashboardHandler updateDashboardHandler;
  private final UserFilterRepository filterRepository;
  private final DashboardRepository dashboardRepository;
  private final ProjectRepository projectRepository;

  /**
   * @param dashboards the pack's filters and dashboards
   * @param user       the owner
   * @param membership the target project
   * @return the written objects: filter and dashboard name to id
   */
  @Transactional
  public WrittenDashboards write(DemoDashboards dashboards, ReportPortalUser user, MembershipDetails membership) {
    checkFree(dashboards, user, membership);
    String marker = reader.org().markers().dashboardsAndFilters();
    Map<String, Map<String, String>> subtypes = projectSubtypes(membership.getProjectKey());

    Map<String, Long> filterIds = new LinkedHashMap<>();
    for (DemoDashboards.Filter filter : dashboards.filters()) {
      filterIds.put(filter.name(),
          filterHandler.createFilter(filterRq(filter, marker), membership.getProjectKey(), user).getId());
    }
    Map<String, Long> dashboardIds = new LinkedHashMap<>();
    for (DemoDashboards.Dashboard dashboard : dashboards.dashboards()) {
      CreateDashboardRQ rq = new CreateDashboardRQ();
      rq.setName(dashboard.name());
      rq.setDescription(withMarker(dashboard.description(), marker));
      Long dashboardId = createDashboardHandler.createDashboard(membership, rq, user).getId();
      dashboardIds.put(dashboard.name(), dashboardId);
      for (DemoDashboards.Widget widget : dashboard.widgets()) {
        Long widgetId = widgetHandler.createWidget(widgetRq(widget, filterIds, subtypes), membership, user).getId();
        updateDashboardHandler.addWidget(dashboardId, membership, placement(widget, widgetId), user);
      }
    }
    return new WrittenDashboards(Map.copyOf(filterIds), Map.copyOf(dashboardIds));
  }

  /**
   * @param description a description of the export
   * @param marker      the marker line
   * @return the description followed by an empty line and the marker, as the kit writes it
   */
  static String withMarker(String description, String marker) {
    String text = description == null ? "" : description.strip();
    if (text.contains(marker)) {
      return text;
    }
    return (text + "\n\n" + marker).strip();
  }

  private void checkFree(DemoDashboards dashboards, ReportPortalUser user, MembershipDetails membership) {
    for (DemoDashboards.Filter filter : dashboards.filters()) {
      if (filterRepository.existsByNameAndProjectId(filter.name(), membership.getProjectId())) {
        throw new ReportPortalException(ErrorType.RESOURCE_ALREADY_EXISTS, "filter '" + filter.name() + "'");
      }
    }
    for (DemoDashboards.Dashboard dashboard : dashboards.dashboards()) {
      if (dashboardRepository.existsByNameAndOwnerAndProjectId(dashboard.name(), user.getUsername(),
          membership.getProjectId())) {
        throw new ReportPortalException(ErrorType.RESOURCE_ALREADY_EXISTS, "dashboard '" + dashboard.name() + "'");
      }
    }
  }

  private Map<String, Map<String, String>> projectSubtypes(String projectKey) {
    Map<String, Map<String, String>> result = new HashMap<>();
    for (ProjectIssueType projectIssueType : projectRepository.findByKey(projectKey)
        .orElseThrow(() -> new ReportPortalException(ErrorType.PROJECT_KEY_NOT_FOUND, projectKey))
        .getProjectIssueTypes()) {
      IssueType type = projectIssueType.getIssueType();
      String group = type.getIssueGroup().getTestItemIssueGroup().getValue().toLowerCase(Locale.ROOT);
      result.computeIfAbsent(group, g -> new HashMap<>()).put(type.getLongName(), type.getLocator());
    }
    return result;
  }

  private static UpdateUserFilterRQ filterRq(DemoDashboards.Filter filter, String marker) {
    UpdateUserFilterRQ rq = new UpdateUserFilterRQ();
    rq.setName(filter.name());
    rq.setDescription(withMarker(filter.description(), marker));
    rq.setObjectType(LAUNCH_FILTER);
    LinkedHashSet<UserFilterCondition> conditions = new LinkedHashSet<>();
    filter.conditions().forEach(c -> conditions.add(new UserFilterCondition(c.filteringField(), c.condition(),
        c.value())));
    rq.setConditions(conditions);
    rq.setOrders(filter.orders().stream().map(o -> {
      Order order = new Order();
      order.setSortingColumnName(o.sortingColumn());
      order.setIsAsc(o.isAsc());
      return order;
    }).toList());
    return rq;
  }

  private static WidgetRQ widgetRq(DemoDashboards.Widget widget, Map<String, Long> filterIds,
      Map<String, Map<String, String>> subtypes) {
    WidgetRQ rq = new WidgetRQ();
    rq.setName(widget.name());
    rq.setDescription(widget.description());
    rq.setWidgetType(widget.type());
    rq.setFilterIds(widget.filters().stream().map(name -> {
      Long id = filterIds.get(name);
      if (id == null) {
        throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, "Unknown demo filter " + name);
      }
      return id;
    }).toList());
    ContentParameters parameters = new ContentParameters();
    try {
      parameters.setContentFields(DemoWidgetFields.resolve(widget.fields(), subtypes));
    } catch (IllegalArgumentException e) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR, widget.name() + ": " + e.getMessage());
    }
    parameters.setItemsCount(widget.itemsCount() == null ? 0 : widget.itemsCount());
    parameters.setWidgetOptions(widget.options() == null ? new HashMap<>() : new HashMap<>(widget.options()));
    rq.setContentParameters(parameters);
    return rq;
  }

  private static AddWidgetRq placement(DemoDashboards.Widget widget, Long widgetId) {
    DemoDashboards.Layout layout = widget.layout();
    DashboardResource.WidgetObjectModel model = new DashboardResource.WidgetObjectModel(widget.name(), widgetId,
        new Size(layout.w(), layout.h()), new Position(layout.x(), layout.y()));
    model.setWidgetType(widget.type());
    AddWidgetRq rq = new AddWidgetRq();
    rq.setAddWidget(model);
    return rq;
  }

  /**
   * Filters and dashboards the writer created.
   *
   * @param filterIds    filter name to id
   * @param dashboardIds dashboard name to id
   */
  public record WrittenDashboards(Map<String, Long> filterIds, Map<String, Long> dashboardIds) {

  }
}
