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
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.demodata.world.DemoJobStatus;
import com.epam.reportportal.base.demodata.world.DemoUuids;
import com.epam.reportportal.base.demodata.world.DemoWorldJobs;
import com.epam.reportportal.base.demodata.world.DemoWorldOrgService;
import com.epam.reportportal.base.demodata.world.DemoWorldReader;
import com.epam.reportportal.base.demodata.world.model.DemoOrg;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The demo world endpoints with the bundled world (the start pack's project and people) in the default organization.
 * Runs without the test transaction, because generation is a job on its own thread; everything is removed after each
 * test.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DemoWorldControllerTest extends BaseMvcTest {

  private static final String URL = "/v1/demo/world";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired
  private DemoWorldJobs jobs;

  @Autowired
  private JdbcTemplate jdbc;

  private final DemoWorldReader reader =
      new DemoWorldReader(new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);

  @Autowired
  private DemoWorldOrgService worldService;

  @TempDir
  Path dir;

  private Long existingProjectId;
  private String admin;
  private long orgId;
  private long maxAttachment;
  private long maxActivity;

  @BeforeEach
  void setUp() {
    admin = oAuthHelper.getSuperadminToken();
    orgId = jdbc.queryForObject("SELECT id FROM organization WHERE slug = 'my-organization'", Long.class);
    maxAttachment = maxId("attachment");
    maxActivity = maxId("activity");
  }

  @AfterEach
  void cleanUp() throws Exception {
    if (existingProjectId != null) {
      mockMvc.perform(MockMvcRequestBuilders.delete("/organizations/" + orgId + "/projects/" + existingProjectId)
          .with(token(admin)));
    }
    mockMvc.perform(delete(URL).with(token(admin)));
    jdbc.update("DELETE FROM filter WHERE name = 'hand-made filter'");
    mockMvc.perform(delete(URL).with(token(admin)));
    jdbc.update("DELETE FROM attachment WHERE id > ?", maxAttachment);
    jdbc.update("DELETE FROM attachment_deletion WHERE id > ?", maxAttachment);
    jdbc.update("DELETE FROM activity WHERE id > ?", maxActivity);
  }

  @Test
  void generatesPeopleProjectsRolesAndDemoDataWithoutMail() throws Exception {
    DemoJobStatus done = generate();
    assertThat(done.state()).isEqualTo(DemoJobStatus.State.DONE);
    assertThat(done.steps()).startsWith("projects", "people");

    DemoOrg world = reader.org();
    assertThat(done.counts()).containsEntry("users", (long) world.people().size())
        .containsEntry("projects", world.projects().stream().filter(DemoOrg.Project::createdByGenerator).count());
    for (DemoOrg.Person person : world.people()) {
      Map<String, Object> user = jdbc.queryForMap("SELECT id, external_id, password, full_name FROM users "
          + "WHERE email = ?", person.email());
      assertThat(user.get("external_id")).isEqualTo(person.externalId());
      assertThat(user.get("password")).isNull();
      assertThat(user.get("full_name")).isEqualTo(person.fullName());
      Long userId = ((Number) user.get("id")).longValue();
      assertThat(jdbc.queryForObject("SELECT organization_role::text FROM organization_user WHERE user_id = ? "
          + "AND organization_id = ?", String.class, userId, orgId)).isEqualTo(person.orgRole());
      person.projects().forEach((slug, role) -> assertThat(jdbc.queryForObject("SELECT pu.project_role::text "
          + "FROM project_user pu JOIN project p ON p.id = pu.project_id WHERE pu.user_id = ? AND p.slug = ? "
          + "AND p.organization_id = ?", String.class, userId, slug, orgId)).isEqualTo(role));
    }
    for (DemoOrg.Project project : world.projects()) {
      Long projectId = jdbc.queryForObject("SELECT id FROM project WHERE slug = ? AND organization_id = ? "
          + "AND name = ?", Long.class, project.slug(), orgId, project.name());
      assertThat(jdbc.queryForObject("SELECT count(*) FROM launch WHERE project_id = ? AND uuid LIKE ? "
              + "AND test_plan_id IS NULL", Long.class, projectId, DemoUuids.PREFIX + "-%"))
          .isEqualTo(reader.manifest().counts().packs().get(project.pack()).get("launches"));
    }
    verifyNoInteractions(mailServiceFactory);
  }

  @Test
  void secondGenerateAnswers409() throws Exception {
    generate();
    String body = mockMvc.perform(post(URL).with(token(admin))).andExpect(status().isConflict()).andReturn()
        .getResponse().getContentAsString();
    assertThat(JSON.readTree(body).get("message").asString())
        .isEqualTo("The demo world is already in the instance. Delete it to generate it again.");
  }

  @Test
  void deleteRemovesTheWorld() throws Exception {
    generate();
    JsonNode deleted = JSON.readTree(mockMvc.perform(delete(URL).with(token(admin))).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString());
    DemoOrg world = reader.org();
    assertThat(deleted.get("users").asInt()).isEqualTo(world.people().size());
    assertThat(deleted.get("kept")).isEmpty();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE external_id LIKE ?", Long.class,
        world.markers().userExternalIdPrefix() + "%")).isZero();
    for (DemoOrg.Project project : world.projects()) {
      assertThat(jdbc.queryForObject("SELECT count(*) FROM project WHERE slug = ? AND organization_id = ?",
          Long.class, project.slug(), orgId)).isZero();
    }
    verifyNoInteractions(mailServiceFactory);

    assertThat(generate().state()).isEqualTo(DemoJobStatus.State.DONE);
  }

  @Test
  void handMadeObjectBlocksTheDeleteAndNothingIsDeleted() throws Exception {
    generate();
    DemoOrg.Project project = reader.org().projects().getFirst();
    Long projectId = jdbc.queryForObject("SELECT id FROM project WHERE slug = ? AND organization_id = ?", Long.class,
        project.slug(), orgId);
    Long id = jdbc.queryForObject("INSERT INTO owned_entity (owner, project_id) VALUES ('superadmin', ?) "
        + "RETURNING id", Long.class, projectId);
    jdbc.update("INSERT INTO filter (id, name, target, description) VALUES (?, 'hand-made filter', 'Launch', "
        + "'mine')", id);
    long launches = jdbc.queryForObject("SELECT count(*) FROM launch WHERE project_id = ?", Long.class, projectId);

    String body = mockMvc.perform(delete(URL).with(token(admin))).andExpect(status().isConflict()).andReturn()
        .getResponse().getContentAsString();
    assertThat(JSON.readTree(body).get("message").asString()).startsWith("Nothing was deleted: project '"
        + project.name() + "' holds 1 object(s) that are not demo data, e.g. filter 'hand-made filter'");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM launch WHERE project_id = ?", Long.class, projectId))
        .isEqualTo(launches);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE external_id LIKE ?", Long.class,
        reader.org().markers().userExternalIdPrefix() + "%")).isEqualTo(reader.org().people().size());
  }

  /**
   * A world whose project already exists (like quality-hub for the hero pack): generate writes the demo data into it,
   * delete removes the demo data by markers and keeps the project and a hand-made object in it.
   */
  @Test
  void deleteCleansTheDemoDataOfAnExistingProjectAndKeepsTheProject() throws Exception {
    DemoWorldOrgService target = AopTestUtils.getUltimateTargetObject(worldService);
    Object classpathReader = ReflectionTestUtils.getField(target, "reader");
    ReflectionTestUtils.setField(target, "reader", existingProjectWorld());
    try {
      DemoOrg.Project spec = reader.org().projects().getFirst();
      mockMvc.perform(post("/organizations/" + orgId + "/projects").with(token(admin))
          .contentType(MediaType.APPLICATION_JSON)
          .content("{\"name\": \"" + spec.name() + "\", \"slug\": \"" + spec.slug() + "\"}"))
          .andExpect(status().isCreated());
      Long projectId = jdbc.queryForObject("SELECT id FROM project WHERE slug = ? AND organization_id = ?",
          Long.class, spec.slug(), orgId);
      existingProjectId = projectId;
      generate();
      assertThat(jdbc.queryForObject("SELECT count(*) FROM launch WHERE project_id = ? AND uuid LIKE ?", Long.class,
          projectId, DemoUuids.PREFIX + "-%")).isPositive();
      Long ownedId = jdbc.queryForObject("INSERT INTO owned_entity (owner, project_id) VALUES ('superadmin', ?) "
          + "RETURNING id", Long.class, projectId);
      jdbc.update("INSERT INTO filter (id, name, target, description) VALUES (?, 'hand-made filter', 'Launch', "
          + "'mine')", ownedId);

      JsonNode deleted = JSON.readTree(mockMvc.perform(delete(URL).with(token(admin))).andExpect(status().isOk())
          .andReturn().getResponse().getContentAsString());
      assertThat(deleted.get("projects")).isEmpty();
      assertThat(deleted.get("existingProjects").get(0).asString()).isEqualTo(spec.name());
      assertThat(deleted.get("users").asInt()).isEqualTo(reader.org().people().size());
      assertThat(jdbc.queryForObject("SELECT count(*) FROM project WHERE id = ?", Long.class, projectId)).isOne();
      assertThat(jdbc.queryForObject("SELECT count(*) FROM launch WHERE project_id = ?", Long.class, projectId))
          .isZero();
      assertThat(jdbc.queryForObject("SELECT count(*) FROM tms_test_case WHERE project_id = ?", Long.class,
          projectId)).isZero();
      assertThat(jdbc.queryForObject("SELECT count(*) FROM filter WHERE name = 'hand-made filter'", Long.class))
          .isOne();
    } finally {
      ReflectionTestUtils.setField(target, "reader", classpathReader);
    }
  }

  /**
   * The bundled world with its project marked as existing (not created by the generator).
   */
  private DemoWorldReader existingProjectWorld() throws Exception {
    List<String> paths = new ArrayList<>(reader.manifest().files().keySet());
    paths.add(DemoWorldReader.MANIFEST_FILE);
    for (String path : paths) {
      Path target = dir.resolve(path);
      Files.createDirectories(target.getParent());
      try (InputStream in = reader.resource(path).getInputStream()) {
        Files.write(target, in.readAllBytes());
      }
    }
    Path org = dir.resolve("org.json");
    ObjectNode tree = (ObjectNode) JSON.readTree(Files.readString(org));
    ((ArrayNode) tree.get("projects")).forEach(p -> ((ObjectNode) p).put("createdByGenerator", false));
    Files.writeString(org, JSON.writeValueAsString(tree));
    return new DemoWorldReader(new DefaultResourceLoader(), "file:" + dir.toAbsolutePath());
  }

  @Test
  void nonAdministratorIsForbidden() throws Exception {
    String user = oAuthHelper.getDefaultToken();
    mockMvc.perform(post(URL).with(token(user))).andExpect(status().isForbidden());
    mockMvc.perform(delete(URL).with(token(user))).andExpect(status().isForbidden());
    assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE external_id LIKE ?", Long.class,
        reader.org().markers().userExternalIdPrefix() + "%")).isZero();
  }

  private DemoJobStatus generate() throws Exception {
    ResultActions result = mockMvc.perform(post(URL).with(token(admin))).andExpect(status().isAccepted());
    UUID id = UUID.fromString(JSON.readTree(result.andReturn().getResponse().getContentAsString()).get("id")
        .asString());
    Instant deadline = Instant.now().plus(Duration.ofMinutes(3));
    while (Instant.now().isBefore(deadline)) {
      DemoJobStatus status = jobs.get(id).orElseThrow();
      if (status.state().isFinal()) {
        assertThat(status.state()).as(status.message()).isEqualTo(DemoJobStatus.State.DONE);
        return status;
      }
      Thread.sleep(200);
    }
    throw new AssertionError("World job did not finish");
  }

  private long maxId(String table) {
    return jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM " + table, Long.class);
  }
}
