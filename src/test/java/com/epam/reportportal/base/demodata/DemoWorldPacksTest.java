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


package com.epam.reportportal.base.demodata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.core.analyzer.config.PatternAnalysisRabbitConfiguration;
import com.epam.reportportal.base.core.analyzer.pattern.handler.proxy.ItemsPatternAnalyzeConsumer;
import com.epam.reportportal.base.core.analyzer.pattern.handler.proxy.ItemsPatternAnalyzeDto;
import com.epam.reportportal.base.demodata.world.DemoJobStatus;
import com.epam.reportportal.base.demodata.world.DemoUuids;
import com.epam.reportportal.base.demodata.world.DemoWidgetFields;
import com.epam.reportportal.base.demodata.world.model.DemoDashboards;
import com.epam.reportportal.base.demodata.world.model.DemoItem;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.demodata.world.model.DemoOrg;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/**
 * The whole bundled world, hero pack included: the world creates its three projects and writes their packs.
 * Everything is checked against the export, the hero write is timed, a hand-made object in a generated project blocks
 * the delete, and the delete brings the organization back to where it was, with a hand-made object outside the world
 * kept. One generation for all checks, since the hero pack is large. The existing-project path is covered by
 * {@link DemoWorldControllerTest}.
 */
class DemoWorldPacksTest extends DemoWorldTestSupport {

  private static final Logger LOGGER = LoggerFactory.getLogger(DemoWorldPacksTest.class);
  private static final Map<String, String> GROUP_BY_PREFIX = Map.of("pb", "product_bug", "ab", "automation_bug",
      "si", "system_issue", "nd", "no_defect", "ti", "to_investigate");
  private static final Set<String> BUILT_IN = Set.of("pb001", "ab001", "si001", "nd001", "ti001");
  private static final Duration WIDGET_TIMEOUT = Duration.ofMinutes(2);
  /**
   * Widget types the UI reads through {@code GET /v1/{projectKey}/widget/multilevel/{id}}.
   */
  private static final Set<String> MULTILEVEL = Set.of("cumulative", "topPatternTemplates", "componentHealthCheck",
      "componentHealthCheckTable");

  @Autowired
  private ItemsPatternAnalyzeConsumer patternAnalysis;

  @Test
  void worldWritesTheThreePacksAndTheDeleteBringsTheOrganizationBack() throws Exception {
    DemoOrg world = reader.org();
    assertThat(world.projects()).allMatch(DemoOrg.Project::createdByGenerator);
    Long outsideId = jdbc.queryForObject("SELECT id FROM project WHERE key = 'superadmin_personal'", Long.class);
    addHandMadeFilter(outsideId);
    long users = count("SELECT count(*) FROM users");

    DemoJobStatus done = generateMeasured();
    assertThat(done.counts()).containsEntry("packs", 3L);
    assertThat(done.notes()).isEmpty();
    assertThat(done.counts()).doesNotContainKey("users");
    assertThat(count("SELECT count(*) FROM users")).as("users after generate").isEqualTo(users);
    runPatternAnalysis();

    Map<String, Long> projectIds = new LinkedHashMap<>();
    for (DemoOrg.Project spec : world.projects()) {
      Long projectId = projectId(spec.slug());
      projectIds.put(spec.pack(), projectId);
      DemoPack pack = reader.pack(spec.pack());
      assertThat(packCounts(projectId)).as(spec.pack())
          .isEqualTo(new TreeMap<>(reader.manifest().counts().packs().get(spec.pack())));
      checkDefectStatistics(pack, projectId);
      checkWidgets(pack, projectId);
    }
    Long heroId = projectIds.get("hero");
    checkScreenshots(reader.pack("hero"), heroId);

    // a hand-made object in a generated project blocks the delete, and nothing is deleted
    addHandMadeFilter(heroId);
    long heroLaunches = count("SELECT count(*) FROM launch WHERE project_id = ?", heroId);
    mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(URL)
        .with(token(admin))).andExpect(status().isConflict());
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?", heroId)).isEqualTo(heroLaunches);
    jdbc.update("DELETE FROM filter WHERE name = 'hand-made filter' AND id IN (SELECT id FROM owned_entity "
        + "WHERE project_id = ?)", heroId);

