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
import com.epam.reportportal.base.demodata.world.DemoUuids;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * The project level: the Quick sample (start pack) as a job, replaced by the Full demo (hero pack) in one job, then
 * deleted, in a project of the default organization. One hero generation, so it takes a minute or two.
 */
class DemoProjectPacksTest extends DemoWorldTestSupport {

  private Long projectId;
  private String url;

  @BeforeEach
  void project() throws Exception {
    projectId = createProject("Demo Pack Flow", "demo-pack-flow");
    url = "/v1/demo/" + jdbc.queryForObject("SELECT key FROM project WHERE id = ?", String.class, projectId);
  }

  @Test
  void quickSampleThenFullDemoInsteadThenDelete() throws Exception {
    Map<String, Long> start = reader.manifest().counts().packs().get("start");
    Map<String, Long> hero = reader.manifest().counts().packs().get("hero");

    UUID startJob = submit(url + "/packs/start");
    JsonNode running = read(url);
    if (!running.path("job").isMissingNode()) {
      assertThat(running.get("job").get("id").asString()).isEqualTo(startJob.toString());
      String busy = mockMvc.perform(delete(url).with(token(admin))).andExpect(status().isConflict()).andReturn()
          .getResponse().getContentAsString();
      assertThat(JSON.readTree(busy).get("message").asString())
          .isEqualTo("Demo data is being generated in this project. Wait until it is done.");
    }
    DemoJobStatus started = await(startJob);
    assertThat(started.state()).as(started.message()).isEqualTo(DemoJobStatus.State.DONE);
    assertThat(started.kind()).isEqualTo("start-pack");
    assertThat(read(url).get("pack").asString()).isEqualTo("start");

    mockMvc.perform(post(url + "/packs/hero").with(token(admin))).andExpect(status().isConflict());

    DemoJobStatus replaced = await(submit(url + "/packs/hero?replace=true"));
    assertThat(replaced.state()).as(replaced.message()).isEqualTo(DemoJobStatus.State.DONE);
    assertThat(replaced.kind()).isEqualTo("hero-pack");
    assertThat(replaced.steps()).startsWith("delete", "settings");
    assertThat(replaced.counts()).containsEntry("replacedLaunches", start.get("launches"))
        .containsEntry("launches", hero.get("launches"));
    JsonNode after = read(url);
    assertThat(after.get("pack").asString()).isEqualTo("hero");
    assertThat(after.path("job").isMissingNode()).isTrue();
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ? AND uuid LIKE ? AND test_plan_id IS NULL",
        projectId, DemoUuids.PREFIX + "-%")).isEqualTo(hero.get("launches"));
    assertThat(count("SELECT count(*) FROM tms_test_case WHERE project_id = ?", projectId))
        .isEqualTo(hero.get("cases"));

    JsonNode deleted = JSON.readTree(mockMvc.perform(delete(url).with(token(admin))).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString());
    assertThat(deleted.get("launches").asLong()).isEqualTo(hero.get("launches"));
    assertThat(read(url).path("pack").isMissingNode()).isTrue();
    assertThat(count("SELECT count(*) FROM launch WHERE project_id = ?", projectId)).isZero();
    assertThat(count("SELECT count(*) FROM tms_test_case WHERE project_id = ?", projectId)).isZero();
  }

  private UUID submit(String path) throws Exception {
    String body = mockMvc.perform(post(path).with(token(admin))).andExpect(status().isAccepted()).andReturn()
        .getResponse().getContentAsString();
    return UUID.fromString(JSON.readTree(body).get("id").asString());
  }

  private JsonNode read(String path) throws Exception {
    return JSON.readTree(mockMvc.perform(get(path).with(token(admin))).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString());
  }
}
