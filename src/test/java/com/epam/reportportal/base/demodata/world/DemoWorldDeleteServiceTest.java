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

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.dashboard.CreateDashboardHandler;
import com.epam.reportportal.base.core.filter.UpdateUserFilterHandler;
import com.epam.reportportal.base.demodata.world.DemoWorldDeleteService.DeleteResult;
import com.epam.reportportal.base.demodata.world.DemoWorldSettingsWriter.AppliedSettings;
import com.epam.reportportal.base.demodata.world.model.DemoAttribute;
import com.epam.reportportal.base.demodata.world.model.DemoIssue;
import com.epam.reportportal.base.demodata.world.model.DemoItem;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoPackSettings;
import com.epam.reportportal.base.demodata.world.model.DemoTicket;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.model.dashboard.CreateDashboardRQ;
import com.epam.reportportal.base.model.filter.Order;
import com.epam.reportportal.base.model.filter.UpdateUserFilterRQ;
import com.epam.reportportal.base.model.filter.UserFilterCondition;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Generates the start pack (with two extra defect sub-types), adds foreign objects, deletes the pack and checks that
 * exactly the pack's objects are gone.
 */
class DemoWorldDeleteServiceTest extends BaseMvcTest {

  private static final String PROJECT_KEY = "superadmin_personal";
  private static final String USED = "Env Down";
  private static final String UNUSED = "Unused Type";

  @Autowired
  private DemoWorldSettingsWriter settingsWriter;

  @Autowired
  private DemoWorldLaunchService launchService;

  @Autowired
  private DemoWorldDashboardWriter dashboardWriter;

  @Autowired
  private DemoWorldDeleteService deleteService;

  @Autowired
  private UpdateUserFilterHandler filterHandler;

  @Autowired
  private CreateDashboardHandler dashboardHandler;

  @Autowired
  private ProjectExtractor projectExtractor;

  @Autowired
  private JdbcTemplate jdbc;

  @PersistenceContext
  private EntityManager entityManager;

  private final DemoWorldReader reader =
      new DemoWorldReader(JsonMapper.builder().build(), new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);

  private DemoPack pack;
  private DemoClock clock;
  private MembershipDetails membership;
  private ReportPortalUser user;

