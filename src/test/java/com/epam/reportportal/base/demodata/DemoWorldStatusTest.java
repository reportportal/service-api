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
import com.epam.reportportal.base.demodata.world.DemoWorldReader;
import com.epam.reportportal.base.demodata.world.model.DemoOrg;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;

/**
 * {@code GET /v1/demo/world}: what the world is in the default organization, and what blocks its generation. Uses the
 * bundled world with Quality Hub (the hero pack) marked as an existing project that is not there, which keeps the
 * generation short.
 */
class DemoWorldStatusTest extends DemoWorldTestSupport {

  @TempDir
  Path dir;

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
  void emptyOrganizationHasNoBlockers() throws Exception {
    JsonNode world = readWorld();

    assertThat(world.get("organization").get("id").asLong()).isEqualTo(orgId);
    assertThat(world.get("generated").asBoolean()).isFalse();
    assertThat(world.get("blockers")).isEmpty();
    assertThat(world.path("job").isMissingNode()).as("no job").isTrue();
    DemoOrg org = light.org();
    assertThat(world.get("projects")).hasSize(org.projects().size()).allSatisfy(p -> {
      assertThat(p.get("exists").asBoolean()).isFalse();
      assertThat(p.get("demo").asBoolean()).isFalse();
    });
  }

  /**
   * A project with the slug of a demo project blocks the generation; with another name it is not demo data. (With the
   * name of the demo project too it would count as demo data: the project carries no marker.)
   */
  @Test
  void projectWithAWorldSlugIsABlocker() throws Exception {
    DemoOrg.Project spec = light.org().projects().stream().filter(DemoOrg.Project::createdByGenerator).findFirst()
        .orElseThrow();
    createProject("My own project", spec.slug());

    JsonNode world = readWorld();

    String blocker = "The organization already has a project '" + spec.name() + "'. Delete it to generate the demo "
        + "data.";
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
    DemoJobStatus done = await(id);
    assertThat(done.state()).as(done.message()).isEqualTo(DemoJobStatus.State.DONE);

    JsonNode world = readWorld();

    assertThat(world.get("generated").asBoolean()).isTrue();
    assertThat(world.path("job").isMissingNode()).as("no job").isTrue();
    // each project the world created is a blocker
    assertThat(world.get("blockers")).extracting(JsonNode::asString).containsExactlyElementsOf(
        light.org().projects().stream().filter(DemoOrg.Project::createdByGenerator)
            .map(p -> "The organization already has a project '" + p.name() + "'. Delete it to generate the demo "
                + "data.").toList());
    for (DemoOrg.Project spec : light.org().projects()) {
      JsonNode project = project(world, spec.slug());
      assertThat(project.get("exists").asBoolean()).as(spec.slug()).isEqualTo(spec.createdByGenerator());
      assertThat(project.get("demo").asBoolean()).as(spec.slug()).isEqualTo(spec.createdByGenerator());
    }
  }

  /**
   * A generated project stays demo data while it exists with its name and slug, also when its launches, runs and
   * dashboards are gone (here: removed by the project's own Delete Demo Data): the delete then still removes it, and
   * generate is possible again.
   */
  @Test
  void generatedProjectEmptiedByHandIsStillDemoData() throws Exception {
    generateAndWait(URL);
    DemoOrg.Project start = light.org().projects().stream().filter(p -> "start".equals(p.pack())).findFirst()
        .orElseThrow();
    String key = jdbc.queryForObject("SELECT key FROM project WHERE id = ?", String.class, projectId(start.slug()));
    mockMvc.perform(delete("/v1/demo/" + key).with(token(admin))).andExpect(status().isOk());
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?", projectId(start.slug())))
        .as("the launches and runs of " + start.slug() + " are gone").isZero();

    JsonNode world = readWorld();

    assertThat(project(world, start.slug()).get("demo").asBoolean()).isTrue();
    DemoJobStatus deleted = await(jobId(mockMvc.perform(delete(URL).with(token(admin)))
        .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString()));
    assertThat(deleted.state()).as(deleted.message()).isEqualTo(DemoJobStatus.State.DONE);
    JsonNode after = readWorld();
    assertThat(after.get("blockers")).isEmpty();
    assertThat(after.get("projects")).allSatisfy(p -> assertThat(p.get("exists").asBoolean()).isFalse());
  }

  /**
   * Demo data in one organization does not block another one: the check is per organization.
   */
  @Test
  void worldInAnotherOrganizationDoesNotBlock() throws Exception {
    long other = jdbc.queryForObject("INSERT INTO organization (name, slug, organization_type) VALUES ('Demo test "
        + "organization', 'demo-test-organization', 'INTERNAL') RETURNING id", Long.class);
    String inOther = URL + "?orgId=" + other;
    generateAndWait(URL);
    try {
      assertThat(readWorld(inOther).get("blockers")).isEmpty();
      generateAndWait(inOther);
      JsonNode world = readWorld(inOther);
      assertThat(world.get("organization").get("id").asLong()).isEqualTo(other);
      assertThat(world.get("generated").asBoolean()).isTrue();
    } finally {
      MockHttpServletResponse response = mockMvc.perform(delete(inOther).with(token(admin))).andReturn().getResponse();
      if (response.getStatus() == 202) {
        await(jobId(response.getContentAsString()));
      }
      jdbc.update("DELETE FROM organization WHERE id = ?", other);
    }
  }

  private void generateAndWait(String url) throws Exception {
    DemoJobStatus done = await(jobId(mockMvc.perform(post(url).with(token(admin))).andExpect(status().isAccepted())
        .andReturn().getResponse().getContentAsString()));
    assertThat(done.state()).as(done.message()).isEqualTo(DemoJobStatus.State.DONE);
  }

  private static UUID jobId(String body) throws Exception {
    return UUID.fromString(JSON.readTree(body).get("id").asString());
  }

  @Test
  void nonAdministratorIsForbidden() throws Exception {
    mockMvc.perform(get(URL).with(token(oAuthHelper.getDefaultToken()))).andExpect(status().isForbidden());
  }

  private JsonNode readWorld() throws Exception {
    return readWorld(URL);
  }

  private JsonNode readWorld(String url) throws Exception {
    return JSON.readTree(mockMvc.perform(get(url).with(token(admin))).andExpect(status().isOk()).andReturn()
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
}
