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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.demodata.world.DemoJobStatus.State;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.util.ProjectExtractor;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Demo world jobs. Runs without the test transaction, because a job writes from its own thread; what the start pack
 * writes into {@code superadmin_personal} is deleted after each test.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DemoWorldJobsTest extends BaseMvcTest {

  private static final String PROJECT_KEY = "superadmin_personal";
  private static final Duration TIMEOUT = Duration.ofMinutes(3);

  @Autowired
  private DemoWorldJobs jobs;

  @Autowired
  private DemoWorldGenerator generator;

  @Autowired
  private DemoProjectLock projectLock;

  @Autowired
  private ProjectExtractor projectExtractor;

  @Autowired
  private JdbcTemplate jdbc;

  private final DemoWorldReader reader =
      new DemoWorldReader(JsonMapper.builder().build(), new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);
  private final List<CountDownLatch> latches = new ArrayList<>();

  private MembershipDetails membership;
  private ReportPortalUser user;
  private long maxAttachment;
  private long maxActivity;
  private List<Map<String, Object>> attributes;

  @BeforeEach
  void setUp() {
    membership = projectExtractor.extractProjectDetailsAdmin(PROJECT_KEY);
    user = ReportPortalUserUtil.getRpUser("superadmin", UserRole.ADMINISTRATOR, OrganizationRole.MANAGER,
        ProjectRole.EDITOR, membership.getProjectId());
    maxAttachment = maxId("attachment");
    maxActivity = maxId("activity");
    attributes = jdbc.queryForList("SELECT attribute_id, value FROM project_attribute WHERE project_id = ?",
        membership.getProjectId());
  }

  @AfterEach
  void cleanUp() {
    latches.forEach(CountDownLatch::countDown);
    generator.delete(user, membership);
    jdbc.update("DELETE FROM attachment WHERE id > ?", maxAttachment);
    jdbc.update("DELETE FROM attachment_deletion WHERE id > ?", maxAttachment);
    jdbc.update("DELETE FROM activity WHERE id > ?", maxActivity);
    attributes.forEach(a -> jdbc.update("UPDATE project_attribute SET value = ? WHERE project_id = ? "
        + "AND attribute_id = ?", a.get("value"), membership.getProjectId(), a.get("attribute_id")));
  }

  @Test
  void startPackJobReportsItsStepsAndEndsDone() throws Exception {
    DemoJobStatus submitted = jobs.submitStartPack(user, membership);
    assertThat(submitted.state()).isIn(State.QUEUED, State.RUNNING);

    DemoJobStatus done = await(submitted.id());
    Map<String, Long> counts = reader.manifest().counts().packs().get("start");
    assertThat(done.state()).isEqualTo(State.DONE);
    assertThat(done.steps()).containsExactly("settings", "library", "launches", "dashboards", "tms");
    assertThat(done.launchesDone()).isEqualTo(counts.get("launches").intValue());
    assertThat(done.launchesTotal()).isEqualTo(counts.get("launches").intValue());
    assertThat(done.counts()).containsEntry("launches", counts.get("launches"))
        .containsEntry("runs", counts.get("runs")).containsEntry("dashboards", counts.get("dashboards"));
    assertThat(done.finishedAt()).isNotNull();

    String superadmin = oAuthHelper.getSuperadminToken();
    String outsider = oAuthHelper.getDefaultToken();
    mockMvc.perform(get("/v1/demo/jobs/" + done.id()).with(token(superadmin))).andExpect(status().isOk())
        .andExpect(jsonPath("$.state").value("DONE")).andExpect(jsonPath("$.launchesDone").value(5));
    mockMvc.perform(get("/v1/demo/jobs/" + done.id()).with(token(outsider))).andExpect(status().isNotFound());
    mockMvc.perform(get("/v1/demo/jobs/" + UUID.randomUUID()).with(token(superadmin)))
        .andExpect(status().isNotFound());
  }

  @Test
  void secondJobForTheSameProjectIsRejected() throws Exception {
    MembershipDetails project = fakeProject(990_001L);
    DemoJobStatus first = jobs.submit("test", project, blocking());
    assertThatThrownBy(() -> jobs.submit("test", project, progress -> Map.of()))
        .isInstanceOfSatisfying(ReportPortalException.class,
            e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.DEMO_DATA_CONFLICT));
    latches.forEach(CountDownLatch::countDown);
    assertThat(await(first.id()).state()).isEqualTo(State.DONE);
    assertThat(await(jobs.submit("test", project, progress -> Map.of()).id()).state()).isEqualTo(State.DONE);
  }

  @Test
  void projectLockedByAnotherInstanceIsRejected() {
    MembershipDetails project = fakeProject(990_002L);
    try (DemoProjectLock.Held other = projectLock.tryLock(990_002L).orElseThrow()) {
      assertThatThrownBy(() -> jobs.submit("test", project, progress -> Map.of()))
          .isInstanceOfSatisfying(ReportPortalException.class,
              e -> assertThat(e.getMessage()).isEqualTo("Demo data is already being generated in this project "
                  + "on another server. Wait until it is done."));
    }
    assertThat(projectLock.tryLock(990_002L)).hasValueSatisfying(DemoProjectLock.Held::close);
  }

  @Test
  void failedJobIsRolledBackAndReportsIt() throws Exception {
    DemoWorldGenerator target = AopTestUtils.getUltimateTargetObject(generator);
    Object tmsService = ReflectionTestUtils.getField(target, "tmsService");
    DemoWorldTmsService failing = mock(DemoWorldTmsService.class);
    when(failing.write(any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("TMS is down"));
    ReflectionTestUtils.setField(target, "tmsService", failing);
    DemoJobStatus status;
    try {
      status = await(jobs.submitStartPack(user, membership).id());
    } finally {
      ReflectionTestUtils.setField(target, "tmsService", tmsService);
    }
    assertThat(status.state()).isEqualTo(State.ROLLED_BACK);
    assertThat(status.step()).isEqualTo("tms");
    assertThat(status.message()).isEqualTo("Demo data generation failed; the data written by this call was removed");
    assertThat(status.counts()).containsEntry("launches", reader.manifest().counts().packs().get("start")
        .get("launches"));
    assertThat(jdbc.queryForObject("SELECT count(*) FROM launch WHERE project_id = ? AND uuid LIKE ?", Long.class,
        membership.getProjectId(), DemoUuids.PREFIX + "-%")).isZero();
  }

  @Test
  void fullQueueIsAnError() throws Exception {
    List<DemoJobStatus> accepted = new ArrayList<>();
    accepted.add(jobs.submit("test", fakeProject(990_100L), blocking()));
    awaitState(accepted.getFirst().id(), State.RUNNING);
    for (long project = 990_101L; project <= 990_104L; project++) {
      accepted.add(jobs.submit("test", fakeProject(project), progress -> Map.of()));
    }
    for (DemoJobStatus waiting : accepted.subList(1, accepted.size())) {
      assertThat(jobs.get(waiting.id())).hasValueSatisfying(job -> assertThat(job.state()).isEqualTo(State.QUEUED));
    }
    assertThatThrownBy(() -> jobs.submit("test", fakeProject(990_105L), progress -> Map.of()))
        .isInstanceOfSatisfying(ReportPortalException.class, e -> {
          assertThat(e.getErrorType()).isEqualTo(ErrorType.DEMO_DATA_BUSY);
          assertThat(e.getMessage()).isEqualTo(
              "Demo data is being generated or deleted elsewhere on this server. Try again in a few minutes.");
        });
    assertThat(projectLock.tryLock(990_105L)).hasValueSatisfying(DemoProjectLock.Held::close);
    latches.forEach(CountDownLatch::countDown);
    for (DemoJobStatus job : accepted) {
      assertThat(await(job.id()).state()).isEqualTo(State.DONE);
    }
  }

  private DemoWorldJobs.Work blocking() {
    CountDownLatch latch = new CountDownLatch(1);
    latches.add(latch);
    return progress -> {
      try {
        latch.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      return Map.of();
    };
  }

  private DemoJobStatus await(UUID id) throws InterruptedException {
    Instant deadline = Instant.now().plus(TIMEOUT);
    while (Instant.now().isBefore(deadline)) {
      DemoJobStatus status = jobs.get(id).orElseThrow();
      if (status.state().isFinal()) {
        return status;
      }
      Thread.sleep(200);
    }
    throw new AssertionError("Job " + id + " did not finish in " + TIMEOUT);
  }

  private void awaitState(UUID id, State state) throws InterruptedException {
    Instant deadline = Instant.now().plus(TIMEOUT);
    while (jobs.get(id).orElseThrow().state() != state && Instant.now().isBefore(deadline)) {
      Thread.sleep(50);
    }
    assertThat(jobs.get(id).orElseThrow().state()).isEqualTo(state);
  }

  private static MembershipDetails fakeProject(long id) {
    return MembershipDetails.builder().withProjectId(id).withProjectKey("fake-" + id).build();
  }

  private long maxId(String table) {
    return jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM " + table, Long.class);
  }
}
