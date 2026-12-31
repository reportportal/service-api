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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.demodata.world.DemoJobStatus;
import com.epam.reportportal.base.demodata.world.DemoClock;
import com.epam.reportportal.base.demodata.world.DemoUuids;
import com.epam.reportportal.base.demodata.world.DemoWorldGenerator;
import com.epam.reportportal.base.demodata.world.DemoWorldOrgService;
import com.epam.reportportal.base.demodata.world.DemoWorldReader;
import com.epam.reportportal.base.demodata.world.DemoWorldTmsLibraryWriter.TmsLibrary;
import com.epam.reportportal.base.demodata.world.DemoWorldTmsService;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.demodata.world.model.DemoOrg;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.node.ObjectNode;

/**
 * The demo world endpoints in the default organization, with the bundled world where Quality Hub (the hero pack) is
 * marked as an existing project and is not there: the world creates the two other projects and writes the start and
 * team packs, which keeps these tests short. The whole world, hero included, is covered by {@link DemoWorldPacksTest}.
 */
class DemoWorldControllerTest extends DemoWorldTestSupport {

  @TempDir
  Path dir;

  @Autowired
  private DemoWorldGenerator generator;

  private DemoWorldReader bundled;
  private DemoWorldReader light;

  @BeforeEach
  void withoutTheHero() throws Exception {
    light = worldCopy(dir.resolve("without-hero"), existing("hero"));
    bundled = useWorld(light);
  }

  @AfterEach
  void bundledWorld() {
    useWorld(bundled);
  }

  @Test
  void generatesProjectsAndDemoDataWithoutUsersOrMail() throws Exception {
    long users = count("SELECT count(*) FROM users");
    long orgMembers = count("SELECT count(*) FROM organization_user WHERE organization_id = ?", orgId);
    DemoJobStatus done = generate();
    assertThat(done.steps()).startsWith("projects");

    DemoOrg world = light.org();
    List<DemoOrg.Project> generated = world.projects().stream().filter(DemoOrg.Project::createdByGenerator).toList();
    assertThat(done.counts()).containsEntry("projects", (long) generated.size())
        .containsEntry("packs", (long) generated.size()).doesNotContainKey("users");
    assertThat(done.notes()).containsExactly("Project 'Demo Quality Hub' does not exist in the organization; it "
        + "was skipped.");
    assertThat(count("SELECT count(*) FROM users")).as("no user is created").isEqualTo(users);
    assertThat(count("SELECT count(*) FROM organization_user WHERE organization_id = ?", orgId))
        .as("no one joins the organization").isEqualTo(orgMembers);
    for (DemoOrg.Project project : generated) {
      Long projectId = jdbc.queryForObject("SELECT id FROM project WHERE slug = ? AND organization_id = ? "
          + "AND name = ?", Long.class, project.slug(), orgId, project.name());
      assertThat(count("SELECT count(*) FROM launch WHERE project_id = ? AND uuid LIKE ? AND test_plan_id IS NULL",
          projectId, DemoUuids.PREFIX + "-%"))
          .isEqualTo(reader.manifest().counts().packs().get(project.pack()).get("launches"));
    }
    verifyNoInteractions(mailServiceFactory);
  }

  @Test
  void secondGenerateAnswers409NamingEveryProject() throws Exception {
    generate();
    long projects = count("SELECT count(*) FROM project");
    String body = mockMvc.perform(post(URL).with(token(admin))).andExpect(status().isConflict()).andReturn()
        .getResponse().getContentAsString();
    String all = String.join(" ", light.org().projects().stream().filter(DemoOrg.Project::createdByGenerator)
        .map(p -> "The organization already has a project '" + p.name() + "'. Delete it to generate the demo data.")
        .toList());
    assertThat(JSON.readTree(body).get("message").asString()).isEqualTo(all);
    assertThat(count("SELECT count(*) FROM project")).as("nothing is created").isEqualTo(projects);
  }

  @Test
  void deleteRemovesTheWorld() throws Exception {
    String login = "joyce.byers@example.com";
    String externalId = "demo-kit:qa-lead";
    jdbc.update("INSERT INTO users (login, email, role, type, full_name, expired, external_id) VALUES (?, ?, 'USER', "
        + "'INTERNAL', 'Joyce Byers', FALSE, ?)", login, login, externalId);
    try {
      Long earlier = jdbc.queryForObject("SELECT id FROM users WHERE login = ?", Long.class, login);
      deleteRemovesTheWorldAndNoUser();
      assertThat(jdbc.queryForObject("SELECT external_id FROM users WHERE id = ?", String.class, earlier))
          .as("a user that an earlier build created survives delete unchanged").isEqualTo(externalId);
    } finally {
      jdbc.update("DELETE FROM users WHERE login = ?", login);
    }
  }

