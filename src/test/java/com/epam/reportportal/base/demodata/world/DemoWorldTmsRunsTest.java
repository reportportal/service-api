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
import com.epam.reportportal.base.core.tms.dto.CreateTmsTestPlanRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneCreateRQ;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneRS;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneStatus;
import com.epam.reportportal.base.core.tms.dto.TmsMilestoneType;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionBtsTicketRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestCaseExecutionRS;
import com.epam.reportportal.base.core.tms.dto.TmsTestPlanRS;
import com.epam.reportportal.base.core.tms.service.TmsManualLaunchService;
import com.epam.reportportal.base.core.tms.service.TmsMilestoneService;
import com.epam.reportportal.base.core.tms.service.TmsTestCaseExecutionService;
import com.epam.reportportal.base.core.tms.service.TmsTestPlanService;
import com.epam.reportportal.base.demodata.world.DemoWorldDeleteService.DeleteResult;
import com.epam.reportportal.base.demodata.world.DemoWorldTmsLibraryWriter.TmsLibrary;
import com.epam.reportportal.base.demodata.world.DemoWorldTmsService.TmsRuns;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Milestones, plans and runs of the start pack, checked against {@code tms.json}: fields, dates from day zero, plan
 * contents and coverage, run starts, execution results, comments and tickets, item times; and their deletion.
 */
class DemoWorldTmsRunsTest extends BaseMvcTest {

  private static final String PROJECT_KEY = "superadmin_personal";

  @Autowired
  private DemoWorldTmsLibraryWriter libraryWriter;

  @Autowired
  private DemoWorldTmsService tmsService;

  @Autowired
  private DemoWorldDeleteService deleteService;

  @Autowired
  private TmsMilestoneService milestoneService;

  @Autowired
  private TmsTestPlanService planService;

  @Autowired
  private TmsManualLaunchService manualLaunchService;

  @Autowired
  private TmsTestCaseExecutionService executionService;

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
  private long projectId;