  @BeforeEach
  void setUp() {
    DemoPack start = reader.pack("start");
    DemoPackSettings settings = new DemoPackSettings(start.settings().projectAttributes(),
        List.of(new DemoPackSettings.DefectType("system_issue", USED, "ENVD", "#1565c0"),
            new DemoPackSettings.DefectType("product_bug", UNUSED, "UNUS", "#b71c1c")),
        start.settings().patterns());
    pack = new DemoPack(start.name(), settings, start.dashboards(), start.tms(), start.launchFiles());
    clock = DemoClock.of(Instant.parse("2026-12-24T08:00:00Z"), reader.calendar());
    membership = projectExtractor.extractProjectDetailsAdmin(PROJECT_KEY);
    user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER,
        ProjectRole.EDITOR, membership.getProjectId());
  }

  @Test
  void deletesExactlyThePackAndCanGenerateAgain() {
    AppliedSettings applied = generate();
    List<Long> packLaunches = jdbc.queryForList("SELECT id FROM launch WHERE project_id = ? AND uuid LIKE ?",
        Long.class, membership.getProjectId(), DemoUuids.PREFIX + "-%");
    long foreignLaunch = foreignLaunchUsing(applied);
    long foreignFilter = foreignFilter();
    long foreignDashboard = foreignDashboard();
    long attachments = count("SELECT count(*) FROM attachment WHERE project_id = ?");
    long queued = jdbc.queryForObject("SELECT count(*) FROM attachment_deletion", Long.class);
    assertThat(attachments).isPositive();
    entityManager.flush();
    // a pattern match on a pack item does not keep the rule
    jdbc.update("INSERT INTO pattern_template_test_item (pattern_id, item_id) SELECT p.id, min(ti.item_id) "
        + "FROM pattern_template p, test_item ti WHERE p.project_id = ? AND ti.launch_id = ? GROUP BY p.id",
        membership.getProjectId(), packLaunches.getFirst());

    DeleteResult result = deleteService.delete(pack, user, membership);
    entityManager.flush();
    entityManager.clear();

    assertThat(result.launches()).isEqualTo(packLaunches.size());
    assertThat(result.dashboards()).isEqualTo(pack.dashboards().dashboards().size());
    assertThat(result.filters()).isEqualTo(pack.dashboards().filters().size());
    assertThat(result.patterns()).isEqualTo(pack.settings().patterns().size());
    assertThat(result.subtypes()).isOne();
    assertThat(result.kept()).singleElement().asString().contains(USED);

    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ? AND uuid LIKE '" + DemoUuids.PREFIX + "-%'"))
        .isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM launch WHERE id = ?", Long.class, foreignLaunch)).isOne();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM filter WHERE id = ?", Long.class, foreignFilter)).isOne();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM dashboard WHERE id = ?", Long.class, foreignDashboard))
        .isOne();
    String marker = reader.org().markers().dashboardsAndFilters();
    assertThat(count("SELECT count(*) FROM filter f JOIN owned_entity o ON o.id = f.id WHERE o.project_id = ? "
        + "AND f.description LIKE '%" + marker + "%'")).isZero();
    assertThat(count("SELECT count(*) FROM dashboard d JOIN owned_entity o ON o.id = d.id WHERE o.project_id = ? "
        + "AND d.description LIKE '%" + marker + "%'")).isZero();
    assertThat(count("SELECT count(*) FROM attachment WHERE project_id = ?")).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM attachment_deletion", Long.class))
        .isEqualTo(queued + attachments);
    assertThat(count("SELECT count(*) FROM pattern_template WHERE project_id = ?")).isZero();
    assertThat(subtypes()).containsExactly(USED);
    List<String> keys = reader.tickets().stream().map(DemoTicket::key).toList();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM ticket WHERE ticket_id = ANY(?)", Long.class,
        (Object) keys.toArray(String[]::new))).isZero();

    DeleteResult again = deleteService.delete(pack, user, membership);
    assertThat(again.isEmpty()).isTrue();

    generate();
    entityManager.flush();
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ? AND uuid LIKE '" + DemoUuids.PREFIX + "-%'"))
        .isEqualTo(packLaunches.size());
  }

  @Test
  void patternRuleThatMatchesAForeignItemIsKept() {
    AppliedSettings applied = generate();
    long foreignLaunch = foreignLaunchUsing(applied);
    Long itemId = jdbc.queryForObject("SELECT min(item_id) FROM test_item WHERE launch_id = ?", Long.class,
        foreignLaunch);
    Long patternId = jdbc.queryForObject("SELECT id FROM pattern_template WHERE project_id = ?", Long.class,
        membership.getProjectId());
    jdbc.update("INSERT INTO pattern_template_test_item (pattern_id, item_id) VALUES (?, ?)", patternId, itemId);

    DeleteResult result = deleteService.delete(pack, user, membership);
    assertThat(result.patterns()).isZero();
    assertThat(result.kept()).anyMatch(k -> k.startsWith("pattern rule"));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM pattern_template WHERE id = ?", Long.class, patternId))
        .isOne();
  }

  private AppliedSettings generate() {
    AppliedSettings applied = settingsWriter.apply(pack.settings(), user, membership);
    launchService.writeLaunches(pack, clock, UnaryOperator.identity(), applied, user, membership);
    dashboardWriter.write(pack.dashboards(), user, membership);
    return applied;
  }

  /**
   * An unmarked launch whose failed item is decided as the pack's {@value #USED} sub-type.
   */
  private long foreignLaunchUsing(AppliedSettings applied) {
    DemoItem suite = new DemoItem("i0", null, "SUITE", "Suite", null, List.of(), true, false, null, null, null, null,
        1_000, 5_000, null, List.of());
    DemoItem step = new DemoItem("i1", "i0", "STEP", "Step", null, List.of(), true, false, null, null, null,
        "failed", 2_000, 3_000, new DemoIssue("subtype:" + USED, "mine", List.of()), List.of());
    DemoLaunchFile file = new DemoLaunchFile("launch:x/y/z", "y", "My own launch", "DEFAULT", null, null,
        List.of(new DemoAttribute("build", "own-1", false)), 0, 6_000, List.of(suite, step));
    List<Long> ids = new ArrayList<>();
    launchService.writeLaunch(file, new DemoWorldLaunchService.PackRun(clock, UnaryOperator.identity(), applied,
        Map.of(), user, membership), ids);
    entityManager.flush();
    jdbc.update("UPDATE launch SET uuid = ? WHERE id = ?", UUID.randomUUID().toString(), ids.getFirst());
    entityManager.clear();
    return ids.getFirst();
  }

  private long foreignFilter() {
    UpdateUserFilterRQ rq = new UpdateUserFilterRQ();
    rq.setName("my nightly");
    rq.setDescription("hand-made");
    rq.setObjectType("launch");
    LinkedHashSet<UserFilterCondition> conditions = new LinkedHashSet<>();
    conditions.add(new UserFilterCondition("name", "cnt", "API"));
    rq.setConditions(conditions);
    Order order = new Order();
    order.setSortingColumnName("startTime");
    order.setIsAsc(false);
    rq.setOrders(List.of(order));
    return filterHandler.createFilter(rq, PROJECT_KEY, user).getId();
  }

  private long foreignDashboard() {
    CreateDashboardRQ rq = new CreateDashboardRQ();
    rq.setName("My dashboard");
    rq.setDescription("hand-made");
    return dashboardHandler.createDashboard(membership, rq, user).getId();
  }

  private List<String> subtypes() {
    return jdbc.queryForList("SELECT t.issue_name FROM issue_type t JOIN issue_type_project p ON p.issue_type_id = t.id"
        + " WHERE p.project_id = ? AND t.issue_name IN (?, ?)", String.class, membership.getProjectId(), USED, UNUSED);
  }

  private long count(String sql) {
    return jdbc.queryForObject(sql, Long.class, membership.getProjectId());
  }
}
