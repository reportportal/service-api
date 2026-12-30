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
import static org.mockito.Mockito.verifyNoInteractions;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.events.domain.LaunchFinishedEvent;
import com.epam.reportportal.base.demodata.world.DemoWorldSettingsWriter.AppliedSettings;
import com.epam.reportportal.base.demodata.world.model.DemoAttribute;
import com.epam.reportportal.base.demodata.world.model.DemoItem;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.demodata.world.model.DemoLogEntry;
import com.epam.reportportal.base.infrastructure.persistence.binary.DataStoreService;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.LogLevel;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.StartLaunchRQ;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.BaseMvcTest;
import com.epam.reportportal.base.ws.converter.builders.LaunchBuilder;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.io.InputStream;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the shipped start pack into {@code superadmin_personal} and checks it against the export, the parts of
 * {@code export_world.py compare} that this writer covers: launch set, mode, attributes, start/end offsets to the ms,
 * executions; per item type, name, hasStats, codeRef, testCaseId, start/end offsets and step status; per item every
 * log (level, offset, message) and the sha256 of its attached file. Defect decisions come with a later writer.
 */
class DemoWorldLaunchServiceTest extends BaseMvcTest {

  private static final String PROJECT_KEY = "superadmin_personal";
  private static final Instant T0 = Instant.parse("2026-12-24T08:00:00Z");

  @Autowired
  private DemoWorldLaunchService launchService;

  @Autowired
  private DemoWorldLaunchWriter writer;

  @Autowired
  private DemoWorldSettingsWriter settingsWriter;

  @Autowired
  private ProjectExtractor projectExtractor;

  @Autowired
  private LaunchRepository launchRepository;

  @Autowired
  private JdbcTemplate jdbc;

  @PersistenceContext
  private EntityManager entityManager;

  @Autowired
  private ApplicationEvents applicationEvents;

  @Autowired
  @Qualifier("attachmentDataStoreService")
  private DataStoreService dataStoreService;

  private final DemoWorldReader reader =
      new DemoWorldReader(JsonMapper.builder().build(), new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);

  private DemoPack pack;
  private DemoClock clock;
  private MembershipDetails membership;
  private ReportPortalUser user;
  private AppliedSettings settings;

