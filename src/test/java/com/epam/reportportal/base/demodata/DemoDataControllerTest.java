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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.core.events.domain.LaunchFinishedEvent;
import com.epam.reportportal.base.demodata.world.DemoClock;
import com.epam.reportportal.base.demodata.world.DemoNames;
import com.epam.reportportal.base.demodata.world.DemoUuids;
import com.epam.reportportal.base.demodata.world.DemoWorldGenerator;
import com.epam.reportportal.base.demodata.world.DemoWorldJobs;
import com.epam.reportportal.base.infrastructure.model.ValidationConstraints;
import com.epam.reportportal.base.demodata.world.DemoWorldReader;
import com.epam.reportportal.base.demodata.world.DemoWorldTmsService;
import com.epam.reportportal.base.demodata.world.model.DemoItem;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The per-project demo data endpoints with the start pack of the demo world, called with real tokens of the
 * organization samples: a project EDITOR, an organization MANAGER and a project VIEWER of
 * {@code internal-org1.test-project-1}, where auto-analysis is switched on.
 */
@Sql({"/db/organization/full_organization_samples.sql", "/db/demodata/demo-project.sql"})
class DemoDataControllerTest extends BaseMvcTest {

  private static final String PROJECT_KEY = "internal-org1.test-project-1";
  private static final long PROJECT_ID = 301L;
  private static final String URL = "/v1/demo/" + PROJECT_KEY;
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired
  private JdbcTemplate jdbc;

  @Autowired
  private ApplicationEvents applicationEvents;

  @Autowired
  private DemoWorldGenerator generator;

  @Autowired
  private DemoWorldJobs jobs;

  @PersistenceContext
  private EntityManager entityManager;

  private final DemoWorldReader reader =
      new DemoWorldReader(JsonMapper.builder().build(), new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);

