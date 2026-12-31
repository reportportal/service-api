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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.analyzer.config.PatternAnalysisRabbitConfiguration;
import com.epam.reportportal.base.core.analyzer.pattern.handler.proxy.ItemsPatternAnalyzeDto;
import com.epam.reportportal.base.core.events.domain.LaunchFinishedEvent;
import com.epam.reportportal.base.demodata.world.DemoWorldSettingsWriter.AppliedSettings;
import com.epam.reportportal.base.demodata.world.model.DemoAttribute;
import com.epam.reportportal.base.demodata.world.model.DemoIssue;
import com.epam.reportportal.base.demodata.world.model.DemoItem;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoPackSettings;
import com.epam.reportportal.base.demodata.world.model.DemoTicket;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.ProjectAttributeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pack settings, defect decisions and the explicit pattern analysis, checked against the export: the parts of
 * {@code export_world.py compare} that cover defect sub-types, pattern rules, and per item the defect type, comment,
 * tickets and {@code autoAnalyzed=false}.
 */
class DemoWorldDecisionsTest extends BaseMvcTest {

  private static final String PROJECT_KEY = "superadmin_personal";

  @Autowired
  private DemoWorldSettingsWriter settingsWriter;

  @Autowired
  private DemoWorldLaunchService launchService;