  @BeforeEach
  void setUp() {
    pack = reader.pack("start");
    clock = DemoClock.of(T0, reader.calendar());
    membership = projectExtractor.extractProjectDetailsAdmin(PROJECT_KEY);
    user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER,
        ProjectRole.EDITOR, membership.getProjectId());
    settings = settingsWriter.apply(pack.settings(), user, membership);
  }

  @Test
  void writesTheStartPackBackdatedWithMarkers() {
    Launch foreign = foreignLaunch();
    List<Long> ids = launchService.writeLaunches(pack, clock, UnaryOperator.identity(), settings, user, membership);
    entityManager.flush();
    entityManager.clear();

    Map<String, Long> counts = reader.manifest().counts().packs().get("start");
    assertThat(ids).hasSize(counts.get("launches").intValue());
    List<DemoLaunchFile> files = reader.launches(pack).toList();
    long items = 0;
    long tests = 0;
    long nested = 0;
    for (int n = 0; n < files.size(); n++) {
      DemoLaunchFile file = files.get(n);
      Launch launch = launchRepository.findById(ids.get(n)).orElseThrow();
      assertLaunch(file, launch);
      List<Map<String, Object>> rows = itemRows(launch.getId());
      assertThat(rows).as(file.ref()).hasSize(file.items().size());
      for (int i = 0; i < rows.size(); i++) {
        assertItem(file.items().get(i), rows.get(i));
      }
      long fileTests = file.items().stream().filter(i -> "STEP".equals(i.type()) && i.hasStats()).count();
      assertThat(statistic(launch.getId(), "statistics$executions$total")).as(file.ref()).isEqualTo(fileTests);
      long toInvestigate = file.items().stream()
          .filter(i -> i.hasStats() && "failed".equals(i.status()) && i.issue() == null).count();
      assertThat(toInvestigateCount(launch.getId())).as(file.ref()).isEqualTo(toInvestigate);
      items += rows.size();
      tests += fileTests;
      nested += file.items().stream().filter(i -> !i.hasStats()).count();
    }
    assertThat(items).isEqualTo(counts.get("items"));
    assertThat(tests).isEqualTo(counts.get("tests"));
    assertThat(nested).isEqualTo(counts.get("nested steps"));

    assertThat(applicationEvents.stream(LaunchFinishedEvent.class)).isEmpty();
    verifyNoInteractions(analyzerRabbitTemplate);

    Launch untouched = launchRepository.findById(foreign.getId()).orElseThrow();
    assertThat(untouched.getUuid()).isEqualTo(foreign.getUuid());
    assertThat(untouched.getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
    assertThat(untouched.getEndTime()).isNull();
    assertThat(untouched.getNumber()).isEqualTo(foreign.getNumber());
    assertThat(itemRows(foreign.getId())).isEmpty();
  }

  @Test
  void secondWriteIsRefusedUntilDeleted() {
    launchService.writeLaunches(pack, clock, UnaryOperator.identity(), settings, user, membership);
    entityManager.flush();
    long before = launchCount();
    assertThatThrownBy(() -> launchService.writeLaunches(pack, clock,
        UnaryOperator.identity(), settings, user, membership))
        .isInstanceOfSatisfying(ReportPortalException.class,
            e -> {
              assertThat(e.getErrorType()).isEqualTo(ErrorType.DEMO_DATA_CONFLICT);
              assertThat(e.getMessage()).isEqualTo("Demo data is already in the project. Delete it to generate it "
                  + "again.");
            });
    assertThat(launchCount()).isEqualTo(before);
  }

  @Test
  void placeholdersAreReplacedThroughTheGivenFunction() {
    List<Long> ids = launchService.writeLaunches(pack, clock, key -> "TC-" + key, settings, user, membership);
    entityManager.flush();
    List<String> tmsIds = jdbc.queryForList("SELECT a.value FROM item_attribute a JOIN test_item ti "
        + "ON ti.item_id = a.item_id WHERE ti.launch_id = ? AND a.key = 'tms_id'", String.class, ids.getFirst());
    assertThat(tmsIds).isNotEmpty().allMatch(v -> v.startsWith("TC-") && !v.contains("${"));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM test_item WHERE launch_id = ? AND description LIKE "
        + "'%${case:%'", Long.class, ids.getFirst())).isZero();
  }

  /**
   * Paths the start pack does not exercise: a DEBUG launch, a system attribute, a retry of a failed step, a skipped
   * step and a nested step.
   */
  @Test
  void writesRetriesSkippedStepsSystemAttributesAndDebugMode() {
    DemoAttribute build = new DemoAttribute("build", "1.0-b1", false);
    DemoAttribute system = new DemoAttribute("demoSystemKey", "on", true);
    List<DemoItem> items = List.of(
        item("i0", null, "SUITE", "Suite", true, false, null, null, 1_000, 9_000),
        item("i1", "i0", "STEP", "flaky step", true, false, null, "failed", 2_000, 3_000),
        item("i2", "i0", "STEP", "flaky step", true, true, "i1", "passed", 3_500, 4_000),
        item("i3", "i0", "STEP", "skipped step", true, false, null, "skipped", 5_000, 6_000),
        item("i4", "i3", "STEP", "nested", false, false, null, "skipped", 5_100, 5_900));
    DemoLaunchFile file = new DemoLaunchFile("launch:test/s/1", "s", "Synthetic", "DEBUG", null, "d",
        List.of(build, system), 0, 10_000, items);

    Long id = writer.write(file, clock, UnaryOperator.identity(), user, membership).id();
    entityManager.flush();
    entityManager.clear();

    Launch launch = launchRepository.findById(id).orElseThrow();
    assertThat(launch.getMode().name()).isEqualTo("DEBUG");
    assertThat(launch.isHasRetries()).isTrue();
    assertThat(launch.getAttributes()).anySatisfy(a -> {
      assertThat(a.getKey()).isEqualTo("demoSystemKey");
      assertThat(a.isSystem()).isTrue();
    });
    assertThat(jdbc.queryForObject("SELECT count(*) FROM test_item WHERE launch_id = ? OR retry_of IN "
        + "(SELECT item_id FROM test_item WHERE launch_id = ?)", Long.class, id, id)).isEqualTo(items.size());
    assertThat(jdbc.queryForList("SELECT r.status::text FROM test_item ti JOIN test_item_results r "
        + "ON r.result_id = ti.item_id WHERE ti.retry_of IS NOT NULL AND ti.name = 'flaky step'", String.class))
        .containsExactly("FAILED");
    assertThat(jdbc.queryForObject("SELECT r.status::text FROM test_item ti JOIN test_item_results r "
        + "ON r.result_id = ti.item_id WHERE ti.launch_id = ? AND ti.name = 'flaky step' AND ti.retry_of IS NULL",
        String.class, id)).isEqualTo("PASSED");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM issue i JOIN test_item ti ON ti.item_id = i.issue_id "
        + "WHERE ti.launch_id = ? AND ti.name = 'skipped step'", Long.class, id)).isZero();
    assertThat(launch.getStatus()).isEqualTo(StatusEnum.FAILED);
    assertThat(launch.getStartTime()).isEqualTo(clock.at(0));
  }

  private static DemoItem item(String ref, String parent, String type, String name, boolean hasStats, boolean retry,
      String retryOf, String status, long start, long end) {
    return new DemoItem(ref, parent, type, name, null, List.of(), hasStats, retry, retryOf, null, null, status,
        start, end, null, List.of());
  }

  @Test
  void writesLogsAndAttachedFiles() throws Exception {
    Instant generatedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    List<Long> ids = launchService.writeLaunches(pack, clock, UnaryOperator.identity(), settings, user, membership);
    entityManager.flush();

    Map<String, Long> counts = reader.manifest().counts().packs().get("start");
    Map<String, String> sha = reader.manifest().files();
    List<DemoLaunchFile> files = reader.launches(pack).toList();
    long logs = 0;
    long attachments = 0;
    for (int n = 0; n < files.size(); n++) {
      List<DemoLogEntry> expected = files.get(n).items().stream().flatMap(i -> i.logs().stream()).toList();
      List<Map<String, Object>> rows = logRows(ids.get(n));
      assertThat(rows).as(files.get(n).ref()).hasSize(expected.size());
      for (int i = 0; i < rows.size(); i++) {
        DemoLogEntry entry = expected.get(i);
        Map<String, Object> row = rows.get(i);
        String where = files.get(n).ref() + " log " + i;
        assertThat(row.get("log_level")).as(where).isEqualTo(LogLevel.toLevel(entry.level()).orElseThrow().toInt());
        assertThat(((Timestamp) row.get("log_time")).toInstant()).as(where).isEqualTo(clock.at(entry.offsetMs()));
        assertThat(row.get("log_message")).as(where)
            .isEqualTo(DemoCasePlaceholders.replace(entry.message(), UnaryOperator.identity()));
        if (entry.attachment() == null) {
          assertThat(row.get("file_id")).as(where).isNull();
          continue;
        }
        attachments++;
        assertThat(row.get("file_name")).as(where).isEqualTo(DemoWorldLogWriter.fileName(entry.attachment()));
        assertThat(((Timestamp) row.get("creation_date")).toInstant()).as(where).isAfterOrEqualTo(generatedAt);
        try (InputStream in = dataStoreService.load((String) row.get("file_id")).orElseThrow()) {
          assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(in.readAllBytes())))
              .as(where).isEqualTo(sha.get(entry.attachment()));
        }
      }
      logs += rows.size();
    }
    assertThat(logs).isEqualTo(counts.get("logs"));
    assertThat(attachments).isEqualTo(counts.get("attachments"));
    assertThat(applicationEvents.stream(LaunchFinishedEvent.class)).isEmpty();
    verifyNoInteractions(analyzerRabbitTemplate);
  }

  private List<Map<String, Object>> logRows(Long launchId) {
    return jdbc.queryForList("SELECT l.log_level, l.log_time, l.log_message, a.file_id, a.file_name, a.creation_date "
        + "FROM log l JOIN test_item ti ON ti.item_id = l.item_id LEFT JOIN attachment a ON a.id = l.attachment_id "
        + "WHERE ti.launch_id = ? ORDER BY l.id", launchId);
  }

  private void assertLaunch(DemoLaunchFile file, Launch launch) {
    assertThat(launch.getUuid()).isEqualTo(DemoUuids.launchUuid(PROJECT_KEY, file.name(), file.build()));
    assertThat(DemoUuids.isDemoUuid(launch.getUuid())).isTrue();
    assertThat(launch.getName()).isEqualTo(file.name());
    assertThat(launch.getMode().name()).isEqualTo(file.mode());
    assertThat(launch.getStartTime()).isEqualTo(clock.at(file.startOffsetMs()));
    assertThat(launch.getEndTime()).isEqualTo(clock.at(file.endOffsetMs()));
    boolean failed = file.items().stream().anyMatch(i -> "failed".equals(i.status()) || "skipped".equals(i.status()));
    assertThat(launch.getStatus()).isEqualTo(failed ? StatusEnum.FAILED : StatusEnum.PASSED);
    assertThat(launch.getAttributes()).filteredOn(a -> !a.isSystem())
        .extracting(a -> a.getKey() + ":" + a.getValue())
        .containsExactlyInAnyOrderElementsOf(file.attributes().stream()
            .map(a -> a.key() + ":" + a.value()).toList());
  }

  private void assertItem(DemoItem item, Map<String, Object> row) {
    String where = item.ref();
    assertThat(row.get("name")).as(where).isEqualTo(item.name());
    assertThat(row.get("type")).as(where).isEqualTo(item.type());
    assertThat(row.get("has_stats")).as(where).isEqualTo(item.hasStats());
    assertThat(row.get("code_ref")).as(where).isEqualTo(item.codeRef());
    if (item.testCaseId() != null) {
      assertThat(row.get("test_case_id")).as(where).isEqualTo(item.testCaseId());
    }
    assertThat(((Timestamp) row.get("start_time")).toInstant()).as(where).isEqualTo(clock.at(item.startOffsetMs()));
    assertThat(((Timestamp) row.get("end_time")).toInstant()).as(where).isEqualTo(clock.at(item.endOffsetMs()));
    if (item.status() != null) {
      assertThat(row.get("status")).as(where).isEqualTo(item.status().toUpperCase());
    }
  }

  private List<Map<String, Object>> itemRows(Long launchId) {
    return jdbc.queryForList("SELECT ti.name, ti.type::text AS type, ti.has_stats, ti.code_ref, ti.test_case_id, "
        + "ti.start_time, r.end_time, r.status::text AS status FROM test_item ti "
        + "JOIN test_item_results r ON r.result_id = ti.item_id WHERE ti.launch_id = ? ORDER BY ti.item_id", launchId);
  }

  private long statistic(Long launchId, String field) {
    return jdbc.queryForObject("SELECT coalesce(sum(s.s_counter), 0) FROM launch_statistics s JOIN statistics_field f "
        + "ON f.sf_id = s.statistics_field_id WHERE s.launch_id = ? AND f.name = ?", Long.class, launchId, field);
  }

  private long toInvestigateCount(Long launchId) {
    return jdbc.queryForObject("SELECT count(*) FROM issue i JOIN issue_type t ON t.id = i.issue_type "
        + "JOIN test_item ti ON ti.item_id = i.issue_id WHERE ti.launch_id = ? AND t.locator = 'ti001'", Long.class,
        launchId);
  }

  private long launchCount() {
    return jdbc.queryForObject("SELECT count(*) FROM launch WHERE project_id = ?", Long.class,
        membership.getProjectId());
  }

  private Launch foreignLaunch() {
    StartLaunchRQ rq = new StartLaunchRQ();
    rq.setName("API Tests");
    rq.setUuid(UUID.randomUUID().toString());
    rq.setStartTime(T0.minusSeconds(3600));
    Launch launch = new LaunchBuilder().addStartRQ(rq).addProject(membership.getProjectId()).get();
    launch.setUserId(user.getUserId());
    launchRepository.save(launch);
    launchRepository.refresh(launch);
    return launch;
  }
}