  private void deleteRemovesTheWorldAndNoUser() throws Exception {
    long users = count("SELECT count(*) FROM users");
    assertThat(generate().state()).as("a user from an earlier build does not block generate")
        .isEqualTo(DemoJobStatus.State.DONE);
    DemoJobStatus deleted = deleteWorld();
    DemoOrg world = light.org();
    assertThat(deleted.kind()).isEqualTo("world-delete");
    assertThat(deleted.steps()).containsExactly("existing projects", "projects");
    assertThat(deleted.counts()).doesNotContainKey("users")
        .containsEntry("projects", 2L).containsEntry("existingProjects", 0L).containsEntry("kept", 0L);
    assertThat(deleted.notes()).isEmpty();
    assertThat(count("SELECT count(*) FROM users")).as("no user is deleted").isEqualTo(users);
    for (DemoOrg.Project project : world.projects()) {
      assertThat(count("SELECT count(*) FROM project WHERE slug = ? AND organization_id = ?", project.slug(),
          orgId)).isZero();
    }
    verifyNoInteractions(mailServiceFactory);

    assertThat(generate().state()).isEqualTo(DemoJobStatus.State.DONE);
  }

  @Test
  void handMadeObjectBlocksTheDeleteAndNothingIsDeleted() throws Exception {
    generate();
    DemoOrg.Project project = light.org().projects().stream().filter(DemoOrg.Project::createdByGenerator)
        .findFirst().orElseThrow();
    Long projectId = projectId(project.slug());
    addHandMadeFilter(projectId);
    long launches = count("SELECT count(*) FROM launch WHERE project_id = ?", projectId);

    String body = mockMvc.perform(delete(URL).with(token(admin))).andExpect(status().isConflict()).andReturn()
        .getResponse().getContentAsString();
    assertThat(JSON.readTree(body).get("message").asString()).startsWith("Nothing was deleted: project '"
        + project.name() + "' holds 1 object(s) that are not demo data, e.g. filter 'hand-made filter'");
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?", projectId)).isEqualTo(launches);
    assertThat(count("SELECT count(*) FROM project WHERE id = ?", projectId)).isOne();
  }

  /**
   * A world whose project already exists (like Quality Hub for the hero pack): generate writes the demo data into it,
   * delete removes the demo data by markers and keeps the project and a hand-made object in it.
   */
  @Test
  void deleteCleansTheDemoDataOfAnExistingProjectAndKeepsTheProject() throws Exception {
    DemoOrg.Project spec = light.org().projects().stream().filter(p -> "start".equals(p.pack())).findFirst()
        .orElseThrow();
    withWorld(worldCopy(dir.resolve("edited"), existing("hero").andThen(existing(spec.pack()))), () -> {
      Long projectId = createProject(spec.name(), spec.slug());
      generate();
      assertThat(count("SELECT count(*) FROM launch WHERE project_id = ? AND uuid LIKE ?", projectId,
          DemoUuids.PREFIX + "-%")).isPositive();
      addHandMadeFilter(projectId);

      DemoJobStatus deleted = deleteWorld();
      assertThat(deleted.counts()).containsEntry("projects", 1L).containsEntry("existingProjects", 1L);
      assertThat(deleted.notes()).contains("Project '" + spec.name() + "' keeps its other data; its demo data was "
          + "deleted.");
      assertThat(count("SELECT count(*) FROM project WHERE id = ?", projectId)).isOne();
      assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?", projectId)).isZero();
      assertThat(count("SELECT count(*) FROM tms_test_case WHERE project_id = ?", projectId)).isZero();
      assertThat(count("SELECT count(*) FROM filter WHERE name = 'hand-made filter'")).isOne();
    });
  }