  @Test
  void editorGeneratesTheStartPack() throws Exception {
    JsonNode body = body(generate(editorToken).andExpect(status().isOk()));

    Map<String, Long> counts = reader.manifest().counts().packs().get("start");
    assertThat(body.get("launchIds")).hasSize(counts.get("launches").intValue());
    assertThat(body.get("dashboardId").asLong()).isPositive();
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ? AND uuid LIKE '" + DemoUuids.PREFIX
        + "-%' AND test_plan_id IS NULL")).isEqualTo(counts.get("launches"));
    assertThat(count("SELECT count(*) FROM test_item ti JOIN launch l ON l.id = ti.launch_id WHERE l.project_id = ? "
        + "AND l.test_plan_id IS NULL")).isEqualTo(counts.get("items"));
    assertThat(count("SELECT count(*) FROM log l JOIN test_item ti ON ti.item_id = l.item_id JOIN launch la "
        + "ON la.id = ti.launch_id WHERE la.project_id = ? AND la.test_plan_id IS NULL")).isEqualTo(counts.get("logs"));
    assertThat(count("SELECT count(*) FROM tms_test_case WHERE project_id = ?")).isEqualTo(counts.get("cases"));
    assertThat(count("SELECT count(*) FROM tms_test_folder WHERE project_id = ?")).isEqualTo(counts.get("folders"));
    assertThat(count("SELECT count(*) FROM tms_milestone WHERE project_id = ?")).isEqualTo(counts.get("milestones"));
    assertThat(count("SELECT count(*) FROM tms_test_plan WHERE project_id = ?")).isEqualTo(counts.get("plans"));
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ? AND test_plan_id IS NOT NULL"))
        .isEqualTo(counts.get("runs"));
    assertThat(count("SELECT count(*) FROM tms_test_case_execution e JOIN launch l ON l.id = e.launch_id "
        + "WHERE l.project_id = ?")).isEqualTo(counts.get("executions"));
    assertThat(count("SELECT count(*) FROM filter f JOIN owned_entity o ON o.id = f.id WHERE o.project_id = ? "
        + "AND o.owner = 'user-member-editor@example.com'")).isEqualTo(counts.get("filters"));
    assertThat(count("SELECT count(*) FROM dashboard d JOIN owned_entity o ON o.id = d.id WHERE o.project_id = ? "
        + "AND o.owner = 'user-member-editor@example.com'")).isEqualTo(counts.get("dashboards"));
    assertThat(count("SELECT count(*) FROM pattern_template WHERE project_id = ?")).isEqualTo(counts.get("patterns"));
  }

  @Test
  void theLatestEventOfThePackIsTheGenerationTimeAndTheTimesKeepTheirDistances() throws Exception {
    Instant before = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    generate(editorToken).andExpect(status().isOk());
    Instant after = Instant.now();

    DemoPack pack = reader.pack("start");
    List<DemoLaunchFile> files = reader.launches(pack)
        .sorted(Comparator.comparingLong(DemoLaunchFile::startOffsetMs)).toList();
    List<Map<String, Object>> launches = jdbc.queryForList("SELECT id, " + millis("start_time") + " AS s, "
        + millis("end_time") + " AS e FROM launch WHERE project_id = ? AND test_plan_id IS NULL ORDER BY start_time",
        PROJECT_ID);
    assertThat(launches).hasSize(files.size());
    long t0 = ((Number) launches.getFirst().get("s")).longValue() - files.getFirst().startOffsetMs();
    assertThat(t0 % 1000).as("T0 is whole seconds").isZero();

    for (int i = 0; i < files.size(); i++) {
      DemoLaunchFile file = files.get(i);
      Map<String, Object> launch = launches.get(i);
      assertThat(((Number) launch.get("s")).longValue()).isEqualTo(t0 + file.startOffsetMs());
      assertThat(((Number) launch.get("e")).longValue()).isEqualTo(t0 + file.endOffsetMs());
      long launchId = ((Number) launch.get("id")).longValue();
      assertThat(jdbc.queryForList("SELECT " + millis("start_time") + " FROM test_item WHERE launch_id = ? "
          + "ORDER BY 1", Long.class, launchId))
          .containsExactlyElementsOf(file.items().stream().map(item -> t0 + item.startOffsetMs()).sorted().toList());
      assertThat(jdbc.queryForList("SELECT " + millis("l.log_time") + " FROM log l JOIN test_item ti "
          + "ON ti.item_id = l.item_id WHERE ti.launch_id = ? ORDER BY 1", Long.class, launchId))
          .containsExactlyElementsOf(file.items().stream().flatMap(item -> item.logs() == null ? Stream.empty()
              : item.logs().stream()).map(log -> t0 + log.offsetMs()).sorted().toList());
    }

    DemoClock clock = new DemoClock(Instant.ofEpochMilli(t0), reader.calendar().nightStart().anchorBackSeconds(),
        reader.calendar().nightStart().nights());
    List<Long> runStarts = pack.tms().runs().stream().map(run -> clock.runStart(run).toEpochMilli()).sorted()
        .toList();
    assertThat(jdbc.queryForList("SELECT " + millis("start_time") + " FROM launch WHERE project_id = ? "
        + "AND test_plan_id IS NOT NULL ORDER BY 1", Long.class, PROJECT_ID)).containsExactlyElementsOf(runStarts);
    long latest = Math.max(files.stream().mapToLong(f -> t0 + f.endOffsetMs()).max().orElseThrow(),
        runStarts.getLast());
    assertThat(Instant.ofEpochMilli(latest)).as("the latest event of the pack is the generation time")
        .isBetween(before.minusSeconds(1), after);
  }

  private static String millis(String column) {
    return "round(extract(epoch FROM " + column + ") * 1000)::bigint";
  }

  @Test
  void secondGenerateAnswers409() throws Exception {
    generate(editorToken).andExpect(status().isOk());
    long launches = count("SELECT count(*) FROM launch WHERE project_id = ?");
    String body = generate(editorToken).andExpect(status().isConflict()).andReturn().getResponse()
        .getContentAsString();
    assertThat(JSON.readTree(body).get("message").asString())
        .isEqualTo("Demo data is already in the project. Delete it to generate it again.");
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?")).isEqualTo(launches);
  }

  @Test
  void deleteThenGenerateAgain() throws Exception {
    generate(editorToken).andExpect(status().isOk());
    JsonNode deleted = body(mockMvc.perform(delete(URL).with(token(editorToken))).andExpect(status().isOk()));
    Map<String, Long> counts = reader.manifest().counts().packs().get("start");
    assertThat(deleted.get("launches").asLong()).isEqualTo(counts.get("launches"));
    assertThat(deleted.get("tms").get("runs").asLong()).isEqualTo(counts.get("runs"));
    assertThat(deleted.get("tms").get("cases").asLong()).isEqualTo(counts.get("cases"));
    assertThat(deleted.get("kept")).isEmpty();
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM tms_test_case WHERE project_id = ?")).isZero();

    generate(editorToken).andExpect(status().isOk());
  }

  @Test
  void deleteTouchesNothingWhenThePackWasNotGenerated() throws Exception {
    // a project of the demo world: the objects the start pack marks are there, as the bigger pack of the project
    // leaves them, but none of its launches, runs or dashboards is
    makeWorldProject();
    generate(editorToken).andExpect(status().isOk());
    assertThat(jdbc.queryForList("SELECT DISTINCT name FROM launch WHERE project_id = ? AND test_plan_id IS NULL",
        String.class, PROJECT_ID)).as("a project of the world keeps the pack's names").containsExactly("API Tests");
    jdbc.update("UPDATE launch SET uuid = 'hand-made-' || id WHERE project_id = ?", PROJECT_ID);
    jdbc.update("UPDATE dashboard SET description = NULL WHERE id IN "
        + "(SELECT id FROM owned_entity WHERE project_id = ?)", PROJECT_ID);
    String[] tables = {"launch", "tms_test_case", "tms_test_folder", "tms_milestone", "tms_test_plan",
        "pattern_template", "owned_entity"};
    Map<String, Long> before = new HashMap<>();
    for (String table : tables) {
      before.put(table, count("SELECT count(*) FROM " + table + " WHERE project_id = ?"));
    }

    JsonNode deleted = body(mockMvc.perform(delete(URL).with(token(editorToken))).andExpect(status().isOk()));
    nextRequest();

    assertThat(deleted.get("launches").asLong()).isZero();
    assertThat(deleted.get("dashboards").asLong()).isZero();
    assertThat(deleted.get("filters").asLong()).isZero();
    assertThat(deleted.get("patterns").asLong()).isZero();
    assertThat(deleted.get("tms").get("cases").asLong()).isZero();
    assertThat(deleted.get("tms").get("folders").asLong()).isZero();
    assertThat(deleted.get("kept")).isEmpty();
    for (String table : tables) {
      assertThat(count("SELECT count(*) FROM " + table + " WHERE project_id = ?")).as(table)
          .isEqualTo(before.get(table));
    }
  }

  @Test
  void everyNameStartsWithDemoAndAClashGetsASuffix() throws Exception {
    String owner = "user-member-editor@example.com";
    long userFilter = ownedEntity(owner);
    jdbc.update("INSERT INTO filter (id, name, target, description) VALUES (?, 'Demo api-tests-nightly', 'Launch', "
        + "'my own')", userFilter);
    long userDashboard = ownedEntity(owner);
    jdbc.update("INSERT INTO dashboard (id, name, description) VALUES (?, 'Demo Getting Started', 'my own')",
        userDashboard);
    jdbc.update("INSERT INTO tms_test_folder (name, description, project_id) VALUES ('Demo Login', 'my own', ?)",
        PROJECT_ID);
    nextRequest();

    generate(editorToken).andExpect(status().isOk());

    assertThat(names("SELECT DISTINCT name FROM launch WHERE project_id = ? AND test_plan_id IS NULL"))
        .containsExactly("Demo API Tests");
    assertThat(names("SELECT f.name FROM filter f JOIN owned_entity o ON o.id = f.id WHERE o.project_id = ? "
        + "ORDER BY f.name")).containsExactly("Demo api-tests-nightly", "Demo api-tests-nightly_1");
    assertThat(names("SELECT d.name FROM dashboard d JOIN owned_entity o ON o.id = d.id WHERE o.project_id = ? "
        + "ORDER BY d.name")).containsExactly("Demo Getting Started", "Demo Getting Started_1");
    assertThat(names("SELECT DISTINCT f.name FROM dashboard d JOIN dashboard_widget dw ON dw.dashboard_id = d.id "
        + "JOIN widget_filter wf ON wf.widget_id = dw.widget_id JOIN filter f ON f.id = wf.filter_id "
        + "JOIN owned_entity o ON o.id = d.id WHERE o.project_id = ?"))
        .as("the demo widgets use the demo filter").containsExactly("Demo api-tests-nightly_1");
    assertThat(names("SELECT name FROM tms_test_folder WHERE project_id = ? AND name LIKE 'Demo Login%' "
        + "ORDER BY name")).containsExactly("Demo Login", "Demo Login_1");
    assertThat(names("SELECT name FROM tms_test_folder WHERE project_id = ? UNION ALL "
        + "SELECT name FROM tms_test_case WHERE project_id = ? UNION ALL "
        + "SELECT name FROM tms_milestone WHERE project_id = ? UNION ALL "
        + "SELECT name FROM tms_test_plan WHERE project_id = ? UNION ALL "
        + "SELECT name FROM launch WHERE project_id = ? UNION ALL "
        + "SELECT name FROM pattern_template WHERE project_id = ?", 6)).allMatch(n -> n.startsWith("Demo "));

    JsonNode deleted = body(mockMvc.perform(delete(URL).with(token(editorToken))).andExpect(status().isOk()));
    nextRequest();

    assertThat(deleted.get("kept")).isEmpty();
    assertThat(names("SELECT f.name FROM filter f JOIN owned_entity o ON o.id = f.id WHERE o.project_id = ?"))
        .containsExactly("Demo api-tests-nightly");
    assertThat(names("SELECT d.name FROM dashboard d JOIN owned_entity o ON o.id = d.id WHERE o.project_id = ?"))
        .containsExactly("Demo Getting Started");
    assertThat(names("SELECT name FROM tms_test_folder WHERE project_id = ?")).containsExactly("Demo Login");
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM tms_test_case WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM tms_milestone WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM tms_test_plan WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM pattern_template WHERE project_id = ?")).isZero();
    JsonNode status = body(mockMvc.perform(get(URL).with(token(editorToken))).andExpect(status().isOk()));
    assertThat(status.path("pack").isMissingNode()).isTrue();
  }

  @Test
  void deleteRemovesWhatIsLeftAfterLaunchesRunsAndDashboardsWereDeletedByHand() throws Exception {
    generate(editorToken).andExpect(status().isOk());
    for (Long id : jdbc.queryForList("SELECT id FROM launch WHERE project_id = ? AND test_plan_id IS NULL",
        Long.class, PROJECT_ID)) {
      mockMvc.perform(delete("/v1/" + PROJECT_KEY + "/launch/" + id).with(token(editorToken)))
          .andExpect(status().isOk());
      nextRequest();
    }
    for (Long id : jdbc.queryForList("SELECT id FROM launch WHERE project_id = ? AND test_plan_id IS NOT NULL",
        Long.class, PROJECT_ID)) {
      mockMvc.perform(delete("/v1/project/" + PROJECT_KEY + "/launch/manual/" + id).with(token(editorToken)))
          .andExpect(status().is2xxSuccessful());
      nextRequest();
    }
    for (Long id : jdbc.queryForList("SELECT d.id FROM dashboard d JOIN owned_entity o ON o.id = d.id "
        + "WHERE o.project_id = ?", Long.class, PROJECT_ID)) {
      mockMvc.perform(delete("/v1/" + PROJECT_KEY + "/dashboard/" + id).with(token(editorToken)))
          .andExpect(status().isOk());
      nextRequest();
    }
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?")).isZero();

    JsonNode left = body(mockMvc.perform(get(URL).with(token(editorToken))).andExpect(status().isOk()));
    assertThat(left.get("pack").asString()).as("the rest still counts as the Quick sample").isEqualTo("start");
    generate(editorToken).andExpect(status().isConflict());

    JsonNode deleted = body(mockMvc.perform(delete(URL).with(token(editorToken))).andExpect(status().isOk()));
    nextRequest();
    Map<String, Long> counts = reader.manifest().counts().packs().get("start");
    assertThat(deleted.get("filters").asLong()).isEqualTo(counts.get("filters"));
    assertThat(deleted.get("tms").get("cases").asLong()).isEqualTo(counts.get("cases"));
    assertThat(deleted.get("kept")).isEmpty();
    assertThat(count("SELECT count(*) FROM tms_test_case WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM tms_test_folder WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM tms_milestone WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM tms_test_plan WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM pattern_template WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM owned_entity WHERE project_id = ? AND id IN (SELECT id FROM filter)"))
        .isZero();
    JsonNode none = body(mockMvc.perform(get(URL).with(token(editorToken))).andExpect(status().isOk()));
    assertThat(none.path("pack").isMissingNode()).isTrue();

    generate(editorToken).andExpect(status().isOk());
  }

  @Test
  void organizationManagerMayGenerateAndDelete() throws Exception {
    generate(managerToken).andExpect(status().isOk());
    mockMvc.perform(delete(URL).with(token(managerToken))).andExpect(status().isOk());
  }

  @Test
  void viewerIsForbidden() throws Exception {
    generate(viewerToken).andExpect(status().isForbidden());
    mockMvc.perform(delete(URL).with(token(viewerToken))).andExpect(status().isForbidden());
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?")).isZero();
  }

  @Test
  void autoAnalysisStaysOnAndDecisionsAreTheExportedOnes() throws Exception {
    String autoAnalysis = "SELECT pa.value FROM project_attribute pa JOIN attribute a ON a.id = pa.attribute_id "
        + "WHERE pa.project_id = ? AND a.name = 'analyzer.isAutoAnalyzerEnabled'";
    assertThat(jdbc.queryForObject(autoAnalysis, String.class, PROJECT_ID)).isEqualTo("true");

    generate(editorToken).andExpect(status().isOk());

    assertThat(jdbc.queryForObject(autoAnalysis, String.class, PROJECT_ID)).isEqualTo("true");
    assertThat(applicationEvents.stream(LaunchFinishedEvent.class)).isEmpty();
    verifyNoInteractions(analyzerRabbitTemplate);
    assertThat(count("SELECT count(*) FROM issue i JOIN test_item ti ON ti.item_id = i.issue_id JOIN launch l "
        + "ON l.id = ti.launch_id WHERE l.project_id = ? AND i.auto_analyzed")).isZero();
    DemoPack pack = DemoNames.prefixed(reader.pack("start"));
    for (DemoLaunchFile file : reader.launches(pack).toList()) {
      Map<String, Long> expected = new java.util.TreeMap<>();
      for (DemoItem item : file.items()) {
        if (item.hasStats() && "failed".equals(item.status())) {
          expected.merge(item.issue() == null ? "ti001" : item.issue().type(), 1L, Long::sum);
        }
      }
      Map<String, Long> actual = new java.util.TreeMap<>();
      jdbc.queryForList("SELECT t.locator, count(*) AS n FROM issue i JOIN issue_type t ON t.id = i.issue_type "
              + "JOIN test_item ti ON ti.item_id = i.issue_id JOIN test_item_results r ON r.result_id = ti.item_id "
              + "JOIN launch l ON l.id = ti.launch_id WHERE l.uuid = ? AND r.status = 'FAILED' AND ti.has_stats "
              + "GROUP BY t.locator", DemoUuids.launchUuid(PROJECT_KEY, file.name(), file.build()))
          .forEach(r -> actual.put((String) r.get("locator"), ((Number) r.get("n")).longValue()));
      assertThat(actual).as(file.ref()).isEqualTo(expected);
    }
  }

  /**
   * The last step (TMS plans and runs) fails: what the call wrote before it is removed again, and a retry works.
   */
  @Test
  void failedStepRollsBackWhatTheCallWrote() throws Exception {
    DemoWorldGenerator target = AopTestUtils.getUltimateTargetObject(generator);
    Object tmsService = ReflectionTestUtils.getField(target, "tmsService");
    DemoWorldTmsService failing = mock(DemoWorldTmsService.class);
    when(failing.write(any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("TMS is down"));
    ReflectionTestUtils.setField(target, "tmsService", failing);
    try {
      String body = generate(editorToken).andExpect(status().isInternalServerError()).andReturn().getResponse()
          .getContentAsString();
      assertThat(body).contains("Demo data generation failed; the data written by this call was removed")
          .doesNotContain("TMS is down");
    } finally {
      ReflectionTestUtils.setField(target, "tmsService", tmsService);
    }
    nextRequest();
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM tms_test_case WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM tms_test_folder WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM owned_entity WHERE project_id = ?")).isZero();
    assertThat(count("SELECT count(*) FROM pattern_template WHERE project_id = ?")).isZero();

    generate(editorToken).andExpect(status().isOk());
  }

  @Test
  void statusShowsThePackAndWhatTheCallerMayGenerate() throws Exception {
    JsonNode editor = body(mockMvc.perform(get(URL).with(token(editorToken))).andExpect(status().isOk()));
    assertThat(editor.path("pack").isMissingNode()).as("no pack").isTrue();
    assertThat(editor.path("job").isMissingNode()).as("no job").isTrue();
    assertThat(allowed(editor)).containsExactly(Map.entry("start", true), Map.entry("hero", false));
    JsonNode manager = body(mockMvc.perform(get(URL).with(token(managerToken))).andExpect(status().isOk()));
    assertThat(allowed(manager)).containsExactly(Map.entry("start", true), Map.entry("hero", true));
    mockMvc.perform(get(URL).with(token(viewerToken))).andExpect(status().isForbidden());

    generate(editorToken).andExpect(status().isOk());

    JsonNode generated = body(mockMvc.perform(get(URL).with(token(editorToken))).andExpect(status().isOk()));
    assertThat(generated.get("pack").asString()).isEqualTo("start");
  }

  @Test
  void onlyAManagerMayGenerateTheFullDemo() throws Exception {
    String body = mockMvc.perform(post(URL + "/packs/hero").with(token(editorToken))).andExpect(status().isForbidden())
        .andReturn().getResponse().getContentAsString();
    assertThat(JSON.readTree(body).get("message").asString())
        .contains("Only an organization manager or an administrator may generate the Full demo.");
    assertThat(jobs.active(PROJECT_ID)).isEmpty();
    mockMvc.perform(post(URL + "/packs/start").with(token(viewerToken))).andExpect(status().isForbidden());
  }

  @Test
  void theTeamPackIsNotForAProject() throws Exception {
    mockMvc.perform(post(URL + "/packs/team").with(token(managerToken))).andExpect(status().isBadRequest());
    mockMvc.perform(post(URL + "/packs/nothing").with(token(managerToken))).andExpect(status().isBadRequest());
    assertThat(jobs.active(PROJECT_ID)).isEmpty();
  }

  @Test
  void aPackInTheProjectAnswers409BeforeAnyJob() throws Exception {
    generate(editorToken).andExpect(status().isOk());

    String same = mockMvc.perform(post(URL + "/packs/start").with(token(editorToken)))
        .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
    assertThat(JSON.readTree(same).get("message").asString())
        .isEqualTo("Demo data is already in the project. Delete it to generate it again.");
    String other = mockMvc.perform(post(URL + "/packs/hero").with(token(managerToken)))
        .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();
    assertThat(JSON.readTree(other).get("message").asString())
        .isEqualTo("Quick sample is in the project. Replace it, or delete it first.");
    assertThat(jobs.active(PROJECT_ID)).isEmpty();
  }

  @Test
  void fullDemoDefectTypesMustFitIntoTheProject() throws Exception {
    long types = count("SELECT count(*) FROM issue_type_project WHERE project_id = ?");
    Long group = jdbc.queryForObject("SELECT issue_group_id FROM issue_group WHERE issue_group = 'TO_INVESTIGATE'",
        Long.class);
    for (long i = types; i < ValidationConstraints.MAX_ISSUE_TYPES_AND_SUBTYPES - 2; i++) {
      Long id = jdbc.queryForObject("INSERT INTO issue_type (issue_group_id, locator, issue_name, abbreviation, "
          + "hex_color) VALUES (?, ?, ?, 'FIL', '#ffffff') RETURNING id", Long.class, group, "ti_fill_" + i,
          "Filler " + i);
      jdbc.update("INSERT INTO issue_type_project (project_id, issue_type_id) VALUES (?, ?)", PROJECT_ID, id);
    }
    nextRequest();

    String body = mockMvc.perform(post(URL + "/packs/hero").with(token(managerToken)))
        .andExpect(status().isConflict()).andReturn().getResponse().getContentAsString();

    long added = reader.pack("hero").settings().defectTypes().size();
    assertThat(JSON.readTree(body).get("message").asString()).isEqualTo("The demo data adds " + added
        + " defect types, and the project has " + (ValidationConstraints.MAX_ISSUE_TYPES_AND_SUBTYPES - 2)
        + " of at most " + ValidationConstraints.MAX_ISSUE_TYPES_AND_SUBTYPES
        + ". Delete some defect types of the project first.");
    assertThat(jobs.active(PROJECT_ID)).isEmpty();
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?")).isZero();
  }

  private static Map<String, Boolean> allowed(JsonNode status) {
    Map<String, Boolean> allowed = new java.util.LinkedHashMap<>();
    status.get("packs").forEach(p -> allowed.put(p.get("name").asString(), p.get("allowed").asBoolean()));
    return allowed;
  }

  private ResultActions generate(String token) throws Exception {
    ResultActions result = mockMvc.perform(post(URL + "/generate").with(token(token))
        .contentType(MediaType.APPLICATION_JSON).content("{}"));
    nextRequest();
    return result;
  }

  /**
   * The test transaction spans all requests of a test; a real request starts with an empty persistence context.
   */
  private void nextRequest() {
    entityManager.flush();
    entityManager.clear();
  }

  private static JsonNode body(ResultActions result) throws Exception {
    return JSON.readTree(result.andReturn().getResponse().getContentAsString());
  }

  /**
   * Makes the test project a project of the demo world, which keeps the pack's own names.
   */
  private void makeWorldProject() {
    String slug = reader.org().projects().getFirst().slug();
    jdbc.update("UPDATE project SET slug = ? WHERE id = ?", slug, PROJECT_ID);
    nextRequest();
  }

  private long ownedEntity(String owner) {
    return jdbc.queryForObject("INSERT INTO owned_entity (owner, project_id) VALUES (?, ?) RETURNING id", Long.class,
        owner, PROJECT_ID);
  }

  private List<String> names(String sql) {
    return names(sql, 1);
  }

  private List<String> names(String sql, int projectParameters) {
    Object[] args = new Object[projectParameters];
    java.util.Arrays.fill(args, PROJECT_ID);
    return jdbc.queryForList(sql, String.class, args);
  }

  private long count(String sql) {
    return jdbc.queryForObject(sql, Long.class, PROJECT_ID);
  }
}