    Instant deleteStart = Instant.now();
    DemoJobStatus deleted = deleteWorld();
    System.out.println("DEMO-WORLD-PERF delete=" + Duration.between(deleteStart, Instant.now()).toMillis() + "ms");
    assertThat(deleted.counts()).containsEntry("projects", 3L).containsEntry("existingProjects", 0L)
        .containsEntry("kept", 0L).doesNotContainKey("users");
    for (Map.Entry<String, Long> project : projectIds.entrySet()) {
      Long projectId = project.getValue();
      assertThat(count("SELECT count(*) FROM project WHERE id = ?", projectId)).as(project.getKey()).isZero();
      assertThat(packCounts(projectId)).as(project.getKey() + " after the delete")
          .allSatisfy((k, v) -> assertThat(v).as(k).isZero());
      assertThat(count("SELECT count(*) FROM tms_attachment WHERE project_id = ?", projectId)).isZero();
      assertThat(count("SELECT count(*) FROM attachment WHERE project_id = ?", projectId)).isZero();
      assertThat(count("SELECT count(*) FROM pg_matviews WHERE matviewname LIKE ?", "widget_" + projectId + "_%"))
          .as(project.getKey() + " materialized views").isZero();
    }
    assertThat(count("SELECT count(*) FROM filter f JOIN owned_entity o ON o.id = f.id WHERE o.project_id = ? "
        + "AND f.name = 'hand-made filter'", outsideId)).as("the hand-made filter outside the world").isOne();
    assertThat(count("SELECT count(*) FROM users")).as("users after delete").isEqualTo(users);
  }

  /**
   * Generates the world and logs how long each pack took and how much heap the job used.
   */
  private DemoJobStatus generateMeasured() throws Exception {
    MemoryMXBean memory = ManagementFactory.getMemoryMXBean();
    System.gc();
    long before = memory.getHeapMemoryUsage().getUsed();
    AtomicLong peak = new AtomicLong(before);
    List<String> steps = new ArrayList<>();
    List<Instant> starts = new ArrayList<>();
    Instant submitted = Instant.now();
    String body = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(URL)
        .with(token(admin))).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
    DemoJobStatus done = await(java.util.UUID.fromString(JSON.readTree(body).get("id").asString()), s -> {
      peak.accumulateAndGet(memory.getHeapMemoryUsage().getUsed(), Math::max);
      while (steps.size() < s.steps().size()) {
        steps.add(s.steps().get(steps.size()));
        starts.add(Instant.now());
      }
    });
    Instant finished = Instant.now();
    assertThat(done.state()).as(done.message()).isEqualTo(DemoJobStatus.State.DONE);
    System.gc();
    long after = memory.getHeapMemoryUsage().getUsed();
    starts.add(finished);
    StringBuilder timing = new StringBuilder();
    for (int i = 0; i < steps.size(); i++) {
      timing.append(steps.get(i)).append('=').append(Duration.between(starts.get(i), starts.get(i + 1)).toMillis())
          .append("ms ");
    }
    // the steps after "projects" come in packs of five, in the order of org.json: hero first
    long heroMs = Duration.between(starts.get(1), starts.get(6)).toMillis();
    LOGGER.warn("Demo world timing: total {} ms, hero pack {} ms; steps {}; heap used before {} MB, peak {} MB, "
            + "after {} MB", Duration.between(submitted, finished).toMillis(), heroMs, timing, before >> 20,
        peak.get() >> 20, after >> 20);
    System.out.println("DEMO-WORLD-PERF total=" + Duration.between(submitted, finished).toMillis() + "ms hero="
        + heroMs + "ms steps: " + timing + "heapBefore=" + (before >> 20) + "MB heapPeak=" + (peak.get() >> 20)
        + "MB heapAfter=" + (after >> 20) + "MB");
    return done;
  }

  /**
   * The message bus is a mock here: the pattern analysis the packs asked for is run the way its queue consumer runs it,
   * so that the pattern widgets have their matches.
   */
  private void runPatternAnalysis() {
    ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
    verify(messageBus, atLeastOnce()).publish(eq(PatternAnalysisRabbitConfiguration.PATTERN_ANALYSIS), anyString(),
        sent.capture());
    sent.getAllValues().forEach(dto -> patternAnalysis.handleEvent((ItemsPatternAnalyzeDto) dto));
  }

  /**
   * The project's demo data counted the way the manifest counts it.
   */
  private Map<String, Long> packCounts(Long projectId) {
    String launches = "SELECT id FROM launch WHERE project_id = ? AND uuid LIKE '" + DemoUuids.PREFIX + "-%' "
        + "AND test_plan_id IS NULL";
    // retries have no launch id; they hang on their latest try
    String launchItems = "SELECT item_id FROM test_item WHERE launch_id IN (" + launches + ")";
    String items = "SELECT item_id FROM test_item WHERE item_id IN (" + launchItems + ") OR retry_of IN ("
        + launchItems + ")";
    Map<String, Long> counts = new TreeMap<>();
    counts.put("launches", count("SELECT count(*) FROM (" + launches + ") l", projectId));
    counts.put("items", count("SELECT count(*) FROM (" + items + ") i", projectId, projectId));
    counts.put("tests", count("SELECT count(*) FROM test_item WHERE type = 'STEP' AND has_stats AND item_id IN ("
        + items + ")", projectId, projectId));
    counts.put("nested steps", count("SELECT count(*) FROM test_item WHERE NOT has_stats AND item_id IN ("
        + items + ")", projectId, projectId));
    counts.put("logs", count("SELECT count(*) FROM log WHERE item_id IN (" + items + ")", projectId, projectId));
    counts.put("attachments", count("SELECT count(*) FROM log WHERE attachment_id IS NOT NULL AND item_id IN ("
        + items + ")", projectId, projectId));
    counts.put("cases", count("SELECT count(*) FROM tms_test_case WHERE project_id = ?", projectId));
    counts.put("steps", count("SELECT count(*) FROM tms_step s JOIN tms_manual_scenario ms "
        + "ON ms.id = s.steps_manual_scenario_id JOIN tms_test_case_version v "
        + "ON v.id = ms.test_case_version_id JOIN tms_test_case c ON c.id = v.test_case_id "
        + "WHERE c.project_id = ?", projectId));
    counts.put("folders", count("SELECT count(*) FROM tms_test_folder WHERE project_id = ?", projectId));
    counts.put("milestones", count("SELECT count(*) FROM tms_milestone WHERE project_id = ?", projectId));
    counts.put("plans", count("SELECT count(*) FROM tms_test_plan WHERE project_id = ?", projectId));
    counts.put("runs", count("SELECT count(*) FROM launch WHERE project_id = ? AND test_plan_id IS NOT NULL",
        projectId));
    counts.put("executions", count("SELECT count(*) FROM tms_test_case_execution e JOIN launch l "
        + "ON l.id = e.launch_id WHERE l.project_id = ?", projectId));
    counts.put("filters", count("SELECT count(*) FROM filter f JOIN owned_entity o ON o.id = f.id "
        + "WHERE o.project_id = ? AND f.description LIKE '%managed-by: rp_dashboards'", projectId));
    counts.put("dashboards", count("SELECT count(*) FROM dashboard d JOIN owned_entity o ON o.id = d.id "
        + "WHERE o.project_id = ? AND d.description LIKE '%managed-by: rp_dashboards'", projectId));
    counts.put("widgets", count("SELECT count(*) FROM widget w JOIN owned_entity o ON o.id = w.id "
        + "WHERE o.project_id = ?", projectId));
    counts.put("patterns", count("SELECT count(*) FROM pattern_template WHERE project_id = ?", projectId));
    counts.put("defect subtypes", count("SELECT count(*) FROM issue_type t JOIN issue_type_project p "
        + "ON p.issue_type_id = t.id WHERE p.project_id = ? AND t.locator NOT IN ('pb001', 'ab001', 'si001', "
        + "'nd001', 'ti001')", projectId));
    return counts;
  }

  /**
   * Launch statistics per defect type equal what the export decides: the failed latest tries with statistics, under
   * their issue type, or To Investigate without one.
   */
  private void checkDefectStatistics(DemoPack pack, Long projectId) {
    String projectKey = jdbc.queryForObject("SELECT key FROM project WHERE id = ?", String.class, projectId);
    Map<String, String> subtypes = new HashMap<>();
    jdbc.queryForList("SELECT t.issue_name AS long_name, t.locator FROM issue_type t JOIN issue_type_project p "
            + "ON p.issue_type_id = t.id WHERE p.project_id = ?", projectId)
        .forEach(r -> subtypes.put((String) r.get("long_name"), (String) r.get("locator")));
    for (DemoLaunchFile file : reader.launches(pack).toList()) {
      Set<String> earlierTries = file.items().stream().map(DemoItem::retryOf).filter(Objects::nonNull)
          .collect(Collectors.toSet());
      Map<String, Long> expected = new TreeMap<>();
      for (DemoItem item : file.items()) {
        if (!item.hasStats() || !"failed".equals(item.status()) || earlierTries.contains(item.ref())
            || item.issue() != null && "NOT_ISSUE".equals(item.issue().type())) {
          continue;
        }
        String type = item.issue() == null ? "ti001" : item.issue().type();
        String locator = type.startsWith("subtype:") ? subtypes.get(type.substring("subtype:".length())) : type;
        assertThat(locator).as(file.ref() + " " + item.ref() + " " + type).isNotNull();
        expected.merge("statistics$defects$" + GROUP_BY_PREFIX.get(locator.substring(0, 2)) + "$" + locator, 1L,
            Long::sum);
      }
      Long launchId = jdbc.queryForObject("SELECT id FROM launch WHERE uuid = ?", Long.class,
          DemoUuids.launchUuid(projectKey, file.name(), file.build()));
      Map<String, Long> actual = new TreeMap<>();
      jdbc.queryForList("SELECT f.name, s.s_counter FROM launch_statistics s JOIN statistics_field f "
              + "ON f.sf_id = s.statistics_field_id WHERE s.launch_id = ? AND f.name LIKE 'statistics$defects$%' "
              + "AND f.name NOT LIKE '%$total' AND s.s_counter > 0", launchId)
          .forEach(r -> actual.put((String) r.get("name"), ((Number) r.get("s_counter")).longValue()));
      assertThat(actual).as(pack.name() + " " + file.ref() + " defects per type").isEqualTo(expected);
    }
  }

  /**
   * Every widget is stored as exported and shows content through the API; the materialized ones (cumulative) build
   * their view on the first request.
   */
  private void checkWidgets(DemoPack pack, Long projectId) throws Exception {
    String projectKey = jdbc.queryForObject("SELECT key FROM project WHERE id = ?", String.class, projectId);
    Map<String, Map<String, String>> subtypes = new HashMap<>();
    jdbc.queryForList("SELECT lower(g.issue_group::text) AS grp, t.issue_name AS long_name, t.locator "
            + "FROM issue_type t JOIN issue_group g ON g.issue_group_id = t.issue_group_id JOIN issue_type_project p "
            + "ON p.issue_type_id = t.id WHERE p.project_id = ?", projectId)
        .forEach(r -> subtypes.computeIfAbsent((String) r.get("grp"), g -> new HashMap<>())
            .put((String) r.get("long_name"), (String) r.get("locator")));
    Set<String> types = new java.util.TreeSet<>();
    for (DemoDashboards.Dashboard dashboard : pack.dashboards().dashboards()) {
      Long dashboardId = jdbc.queryForObject("SELECT d.id FROM dashboard d JOIN owned_entity o ON o.id = d.id "
          + "WHERE o.project_id = ? AND d.name = ?", Long.class, projectId, dashboard.name());
      for (DemoDashboards.Widget widget : dashboard.widgets()) {
        String where = pack.name() + " / " + dashboard.name() + " / " + widget.name();
        Long widgetId = jdbc.queryForObject("SELECT widget_id FROM dashboard_widget WHERE dashboard_id = ? "
            + "AND widget_name = ?", Long.class, dashboardId, widget.name());
        JsonNode resource = widget(projectKey, widgetId, widget.type(), where);
        assertThat(resource.get("widgetType").asString()).as(where).isEqualTo(widget.type());
        JsonNode parameters = resource.get("contentParameters");
        assertThat(parameters.get("itemsCount").asInt()).as(where)
            .isEqualTo(widget.itemsCount() == null ? 0 : widget.itemsCount());
        List<String> fields = new ArrayList<>();
        parameters.get("contentFields").forEach(f -> fields.add(f.asString()));
        assertThat(fields).as(where).containsExactlyInAnyOrderElementsOf(DemoWidgetFields.resolve(widget.fields(),
            subtypes));
        List<String> filters = new ArrayList<>();
        resource.path("appliedFilters").forEach(f -> filters.add(f.get("name").asString()));
        assertThat(filters).as(where).containsExactlyInAnyOrderElementsOf(widget.filters());
        if (widget.options() != null) {
          widget.options().keySet().forEach(k -> assertThat(parameters.get("widgetOptions").has(k)).as(where + " " + k)
              .isTrue());
        }
        if (!widget.allowEmpty()) {
          JsonNode content = "cumulative".equals(widget.type()) ? materialized(projectKey, widgetId, where)
              : resource.get("content");
          assertThat(content).as(where + " content").isNotNull();
          assertThat(content.isEmpty()).as(where + " content is empty").isFalse();
        }
        if ("cumulative".equals(widget.type())) {
          materialized(projectKey, widgetId, where);
          assertThat(count("SELECT count(*) FROM pg_matviews WHERE matviewname = ?", "widget_" + projectId + "_"
              + widgetId)).as(where + " view").isOne();
        }
        types.add(widget.type());
      }
    }
    LOGGER.warn("Demo pack {}: widget types checked {}", pack.name(), types);
  }

  private JsonNode widget(String projectKey, Long widgetId, String type, String where) throws Exception {
    String path = "/v1/" + projectKey + "/widget/" + (MULTILEVEL.contains(type) ? "multilevel/" : "") + widgetId;
    var response = mockMvc.perform(get(path).with(token(admin))).andReturn().getResponse();
    assertThat(response.getStatus()).as(where + ": " + response.getContentAsString()).isEqualTo(200);
    return JSON.readTree(response.getContentAsString());
  }

  /**
   * The first request starts building the view; the content comes once it is ready.
   */
  private JsonNode materialized(String projectKey, Long widgetId, String where) throws Exception {
    Instant deadline = Instant.now().plus(WIDGET_TIMEOUT);
    JsonNode resource = widget(projectKey, widgetId, "cumulative", where);
    while (Instant.now().isBefore(deadline)) {
      JsonNode content = resource.get("content");
      String state = resource.path("contentParameters").path("widgetOptions").path("state").asString("");
      if ("ready".equalsIgnoreCase(state) && content != null && !content.isEmpty()) {
        return content;
      }
      assertThat(state).as(where + " state").isNotEqualToIgnoringCase("failed");
      Thread.sleep(500);
      resource = widget(projectKey, widgetId, "cumulative", where);
    }
    throw new AssertionError(where + ": the materialized view was not ready in " + WIDGET_TIMEOUT + ": " + resource);
  }

  /**
   * Results with a screenshot carry it in their execution comment, uploaded as a TMS attachment of the project.
   */
  private void checkScreenshots(DemoPack pack, Long projectId) {
    List<DemoTms.Result> withScreenshot = pack.tms().runs().stream().flatMap(r -> r.results().stream())
        .filter(r -> r.screenshot() != null).toList();
    assertThat(withScreenshot).isNotEmpty();
    List<Map<String, Object>> rows = jdbc.queryForList("SELECT a.file_name, a.expires_at, c.comment "
        + "FROM tms_test_case_execution_comment_attachment ca JOIN tms_attachment a ON a.id = ca.attachment_id "
        + "JOIN tms_test_case_execution_comment c ON c.id = ca.execution_comment_id "
        + "JOIN tms_test_case_execution e ON e.id = c.execution_id JOIN launch l ON l.id = e.launch_id "
        + "WHERE l.project_id = ? ORDER BY c.comment", projectId);
    assertThat(rows).hasSize(withScreenshot.size());
    assertThat(rows).allSatisfy(r -> assertThat(r.get("expires_at")).isNull());
    assertThat(rows).extracting(r -> r.get("file_name")).containsExactlyInAnyOrderElementsOf(withScreenshot.stream()
        .map(r -> r.screenshot().substring(r.screenshot().indexOf('-') + 1)).toList());
    assertThat(rows).extracting(r -> (String) r.get("comment")).containsExactlyInAnyOrderElementsOf(withScreenshot
        .stream().map(DemoTms.Result::comment).toList());
  }
}
