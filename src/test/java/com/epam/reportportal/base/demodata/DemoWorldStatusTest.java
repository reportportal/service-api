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
    assertThat(world.get("people")).hasSize(org.people().size())
        .allSatisfy(p -> assertThat(p.get("exists").asBoolean()).isFalse());
  }

  @Test
  void projectWithAWorldSlugIsABlocker() throws Exception {
    DemoOrg.Project spec = light.org().projects().stream().filter(DemoOrg.Project::createdByGenerator).findFirst()
        .orElseThrow();
    createProject(spec.name(), spec.slug());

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
    DemoJobStatus done = await(id);
    assertThat(done.state()).as(done.message()).isEqualTo(DemoJobStatus.State.DONE);

    JsonNode world = readWorld();

    assertThat(world.get("generated").asBoolean()).isTrue();
    assertThat(world.path("job").isMissingNode()).as("no job").isTrue();
    // the world's own projects and people are not listed again
    assertThat(world.get("blockers")).extracting(JsonNode::asString)
        .containsExactly("The demo world is already in the instance. Delete it to generate it again.");
    for (DemoOrg.Project spec : light.org().projects()) {
      JsonNode project = project(world, spec.slug());
      assertThat(project.get("exists").asBoolean()).as(spec.slug()).isEqualTo(spec.createdByGenerator());
      assertThat(project.get("demo").asBoolean()).as(spec.slug()).isEqualTo(spec.createdByGenerator());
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
}
