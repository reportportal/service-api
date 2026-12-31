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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.demodata.world.DemoJobStatus;
import com.epam.reportportal.base.demodata.world.DemoWorldJobs;
import com.epam.reportportal.base.demodata.world.DemoWorldOrgService;
import com.epam.reportportal.base.demodata.world.DemoWorldReader;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the demo world endpoint tests share: the jobs run on their own thread, so the tests run without the test
 * transaction and remove the world, the projects they created and the rows the jobs left after each test.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
abstract class DemoWorldTestSupport extends BaseMvcTest {

  static final String URL = "/v1/demo/world";
  static final JsonMapper JSON = JsonMapper.builder().build();
  static final Duration JOB_TIMEOUT = Duration.ofMinutes(15);

  @Autowired
  DemoWorldJobs jobs;

  @Autowired
  JdbcTemplate jdbc;

  @Autowired
  DemoWorldOrgService worldService;

  final DemoWorldReader reader = new DemoWorldReader(JsonMapper.builder().build(),
      new DefaultResourceLoader(), DemoWorldReader.DEFAULT_LOCATION);

  String admin;
  long orgId;
  private final List<Long> createdProjects = new ArrayList<>();
  private long maxAttachment;
  private long maxTmsAttachment;
  private long maxActivity;

  @BeforeEach
  void setUpWorld() {
    admin = oAuthHelper.getSuperadminToken();
    orgId = jdbc.queryForObject("SELECT id FROM organization WHERE slug = 'my-organization'", Long.class);
    maxAttachment = maxId("attachment");
    maxTmsAttachment = maxId("tms_attachment");
    maxActivity = maxId("activity");
  }

  @AfterEach
  void cleanUpWorld() throws Exception {
    for (Long id : createdProjects) {
      mockMvc.perform(MockMvcRequestBuilders.delete("/organizations/" + orgId + "/projects/" + id)
          .with(token(admin)));
    }
    deleteQuietly();
    jdbc.update("DELETE FROM filter WHERE name = 'hand-made filter'");
    deleteQuietly();
    jdbc.update("DELETE FROM attachment WHERE id > ?", maxAttachment);
    jdbc.update("DELETE FROM attachment_deletion WHERE id > ?", maxAttachment);
    jdbc.update("DELETE FROM tms_attachment WHERE id > ?", maxTmsAttachment);
    jdbc.update("DELETE FROM activity WHERE id > ?", maxActivity);
  }

  /**
   * Generates the world and waits until the job is done.
   */
  DemoJobStatus generate() throws Exception {
    MockHttpServletResponse response = mockMvc.perform(post(URL).with(token(admin)))
        .andExpect(status().isAccepted()).andReturn().getResponse();
    return awaitDone(response);
  }

  /**
   * Generates the world and waits until the job ends, whatever its state.
   */
  DemoJobStatus generateToTheEnd() throws Exception {
    return await(jobId(mockMvc.perform(post(URL).with(token(admin))).andExpect(status().isAccepted()).andReturn()
        .getResponse()));
  }

  /**
   * Deletes the world and waits until the job is done.
   */
  DemoJobStatus deleteWorld() throws Exception {
    MockHttpServletResponse response = mockMvc.perform(delete(URL).with(token(admin)))
        .andExpect(status().isAccepted()).andReturn().getResponse();
    return awaitDone(response);
  }

  private void deleteQuietly() throws Exception {
    MockHttpServletResponse response = mockMvc.perform(delete(URL).with(token(admin))).andReturn().getResponse();
    if (response.getStatus() == 202) {
      await(jobId(response));
    }
  }

  private DemoJobStatus awaitDone(MockHttpServletResponse response) throws Exception {
    DemoJobStatus status = await(jobId(response));
    assertThat(status.state()).as(status.message()).isEqualTo(DemoJobStatus.State.DONE);
    return status;
  }

  private static UUID jobId(MockHttpServletResponse response) throws Exception {
    return UUID.fromString(JSON.readTree(response.getContentAsString()).get("id").asString());
  }

  DemoJobStatus await(UUID id) throws InterruptedException {
    return await(id, s -> {
    });
  }

  /**
   * @param watch sees every status read while the job runs
   */
  DemoJobStatus await(UUID id, Consumer<DemoJobStatus> watch) throws InterruptedException {
    Instant deadline = Instant.now().plus(JOB_TIMEOUT);
    while (Instant.now().isBefore(deadline)) {
      DemoJobStatus status = jobs.get(id).orElseThrow();
      watch.accept(status);
      if (status.state().isFinal()) {
        return status;
      }
      Thread.sleep(200);
    }
    throw new AssertionError("Demo world job " + id + " did not finish in " + JOB_TIMEOUT);
  }

  /**
   * Creates a project in the organization; it is deleted after the test.
   */
  Long createProject(String name, String slug) throws Exception {
    mockMvc.perform(post("/organizations/" + orgId + "/projects").with(token(admin))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\": \"" + name + "\", \"slug\": \"" + slug + "\"}"))
        .andExpect(status().isCreated());
    Long id = projectId(slug);
    createdProjects.add(id);
    return id;
  }

  Long projectId(String slug) {
    return jdbc.queryForObject("SELECT id FROM project WHERE slug = ? AND organization_id = ?", Long.class, slug,
        orgId);
  }

  /**
   * Adds a filter that is not demo data to a project.
   */
  void addHandMadeFilter(Long projectId) {
    Long id = jdbc.queryForObject("INSERT INTO owned_entity (owner, project_id) VALUES ('superadmin', ?) "
        + "RETURNING id", Long.class, projectId);
    jdbc.update("INSERT INTO filter (id, name, target, description) VALUES (?, 'hand-made filter', 'Launch', "
        + "'mine')", id);
  }

  long count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Long.class, args);
  }

  /**
   * A copy of the bundled world with {@code org.json} edited.
   */
  DemoWorldReader worldCopy(Path dir, Consumer<ObjectNode> orgEdit) throws Exception {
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
    orgEdit.accept(tree);
    Files.writeString(org, JSON.writeValueAsString(tree));
    return new DemoWorldReader(JsonMapper.builder().build(),
        new DefaultResourceLoader(), "file:" + dir.toAbsolutePath());
  }

  /**
   * Runs the body with the world service reading another world; the generator keeps the bundled packs.
   */
  void withWorld(DemoWorldReader world, Body body) throws Exception {
    DemoWorldReader before = useWorld(world);
    try {
      body.run();
    } finally {
      useWorld(before);
    }
  }

  /**
   * Makes the world service read another world.
   *
   * @return the world it read before
   */
  DemoWorldReader useWorld(DemoWorldReader world) {
    DemoWorldOrgService target = AopTestUtils.getUltimateTargetObject(worldService);
    DemoWorldReader before = (DemoWorldReader) ReflectionTestUtils.getField(target, "reader");
    ReflectionTestUtils.setField(target, "reader", world);
    return before;
  }

  /**
   * An {@code org.json} edit: the project of a pack exists already instead of being created by the world.
   */
  static Consumer<ObjectNode> existing(String pack) {
    return org -> org.get("projects").forEach(p -> {
      if (pack.equals(p.get("pack").asString())) {
        ((ObjectNode) p).put("createdByGenerator", false);
      }
    });
  }

  /**
   * A test body that may throw.
   */
  @FunctionalInterface
  interface Body {

    void run() throws Exception;
  }

  private long maxId(String table) {
    return jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM " + table, Long.class);
  }
}
