/*
 * Copyright 2026 EPAM Systems
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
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
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Who may use the demo world endpoints: an administrator, with or without {@code orgId}, and a manager of the
 * organization given by {@code orgId}. A member, or a manager without {@code orgId}, is refused. Uses the light world
 * (Quality Hub marked as an existing project that is not there), as {@link DemoWorldControllerTest}.
 */
class DemoWorldAccessTest extends DemoWorldTestSupport {

  private static final String USER = "default@reportportal.internal";

  @TempDir
  Path dir;

  private DemoWorldReader bundled;
  private String userToken;
  private Long userId;
  private List<String> roleBefore;

  @BeforeEach
  void lightWorldAndUser() throws Exception {
    bundled = useWorld(worldCopy(dir.resolve("without-hero"), existing("hero")));
    userToken = oAuthHelper.getDefaultToken();
    userId = jdbc.queryForObject("SELECT id FROM users WHERE login = ?", Long.class, USER);
    roleBefore = jdbc.queryForList("SELECT organization_role::text FROM organization_user WHERE user_id = ? "
        + "AND organization_id = ?", String.class, userId, orgId);
  }

  @AfterEach
  void restore() {
    jdbc.update("DELETE FROM organization_user WHERE user_id = ? AND organization_id = ?", userId, orgId);
    roleBefore.forEach(role -> jdbc.update("INSERT INTO organization_user (user_id, organization_id, "
        + "organization_role) VALUES (?, ?, ?::organization_role_enum)", userId, orgId, role));
    useWorld(bundled);
  }

  @Test
  void managerOfTheOrganizationGeneratesFollowsAndDeletes() throws Exception {
    makeUser("MANAGER");
    String query = "?orgId=" + orgId;
    mockMvc.perform(get(URL + query).with(token(userToken))).andExpect(status().isOk());

    UUID generate = jobId(mockMvc.perform(post(URL + query).with(token(userToken)))
        .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString());
    mockMvc.perform(get("/v1/demo/jobs/" + generate).with(token(userToken))).andExpect(status().isOk());
    DemoJobStatus generated = await(generate);
    assertThat(generated.state()).as(generated.message()).isEqualTo(DemoJobStatus.State.DONE);

    UUID delete = jobId(mockMvc.perform(delete(URL + query).with(token(userToken)))
        .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString());
    DemoJobStatus deleted = await(delete);
    assertThat(deleted.state()).as(deleted.message()).isEqualTo(DemoJobStatus.State.DONE);
  }

  @Test
  void managerWithoutTheOrganizationIdIsForbidden() throws Exception {
    makeUser("MANAGER");
    mockMvc.perform(get(URL).with(token(userToken))).andExpect(status().isForbidden());
    mockMvc.perform(post(URL).with(token(userToken))).andExpect(status().isForbidden());
    mockMvc.perform(delete(URL).with(token(userToken))).andExpect(status().isForbidden());
  }

  @Test
  void memberIsForbiddenAndDoesNotSeeTheJobOfTheOrganization() throws Exception {
    makeUser("MEMBER");
    String query = "?orgId=" + orgId;
    mockMvc.perform(get(URL + query).with(token(userToken))).andExpect(status().isForbidden());
    mockMvc.perform(post(URL + query).with(token(userToken))).andExpect(status().isForbidden());
    mockMvc.perform(delete(URL + query).with(token(userToken))).andExpect(status().isForbidden());

    UUID job = jobId(mockMvc.perform(post(URL + query).with(token(admin))).andExpect(status().isAccepted())
        .andReturn().getResponse().getContentAsString());
    mockMvc.perform(get("/v1/demo/jobs/" + job).with(token(userToken))).andExpect(status().isNotFound());
    DemoJobStatus done = await(job);
    assertThat(done.state()).as(done.message()).isEqualTo(DemoJobStatus.State.DONE);
  }

  @Test
  void userOutsideTheOrganizationIsForbidden() throws Exception {
    jdbc.update("DELETE FROM organization_user WHERE user_id = ? AND organization_id = ?", userId, orgId);
    mockMvc.perform(get(URL + "?orgId=" + orgId).with(token(userToken))).andExpect(status().isForbidden());
  }

  private void makeUser(String role) {
    jdbc.update("DELETE FROM organization_user WHERE user_id = ? AND organization_id = ?", userId, orgId);
    jdbc.update("INSERT INTO organization_user (user_id, organization_id, organization_role) VALUES (?, ?, "
        + "?::organization_role_enum)", userId, orgId, role);
  }

  private static UUID jobId(String body) throws Exception {
    return UUID.fromString(JSON.readTree(body).get("id").asString());
  }
}