  @BeforeEach
  void setUp() {
    pack = reader.pack("start");
    clock = DemoClock.of(Instant.parse("2026-12-24T08:00:00Z"), reader.calendar());
    membership = projectExtractor.extractProjectDetailsAdmin(PROJECT_KEY);
    user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER,
        ProjectRole.EDITOR, membership.getProjectId());
    projectId = membership.getProjectId();
  }

  @Test
  void writesMilestonesPlansAndRunsAsExported() {
    TmsLibrary library = libraryWriter.write(pack.tms(), user, membership);
    TmsRuns runs = tmsService.write(pack.tms(), library, clock, user, membership);
    entityManager.flush();
    entityManager.clear();
    Map<String, Long> counts = reader.manifest().counts().packs().get("start");
    DemoTms tms = pack.tms();

    assertThat(runs.calendar().milestoneIds()).hasSize(counts.get("milestones").intValue());
    for (DemoTms.Milestone expected : tms.milestones()) {
      TmsMilestoneRS actual = milestoneService.getById(projectId, runs.calendar().milestoneIds().get(expected.ref()));
      assertThat(actual.getName()).isEqualTo(expected.name());
      assertThat(actual.getType().name()).isEqualTo(expected.type());
      assertThat(actual.getStatus().name()).isEqualTo(expected.status());
      assertThat(actual.getStartDate()).isEqualTo(clock.day(expected.startDayOffset()));
      assertThat(actual.getEndDate()).isEqualTo(clock.day(expected.endDayOffset()));
      assertThat(actual.isAutoStartOnStartDate() || actual.isAutoCompleteAfterDeadline()).isFalse();
    }

    assertThat(runs.calendar().planIds()).hasSize(counts.get("plans").intValue());
    for (DemoTms.Plan expected : tms.plans()) {
      Long planId = runs.calendar().planIds().get(expected.ref());
      TmsTestPlanRS actual = planService.getById(projectId, planId);
      assertThat(actual.getName()).isEqualTo(expected.name());
      assertThat(actual.getDescription()).isEqualTo(expected.description());
      assertThat(actual.getMilestoneId()).isEqualTo(runs.calendar().milestoneIds().get(expected.milestone()));
      assertThat(actual.getAttributes()).extracting(a -> a.getKey() + "=" + a.getValue())
          .containsExactlyInAnyOrderElementsOf(expected.attributes().stream().map(a -> a.key() + "=" + a.value())
              .toList());
      assertThat(planService.getTestCaseIdsAddedToPlan(projectId, planId)).containsExactlyInAnyOrderElementsOf(
          expected.cases().stream().map(c -> library.caseIds().get(DemoWorldTmsLibraryWriter.key(c))).toList());
      assertThat(actual.getExecutionStatistic().getTotal()).isEqualTo(expected.cases().size());
      assertThat(actual.getExecutionStatistic().getCovered()).isEqualTo(coveredCases(tms, expected));
    }

    assertThat(runs.launchIds()).hasSize(counts.get("runs").intValue());
    long executions = 0;
    for (DemoTms.Run run : tms.runs()) {
      Long launchId = runs.launchIds().get(run.ref());
      Map<String, Object> launch = jdbc.queryForMap("SELECT name, uuid, start_time, test_plan_id, description "
          + "FROM launch WHERE id = ?", launchId);
      assertThat(run.description()).isNotBlank();
      assertThat(launch.get("description")).isEqualTo(run.description());
      Instant start = clock.runStart(run);
      assertThat(launch.get("name")).isEqualTo(run.name());
      assertThat(launch.get("uuid")).isEqualTo(DemoWorldTmsRunWriter.runUuid(run, clock, membership));
      assertThat(((Timestamp) launch.get("start_time")).toInstant()).isEqualTo(start);
      assertThat(((Number) launch.get("test_plan_id")).longValue())
          .isEqualTo(runs.calendar().planIds().get(run.plan()));

      List<TmsTestCaseExecution> rows = executionService.findByLaunchId(launchId);
      assertThat(rows).hasSize(run.cases().size());
      executions += rows.size();
      Map<Long, TmsTestCaseExecution> byCase = rows.stream()
          .collect(Collectors.toMap(TmsTestCaseExecution::getTestCaseId, e -> e, (a, b) -> a));
      for (DemoTms.Result result : run.results()) {
        Long caseId = library.caseIds().get(DemoWorldTmsLibraryWriter.key(result.testCase()));
        TmsTestCaseExecutionRS execution = manualLaunchService.getTestCaseExecution(projectId, launchId,
            byCase.get(caseId).getId());
        String where = run.ref() + " " + result.testCase();
        assertThat(execution.getExecutionStatus()).as(where).isEqualTo(result.status());
        if (result.comment() == null || result.comment().isEmpty()) {
          assertThat(execution.getExecutionComment()).as(where).isNull();
        } else {
          assertThat(execution.getExecutionComment().getComment()).as(where).isEqualTo(result.comment());
        }
        Set<String> tickets = execution.getBtsTickets() == null ? Set.of() : execution.getBtsTickets().stream()
            .map(TmsTestCaseExecutionBtsTicketRS::getTicketId).collect(Collectors.toSet());
        assertThat(tickets).as(where).isEqualTo(result.ticket() == null ? Set.of() : Set.of(result.ticket()));
      }
      // the items were stamped "now" by the TMS services and moved to the run's start
      List<Map<String, Object>> times = jdbc.queryForList("SELECT ti.start_time, r.end_time FROM test_item ti "
          + "JOIN test_item_results r ON r.result_id = ti.item_id WHERE ti.launch_id = ?", launchId);
      assertThat(times).isNotEmpty().allSatisfy(t -> {
        Instant itemStart = ((Timestamp) t.get("start_time")).toInstant();
        assertThat(itemStart).isBetween(start, start.plus(Duration.ofMinutes(5)));
        if (t.get("end_time") != null) {
          Instant itemEnd = ((Timestamp) t.get("end_time")).toInstant();
          assertThat(itemEnd).isBetween(itemStart, start.plus(Duration.ofMinutes(5)));
        }
      });
    }
    assertThat(executions).isEqualTo(counts.get("executions"));
  }

  @Test
  void deleteRemovesThePackTmsAndKeepsHandMadeObjects() {
    TmsLibrary library = libraryWriter.write(pack.tms(), user, membership);
    tmsService.write(pack.tms(), library, clock, user, membership);
    Long milestone = milestoneService.create(projectId, TmsMilestoneCreateRQ.builder().name("My milestone")
        .type(TmsMilestoneType.OTHER).status(TmsMilestoneStatus.SCHEDULED).startDate(clock.day(0))
        .endDate(clock.day(3)).build()).getId();
    String sharedKey = DemoWorldTmsLibraryWriter.key(pack.tms().cases().getFirst().ref());
    CreateTmsTestPlanRQ rq = new CreateTmsTestPlanRQ();
    rq.setName("My plan");
    rq.setDescription("hand-made");
    rq.setMilestoneId(milestone);
    rq.setTestCaseIds(List.of(library.caseIds().get(sharedKey)));
    Long plan = planService.createWithTestCases(projectId, rq).getId();
    entityManager.flush();
    entityManager.clear();

    DeleteResult result = deleteService.delete(pack, user, membership);
    entityManager.flush();
    entityManager.clear();

    DemoTms tms = pack.tms();
    assertThat(result.tms().runs()).isEqualTo(tms.runs().size());
    assertThat(result.tms().plans()).isEqualTo(tms.plans().size());
    assertThat(result.tms().milestones()).isEqualTo(tms.milestones().size());
    assertThat(result.tms().cases()).isEqualTo(tms.cases().size() - 1);
    assertThat(result.kept()).anyMatch(k -> k.contains("in a test plan outside the demo data"));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM launch WHERE project_id = ? AND test_plan_id IS NOT NULL",
        Long.class, projectId)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM tms_test_plan WHERE id = ?", Long.class, plan)).isOne();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM tms_milestone WHERE id = ?", Long.class, milestone)).isOne();
    assertThat(jdbc.queryForList("SELECT name FROM tms_test_plan WHERE project_id = ?", String.class, projectId))
        .containsExactly("My plan");
    assertThat(jdbc.queryForList("SELECT name FROM tms_milestone WHERE project_id = ?", String.class, projectId))
        .containsExactly("My milestone");
    assertThat(deleteService.delete(pack, user, membership).isEmpty()).isTrue();
  }

  /**
   * A plan case is covered when one of the plan's runs has a PASSED or FAILED result for it (a SKIPPED result does
   * not cover a case).
   */
  private static long coveredCases(DemoTms tms, DemoTms.Plan plan) {
    Set<String> covered = new HashSet<>();
    tms.runs().stream().filter(r -> r.plan().equals(plan.ref()))
        .forEach(r -> r.results().stream().filter(x -> !"SKIPPED".equals(x.status()))
            .forEach(x -> covered.add(x.testCase())));
    covered.retainAll(Set.copyOf(plan.cases()));
    return covered.size();
  }
}