  @Autowired
  private ProjectExtractor projectExtractor;

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private ApplicationEvents applicationEvents;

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
    pack = reader.pack("start");
    clock = DemoClock.of(Instant.parse("2026-12-24T08:00:00Z"), reader.calendar());
    membership = projectExtractor.extractProjectDetailsAdmin(PROJECT_KEY);
    user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER,
        ProjectRole.EDITOR, membership.getProjectId());
  }

  @Test
  void appliesPackSettingsWithoutTouchingAutoAnalysis() {
    String autoAnalysisBefore = attribute(ProjectAttributeEnum.AUTO_ANALYZER_ENABLED);
    AppliedSettings applied = settingsWriter.apply(pack.settings(), user, membership);
    entityManager.flush();

    assertThat(applied.patternAnalysis()).isTrue();
    assertThat(attribute(ProjectAttributeEnum.AUTO_PATTERN_ANALYZER_ENABLED)).isEqualTo("true");
    assertThat(attribute(ProjectAttributeEnum.AUTO_ANALYZER_ENABLED)).isEqualTo(autoAnalysisBefore);
    for (DemoPackSettings.Pattern pattern : pack.settings().patterns()) {
      assertThat(jdbc.queryForList("SELECT value FROM pattern_template WHERE project_id = ? AND name = ? "
              + "AND type = ? AND enabled = ?", String.class, membership.getProjectId(),
          pattern.name(), pattern.type(), pattern.enabled())).containsExactly(pattern.value());
    }

    long patterns = count("SELECT count(*) FROM pattern_template WHERE project_id = ?");
    settingsWriter.apply(pack.settings(), user, membership);
    entityManager.flush();
    assertThat(count("SELECT count(*) FROM pattern_template WHERE project_id = ?")).isEqualTo(patterns);
  }

  @Test
  void autoAnalysisSettingOfAPackIsIgnored() {
    String before = attribute(ProjectAttributeEnum.AUTO_ANALYZER_ENABLED);
    String opposite = String.valueOf(!Boolean.parseBoolean(before));
    settingsWriter.apply(new DemoPackSettings(Map.of(ProjectAttributeEnum.AUTO_ANALYZER_ENABLED.getAttribute(),
        opposite), List.of(), List.of()), user, membership);
    entityManager.flush();
    assertThat(attribute(ProjectAttributeEnum.AUTO_ANALYZER_ENABLED)).isEqualTo(before);
  }

  @Test
  void decisionsAreWrittenOnceAfterThePatternAnalysis() {
    AppliedSettings applied = settingsWriter.apply(pack.settings(), user, membership);
    List<Long> ids = launchService.writeLaunches(pack, clock, UnaryOperator.identity(), applied, user, membership);
    entityManager.flush();

    List<DemoLaunchFile> files = reader.launches(pack).toList();
    Set<Long> failedItems = new HashSet<>();
    for (int n = 0; n < files.size(); n++) {
      DemoLaunchFile file = files.get(n);
      List<DemoItem> expected = file.items().stream().filter(i -> i.hasStats() && "failed".equals(i.status()))
          .toList();
      List<Map<String, Object>> rows = jdbc.queryForList("SELECT ti.item_id, t.locator, i.issue_description, "
          + "i.auto_analyzed, (SELECT string_agg(tk.ticket_id, ',' ORDER BY tk.ticket_id) FROM issue_ticket it "
          + "JOIN ticket tk ON tk.id = it.ticket_id WHERE it.issue_id = i.issue_id) AS tickets "
          + "FROM test_item ti JOIN test_item_results r ON r.result_id = ti.item_id "
          + "JOIN issue i ON i.issue_id = ti.item_id JOIN issue_type t ON t.id = i.issue_type "
          + "WHERE ti.launch_id = ? AND r.status = 'FAILED' AND ti.has_stats ORDER BY ti.item_id", ids.get(n));
      assertThat(rows).as(file.ref()).hasSize(expected.size());
      for (int i = 0; i < rows.size(); i++) {
        DemoItem item = expected.get(i);
        Map<String, Object> row = rows.get(i);
        DemoIssue issue = item.issue();
        String where = file.ref() + " " + item.ref();
        assertThat(row.get("locator")).as(where).isEqualTo(issue == null ? "ti001" : applied.locator(issue.type()));
        assertThat(row.get("auto_analyzed")).as(where).isEqualTo(false);
        if (issue != null) {
          assertThat((String) row.get("issue_description")).as(where).isEqualTo(issue.comment());
          assertThat(row.get("tickets")).as(where).isEqualTo(issue.tickets().isEmpty() ? null
              : issue.tickets().stream().sorted().collect(Collectors.joining(",")));
        }
        failedItems.add(((Number) row.get("item_id")).longValue());
      }
      assertThat(defectStatistics(ids.get(n))).as(file.ref() + " defects per type")
          .isEqualTo(expectedDefects(expected, applied));
    }
    assertThat(count("SELECT count(*) FROM issue i JOIN test_item ti ON ti.item_id = i.issue_id "
        + "JOIN launch l ON l.id = ti.launch_id WHERE l.project_id = ? AND i.auto_analyzed")).isZero();

    // pattern analysis was sent for every failed item while it was still To Investigate
    ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
    verify(messageBus, atLeastOnce()).publish(eq(PatternAnalysisRabbitConfiguration.PATTERN_ANALYSIS), anyString(),
        sent.capture());
    Set<Long> analysed = sent.getAllValues().stream().map(o -> ((ItemsPatternAnalyzeDto) o).getItemIds())
        .flatMap(List::stream).collect(Collectors.toSet());
    assertThat(analysed).isEqualTo(failedItems);
    assertThat(applicationEvents.stream(LaunchFinishedEvent.class)).isEmpty();
  }

  @Test
  void subtypeDecisionWithTicket() {
    DemoPackSettings.DefectType environment = new DemoPackSettings.DefectType("system_issue", "Environment Down",
        "ENV", "#1565c0");
    AppliedSettings applied = settingsWriter.apply(new DemoPackSettings(Map.of(), List.of(environment), List.of()),
        user, membership);
    String locator = applied.locator("subtype:Environment Down");
    assertThat(locator).startsWith("si_");

    DemoTicket ticket = reader.tickets().getFirst();
    DemoItem suite = new DemoItem("i0", null, "SUITE", "Suite", null, List.of(), true, false, null, null, null, null,
        1_000, 5_000, null, List.of());
    DemoItem step = new DemoItem("i1", "i0", "STEP", "Step", null, List.of(), true, false, null, null, null,
        "failed", 2_000, 3_000, new DemoIssue("subtype:Environment Down", "Env was down", List.of(ticket.key())),
        List.of());
    DemoLaunchFile file = new DemoLaunchFile("launch:test/s/1", "s", "Synthetic", "DEFAULT", null, null,
        List.of(new DemoAttribute("build", "b1", false)), 0, 6_000, List.of(suite, step));
    launchService.writeLaunch(file, new DemoWorldLaunchService.PackRun(clock, UnaryOperator.identity(), applied,
        Map.of(ticket.key(), ticket), user, membership), new ArrayList<>());
    entityManager.flush();

    Map<String, Object> row = jdbc.queryForMap("SELECT t.locator, i.issue_description, tk.ticket_id, tk.url, "
        + "tk.bts_url, tk.bts_project FROM test_item ti JOIN issue i ON i.issue_id = ti.item_id "
        + "JOIN issue_type t ON t.id = i.issue_type JOIN issue_ticket it ON it.issue_id = i.issue_id "
        + "JOIN ticket tk ON tk.id = it.ticket_id WHERE ti.name = 'Step' AND ti.launch_id = "
        + "(SELECT id FROM launch WHERE uuid = ?)", DemoUuids.launchUuid(PROJECT_KEY, "Synthetic", "b1"));
    assertThat(row.get("locator")).isEqualTo(locator);
    assertThat(row.get("issue_description")).isEqualTo("Env was down");
    assertThat(row.get("ticket_id")).isEqualTo(ticket.key());
    assertThat(row.get("url")).isEqualTo(ticket.url());
    assertThat((String) row.get("bts_url")).isEqualTo(ticket.url().substring(0, ticket.url().indexOf('/', 8)));
    assertThat(row.get("bts_project")).isEqualTo(ticket.key().substring(0, ticket.key().lastIndexOf('-')));

    AppliedSettings again = settingsWriter.apply(new DemoPackSettings(Map.of(), List.of(environment), List.of()),
        user, membership);
    assertThat(again.locator("subtype:Environment Down")).isEqualTo(locator);
  }

  private static final Map<String, String> GROUP_BY_PREFIX = Map.of("pb", "product_bug", "ab", "automation_bug",
      "si", "system_issue", "nd", "no_defect", "ti", "to_investigate");

  /**
   * Launch statistics per defect sub-type, as {@code compare} reads them (non-zero counters only).
   */
  private Map<String, Long> defectStatistics(Long launchId) {
    Map<String, Long> result = new java.util.TreeMap<>();
    jdbc.queryForList("SELECT f.name, s.s_counter FROM launch_statistics s JOIN statistics_field f "
        + "ON f.sf_id = s.statistics_field_id WHERE s.launch_id = ? AND f.name LIKE 'statistics$defects$%' "
        + "AND f.name NOT LIKE '%$total' AND s.s_counter > 0", launchId)
        .forEach(r -> result.put((String) r.get("name"), ((Number) r.get("s_counter")).longValue()));
    return result;
  }

  private static Map<String, Long> expectedDefects(List<DemoItem> failed, AppliedSettings applied) {
    Map<String, Long> result = new java.util.TreeMap<>();
    for (DemoItem item : failed) {
      String locator = item.issue() == null ? "ti001" : applied.locator(item.issue().type());
      result.merge("statistics$defects$" + GROUP_BY_PREFIX.get(locator.substring(0, 2)) + "$" + locator, 1L,
          Long::sum);
    }
    return result;
  }

  @Test
  void trackerFieldsOfTheRegistryWinOverTheDerivedOnes() {
    DemoTicket derived = new DemoTicket("AUTO-1260", "t", "https://jira.example.com/browse/AUTO-1260", List.of(),
        "N1", null, List.of(), null, null);
    assertThat(DemoWorldDecisionWriter.link(derived).getBtsUrl()).isEqualTo("https://jira.example.com");
    assertThat(DemoWorldDecisionWriter.link(derived).getBtsProject()).isEqualTo("AUTO");
    DemoTicket exported = new DemoTicket("AUTO-1260", "t", "https://jira.example.com/browse/AUTO-1260", List.of(),
        "N1", null, List.of(), "https://jira.example.com/", "BUG");
    assertThat(DemoWorldDecisionWriter.link(exported).getBtsUrl()).isEqualTo("https://jira.example.com/");
    assertThat(DemoWorldDecisionWriter.link(exported).getBtsProject()).isEqualTo("BUG");
  }

  private String attribute(ProjectAttributeEnum attribute) {
    List<String> values = jdbc.queryForList("SELECT pa.value FROM project_attribute pa JOIN attribute a "
        + "ON a.id = pa.attribute_id WHERE pa.project_id = ? AND a.name = ?", String.class,
        membership.getProjectId(), attribute.getAttribute());
    return values.isEmpty() ? attribute.getDefaultValue() : values.getFirst();
  }

  private long count(String sql) {
    return jdbc.queryForObject(sql, Long.class, membership.getProjectId());
  }
}