  /**
   * The team pack fails after the start pack was written into an existing project: the job removes that demo data
   * too, with the project it created, and the project stays.
   */
  @Test
  void failedPackRemovesWhatTheWorldWroteIntoExistingProjects() throws Exception {
    DemoOrg.Project spec = light.org().projects().stream().filter(p -> "start".equals(p.pack())).findFirst()
        .orElseThrow();
    DemoTms team = reader.pack("team").tms();
    DemoWorldGenerator target = AopTestUtils.getUltimateTargetObject(generator);
    DemoWorldTmsService real = (DemoWorldTmsService) ReflectionTestUtils.getField(target, "tmsService");
    DemoWorldTmsService failing = mock(DemoWorldTmsService.class);
    when(failing.write(any(), any(), any(), any(), any())).thenAnswer(call -> {
      DemoTms tms = call.getArgument(0);
      if (team.equals(tms)) {
        throw new IllegalStateException("TMS is down");
      }
      return real.write(tms, call.<TmsLibrary>getArgument(1), call.<DemoClock>getArgument(2),
          call.<ReportPortalUser>getArgument(3), call.<MembershipDetails>getArgument(4));
    });
    withWorld(worldCopy(dir.resolve("edited"), existing("hero").andThen(existing(spec.pack()))), () -> {
      Long projectId = createProject(spec.name(), spec.slug());
      long users = count("SELECT count(*) FROM users");
      ReflectionTestUtils.setField(target, "tmsService", failing);
      DemoJobStatus failed;
      try {
        failed = generateToTheEnd();
      } finally {
        ReflectionTestUtils.setField(target, "tmsService", real);
      }
      assertThat(failed.state()).as(failed.message()).isEqualTo(DemoJobStatus.State.ROLLED_BACK);
      assertThat(count("SELECT count(*) FROM project WHERE id = ?", projectId)).isOne();
      assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?", projectId)).isZero();
      assertThat(count("SELECT count(*) FROM tms_test_case WHERE project_id = ?", projectId)).isZero();
      assertThat(count("SELECT count(*) FROM owned_entity WHERE project_id = ?", projectId)).isZero();
      for (DemoOrg.Project created : light.org().projects()) {
        if (!created.slug().equals(spec.slug())) {
          assertThat(count("SELECT count(*) FROM project WHERE slug = ? AND organization_id = ?", created.slug(),
              orgId)).as(created.slug()).isZero();
        }
      }
      assertThat(count("SELECT count(*) FROM users")).isEqualTo(users);

      assertThat(generate().state()).isEqualTo(DemoJobStatus.State.DONE);
    });
  }

  /**
   * The world jobs run on their own thread, without the transaction and the open session of a request: each project
   * create or delete must still run in a transaction, as behind its endpoint.
   */
  @Test
  void projectChangesOfTheWorldJobsRunInATransaction() throws Exception {
    DemoWorldOrgService target = AopTestUtils.getUltimateTargetObject(worldService);
    Map<String, Boolean> calls = new java.util.concurrent.ConcurrentHashMap<>();
    List<String> fields = List.of("projectHandler");
    Map<String, Object> real = new java.util.HashMap<>();
    for (String field : fields) {
      Object handler = ReflectionTestUtils.getField(target, field);
      real.put(field, handler);
      Class<?> type = target.getClass().getDeclaredField(field).getType();
      ReflectionTestUtils.setField(target, field, mock(type, call -> {
        calls.merge(call.getMethod().getName(), TransactionSynchronizationManager.isActualTransactionActive(),
            Boolean::logicalAnd);
        try {
          return call.getMethod().invoke(handler, call.getArguments());
        } catch (InvocationTargetException e) {
          throw e.getCause();
        }
      }));
    }
    try {
      generate();
      deleteWorld();
    } finally {
      real.forEach((field, handler) -> ReflectionTestUtils.setField(target, field, handler));
    }
    assertThat(calls).containsOnlyKeys("createProject", "deleteProject").allSatisfy((method, inTransaction) -> assertThat(inTransaction).as(method)
        .isTrue());
  }

  /**
   * A project whose pack this server does not bundle is created and stays empty; the job says so.
   */
  @Test
  void projectWhosePackIsNotBundledStaysEmpty() throws Exception {
    DemoOrg.Project spec = light.org().projects().stream().filter(p -> "team".equals(p.pack())).findFirst()
        .orElseThrow();
    withWorld(worldCopy(dir.resolve("edited"), existing("hero").andThen(org -> org.get("projects").forEach(p -> {
      if (spec.slug().equals(p.get("slug").asString())) {
        ((ObjectNode) p).put("pack", "not-bundled");
      }
    }))), () -> {
      DemoJobStatus done = generate();
      assertThat(done.counts()).containsEntry("projects", 2L).containsEntry("packs", 1L);
      assertThat(done.notes()).contains("Project '" + spec.name() + "' stays empty: its demo data 'not-bundled' is "
          + "not bundled with this server.");
      Long projectId = projectId(spec.slug());
      assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?", projectId)).isZero();
      assertThat(count("SELECT count(*) FROM tms_test_case WHERE project_id = ?", projectId)).isZero();

      DemoJobStatus deleted = deleteWorld();
      assertThat(deleted.counts()).containsEntry("projects", 2L);
      assertThat(count("SELECT count(*) FROM project WHERE id = ?", projectId)).isZero();
    });
  }

  @Test
  void nonAdministratorIsForbidden() throws Exception {
    String user = oAuthHelper.getDefaultToken();
    mockMvc.perform(post(URL).with(token(user))).andExpect(status().isForbidden());
    mockMvc.perform(delete(URL).with(token(user))).andExpect(status().isForbidden());
    for (DemoOrg.Project project : light.org().projects()) {
      assertThat(count("SELECT count(*) FROM project WHERE slug = ? AND organization_id = ?", project.slug(),
          orgId)).as(project.slug()).isZero();
    }
  }
}
