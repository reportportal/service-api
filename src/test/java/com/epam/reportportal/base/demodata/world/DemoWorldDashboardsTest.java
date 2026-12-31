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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.demodata.world.DemoWorldDashboardWriter.WrittenDashboards;
import com.epam.reportportal.base.demodata.world.model.DemoDashboards;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Filters, dashboards and widgets of the start pack, checked against the export (the {@code compare} fields: filter
 * names, dashboards with widget names and types) and beyond: owner, marker, conditions, layout, filters and fields.
 */
class DemoWorldDashboardsTest extends BaseMvcTest {

  private static final String PROJECT_KEY = "superadmin_personal";

  @Autowired
  private DemoWorldDashboardWriter dashboardWriter;

  @Autowired
  private ProjectExtractor projectExtractor;

  @Autowired
  private JdbcTemplate jdbc;

  @PersistenceContext
  private EntityManager entityManager;

  private final DemoWorldReader reader =
      new DemoWorldReader(JsonMapper.builder().build(), new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);

  private DemoPack pack;
  private MembershipDetails membership;
  private ReportPortalUser user;
  private String marker;

  @BeforeEach
  void setUp() {
    pack = reader.pack("start");
    membership = projectExtractor.extractProjectDetailsAdmin(PROJECT_KEY);
    user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER,
        ProjectRole.EDITOR, membership.getProjectId());
    marker = reader.org().markers().dashboardsAndFilters();
  }

  @Test
  void writesFiltersDashboardsAndWidgetsOwnedByTheUser() {
    WrittenDashboards written = dashboardWriter.write(pack.dashboards(), user, membership);
    entityManager.flush();

    DemoDashboards expected = pack.dashboards();
    assertThat(written.filterIds()).containsOnlyKeys(expected.filters().stream().map(DemoDashboards.Filter::name)
        .toArray(String[]::new));
    for (DemoDashboards.Filter filter : expected.filters()) {
      Long id = written.filterIds().get(filter.name());
      Map<String, Object> row = jdbc.queryForMap("SELECT f.name, f.target, f.description, o.owner, o.project_id "
          + "FROM filter f JOIN owned_entity o ON o.id = f.id WHERE f.id = ?", id);
      assertThat(row.get("name")).isEqualTo(filter.name());
      assertThat(row.get("owner")).isEqualTo("superadmin");
      assertThat(((Number) row.get("project_id")).longValue()).isEqualTo(membership.getProjectId());
      assertThat((String) row.get("description")).isEqualTo(filter.description() + "\n\n" + marker);
      List<Map<String, Object>> conditions = jdbc.queryForList("SELECT search_criteria, condition::text AS condition,"
          + " value FROM filter_condition WHERE filter_id = ? ORDER BY id", id);
      assertThat(conditions).extracting(c -> c.get("search_criteria") + " " + c.get("value"))
          .containsExactlyElementsOf(filter.conditions().stream().map(c -> c.filteringField() + " " + c.value())
              .toList());
    }

    for (DemoDashboards.Dashboard dashboard : expected.dashboards()) {
      Long id = written.dashboardIds().get(dashboard.name());
      Map<String, Object> row = jdbc.queryForMap("SELECT d.name, d.description, o.owner FROM dashboard d "
          + "JOIN owned_entity o ON o.id = d.id WHERE d.id = ?", id);
      assertThat(row.get("name")).isEqualTo(dashboard.name());
      assertThat(row.get("owner")).isEqualTo("superadmin");
      assertThat((String) row.get("description")).isEqualTo(dashboard.description() + "\n\n" + marker);
      List<Map<String, Object>> widgets = jdbc.queryForList("SELECT dw.widget_name, dw.widget_type, dw.widget_width,"
          + " dw.widget_height, dw.widget_position_x, dw.widget_position_y, w.id, w.description, w.items_count,"
          + " o.owner FROM dashboard_widget dw JOIN widget w ON w.id = dw.widget_id JOIN owned_entity o ON o.id = w.id"
          + " WHERE dw.dashboard_id = ?", id);
      assertThat(widgets).hasSize(dashboard.widgets().size());
      for (DemoDashboards.Widget widget : dashboard.widgets()) {
        Map<String, Object> w = widgets.stream().filter(x -> widget.name().equals(x.get("widget_name"))).findFirst()
            .orElseThrow();
        assertThat(w.get("widget_type")).isEqualTo(widget.type());
        assertThat(List.of(w.get("widget_position_x"), w.get("widget_position_y"), w.get("widget_width"),
            w.get("widget_height"))).containsExactly(widget.layout().x(), widget.layout().y(), widget.layout().w(),
            widget.layout().h());
        assertThat(w.get("description")).isEqualTo(widget.description());
        assertThat(((Number) w.get("items_count")).intValue()).isEqualTo(widget.itemsCount());
        assertThat(w.get("owner")).isEqualTo("superadmin");
        Long widgetId = ((Number) w.get("id")).longValue();
        assertThat(jdbc.queryForList("SELECT f.name FROM widget_filter wf JOIN filter f ON f.id = wf.filter_id "
            + "WHERE wf.widget_id = ?", String.class, widgetId)).containsExactlyInAnyOrderElementsOf(widget.filters());
        assertThat(jdbc.queryForList("SELECT field FROM content_field WHERE id = ?", String.class, widgetId))
            .containsExactlyInAnyOrderElementsOf(DemoWidgetFields.resolve(widget.fields(), Map.of()));
      }
    }
  }

  @Test
  void markedObjectsAreAdoptedAndMissingWidgetsAdded() {
    WrittenDashboards first = dashboardWriter.write(pack.dashboards(), user, membership);
    entityManager.flush();
    Long dashboardId = first.dashboardIds().values().iterator().next();
    long widgets = count("SELECT count(*) FROM dashboard_widget dw JOIN owned_entity o ON o.id = dw.dashboard_id "
        + "WHERE o.project_id = ?");
    jdbc.update("DELETE FROM dashboard_widget WHERE dashboard_id = ? AND widget_name = ?", dashboardId,
        pack.dashboards().dashboards().getFirst().widgets().getFirst().name());
    entityManager.clear();

    WrittenDashboards second = dashboardWriter.write(pack.dashboards(), user, membership);
    entityManager.flush();

    assertThat(second.filterIds()).isEqualTo(first.filterIds());
    assertThat(second.dashboardIds()).isEqualTo(first.dashboardIds());
    assertThat(second.adopted()).containsExactlyInAnyOrderElementsOf(
        java.util.stream.Stream.concat(first.filterIds().keySet().stream(), first.dashboardIds().keySet().stream())
            .toList());
    assertThat(count("SELECT count(*) FROM dashboard_widget dw JOIN owned_entity o ON o.id = dw.dashboard_id "
        + "WHERE o.project_id = ?")).isEqualTo(widgets);
  }

  @Test
  void unmarkedNameClashIsRefusedBeforeAnythingIsWritten() {
    WrittenDashboards first = dashboardWriter.write(pack.dashboards(), user, membership);
    entityManager.flush();
    jdbc.update("UPDATE dashboard SET description = 'hand-made' WHERE id = ?",
        first.dashboardIds().values().iterator().next());
    entityManager.clear();
    long owned = count("SELECT count(*) FROM owned_entity WHERE project_id = ?");
    assertThatThrownBy(() -> dashboardWriter.write(pack.dashboards(), user, membership))
        .isInstanceOfSatisfying(ReportPortalException.class,
            e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.DEMO_DATA_CONFLICT));
    assertThat(count("SELECT count(*) FROM owned_entity WHERE project_id = ?")).isEqualTo(owned);
  }

  @Test
  void markerIsAppendedOnce() {
    assertThat(DemoWorldDashboardWriter.withMarker(" Text ", "m")).isEqualTo("Text\n\nm");
    assertThat(DemoWorldDashboardWriter.withMarker("Text\n\nm", "m")).isEqualTo("Text\n\nm");
    assertThat(DemoWorldDashboardWriter.withMarker(null, "m")).isEqualTo("m");
  }

  private long count(String sql) {
    return jdbc.queryForObject(sql, Long.class, membership.getProjectId());
  }
}
