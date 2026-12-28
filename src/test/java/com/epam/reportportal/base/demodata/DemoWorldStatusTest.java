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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.demodata.world.DemoJobStatus;
import com.epam.reportportal.base.demodata.world.DemoWorldJobs;
import com.epam.reportportal.base.demodata.world.DemoWorldReader;
import com.epam.reportportal.base.demodata.world.model.DemoOrg;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code GET /v1/demo/world}: what the world is in the default organization, and what blocks its generation.
 * Runs without the test transaction, because generation is a job on its own thread; everything is removed after each
 * test.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DemoWorldStatusTest extends BaseMvcTest {

  private static final String URL = "/v1/demo/world";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired
  private DemoWorldJobs jobs;

  @Autowired
  private JdbcTemplate jdbc;

  private final DemoWorldReader reader =
      new DemoWorldReader(new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);

  private String admin;
  private long orgId;
  private Long handMadeProjectId;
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
    if (handMadeProjectId != null) {
      mockMvc.perform(delete("/organizations/" + orgId + "/projects/" + handMadeProjectId).with(token(admin)));
    }
    mockMvc.perform(delete(URL).with(token(admin)));
    waitForTheWorldJob();
    jdbc.update("DELETE FROM attachment WHERE id > ?", maxAttachment);
    jdbc.update("DELETE FROM attachment_deletion WHERE id > ?", maxAttachment);
    jdbc.update("DELETE FROM activity WHERE id > ?", maxActivity);
  }

  @Test
  void emptyOrganizationHasNoBlockers() throws Exception {
    JsonNode world = readWorld();

    assertThat(world.get("organization").get("id").asLong()).isEqualTo(orgId);
    assertThat(world.get("generated").asBoolean()).isFalse();
    assertThat(world.get("blockers")).isEmpty();
    assertThat(world.path("job").isMissingNode()).as("no job").isTrue();
    DemoOrg org = reader.org();
    assertThat(world.get("projects")).hasSize(org.projects().size()).allSatisfy(p -> {
      assertThat(p.get("exists").asBoolean()).isFalse();
      assertThat(p.get("demo").asBoolean()).isFalse();
    });
    assertThat(world.get("people")).hasSize(org.people().size())
        .allSatisfy(p -> assertThat(p.get("exists").asBoolean()).isFalse());
  }

  @Test
  void projectWithAWorldSlugIsABlocker() throws Exception {
    DemoOrg.Project spec = reader.org().projects().stream().filter(DemoOrg.Project::createdByGenerator).findFirst()
        .orElseThrow();
    mockMvc.perform(post("/organizations/" + orgId + "/projects").with(token(admin))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"name\": \"" + spec.name() + "\", \"slug\": \"" + spec.slug() + "\"}"))
        .andExpect(status().isCreated());
    handMadeProjectId = jdbc.queryForObject("SELECT id FROM project WHERE slug = ? AND organization_id = ?",
        Long.class, spec.slug(), orgId);

    JsonNode world = readWorld();

    String blocker = "The organization already has a project '" + spec.name() + "'. Delete the demo world, or that "
        + "project, to generate the demo world.";
    assertThat(world.get("blockers")).extracting(JsonNode::asString).containsExactly(blocker);
    JsonNode project = project(world, spec.slug());
    assertThat(project.get("exists").asBoolean()).isTrue();
    assertThat(project.get("demo").asBoolean()).isFalse();
    String body = mockMvc.perform(post(URL).with(token(admin))).andExpect(status().isConflict()).andReturn()
        .getResponse().getContentAsString();
    assertThat(JSON.readTree(body).get("message").asString()).isEqualTo(blocker);
  }

  @Test
  void generatedWorldIsShownWithItsDemoData() throws Exception {
    String body = mockMvc.perform(post(URL).with(token(admin))).andExpect(status().isAccepted()).andReturn()
        .getResponse().getContentAsString();
    UUID id = UUID.fromString(JSON.readTree(body).get("id").asString());
    JsonNode running = readWorld();
    if (!running.path("job").isMissingNode()) {
      assertThat(running.get("job").get("id").asString()).isEqualTo(id.toString());
    }
    DemoJobStatus done = finished(id);
    assertThat(done.state()).as(done.message()).isEqualTo(DemoJobStatus.State.DONE);

    JsonNode world = readWorld();

    assertThat(world.get("generated").asBoolean()).isTrue();
    assertThat(world.path("job").isMissingNode()).as("no job").isTrue();
    // the world's own projects and people are not listed again
    assertThat(world.get("blockers")).extracting(JsonNode::asString)
        .containsExactly("The demo world is already in the instance. Delete it to generate it again.");
    for (DemoOrg.Project spec : reader.org().projects()) {
      JsonNode project = project(world, spec.slug());
      assertThat(project.get("exists").asBoolean()).as(spec.slug()).isTrue();
      assertThat(project.get("demo").asBoolean()).as(spec.slug()).isEqualTo(reader.packs().contains(spec.pack()));
    }
    assertThat(world.get("people")).allSatisfy(p -> assertThat(p.get("demo").asBoolean()).isTrue());
  }

  @Test
  void nonAdministratorIsForbidden() throws Exception {
    mockMvc.perform(get(URL).with(token(oAuthHelper.getDefaultToken()))).andExpect(status().isForbidden());
  }

  private JsonNode readWorld() throws Exception {
    return JSON.readTree(mockMvc.perform(get(URL).with(token(admin))).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString());
  }

  private static JsonNode project(JsonNode world, String slug) {
    for (JsonNode project : world.get("projects")) {
      if (slug.equals(project.get("slug").asString())) {
        return project;
      }
    }
    throw new AssertionError("No project " + slug);
  }

  private DemoJobStatus finished(UUID id) throws InterruptedException {
    Instant deadline = Instant.now().plus(Duration.ofMinutes(3));
    while (Instant.now().isBefore(deadline)) {
      DemoJobStatus status = jobs.get(id).orElseThrow();
      if (status.state().isFinal()) {
        return status;
      }
      Thread.sleep(200);
    }
    throw new AssertionError("World job did not finish");
  }

  private void waitForTheWorldJob() throws InterruptedException {
    Instant deadline = Instant.now().plus(Duration.ofMinutes(3));
    while (jobs.active(-orgId).isPresent()) {
      if (Instant.now().isAfter(deadline)) {
        throw new AssertionError("World job did not finish");
      }
      Thread.sleep(200);
    }
  }

  private long maxId(String table) {
    return jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM " + table, Long.class);
  }
}
