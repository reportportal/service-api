/*
 * Copyright 2019 EPAM Systems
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

package com.epam.reportportal.base.ws.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.log.SearchLogRq;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.json.JsonMapper;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@Sql({"/db/test-item/test-item-fill.sql", "/db/log/log-fill.sql"})
class LogControllerTest extends BaseMvcTest {

  @Autowired
  private JsonMapper objectMapper;

  @Test
  void createLogPositive() throws Exception {
    SaveLogRQ rq = new SaveLogRQ();
    // Launch matching the item's actual launch ("test launch 2")
    rq.setLaunchUuid("45a80a5e-d73e-483a-a51f-43cc7f5111af");
    rq.setItemUuid("f3960757-1a06-405e-9eb7-607c34683154");
    rq.setLevel("ERROR");
    rq.setMessage("log message");
    rq.setLogTime(Instant.now());
    mockMvc.perform(
        post(DEFAULT_PROJECT_BASE_URL + "/log").with(token(oAuthHelper.getDefaultToken()))
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsBytes(rq))).andExpect(status().isCreated());
  }

  @Test
  void createLogMismatchedLaunchNegative() throws Exception {
    SaveLogRQ rq = new SaveLogRQ();
    // itemUuid belongs to "test launch 2" (45a80a5e-...), not this random launch
    rq.setLaunchUuid(UUID.randomUUID().toString());
    rq.setItemUuid("f3960757-1a06-405e-9eb7-607c34683154");
    rq.setLevel("ERROR");
    rq.setMessage("log message");
    rq.setLogTime(Instant.now());
    mockMvc.perform(
        post(DEFAULT_PROJECT_BASE_URL + "/log").with(token(oAuthHelper.getDefaultToken()))
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsBytes(rq))).andExpect(status().isForbidden());
  }

  @Test
  void createLogForeignItemNegative() throws Exception {
    SaveLogRQ rq = new SaveLogRQ();
    rq.setLaunchUuid(UUID.randomUUID().toString());
    // Item belongs to a launch under the "default_personal" project, not "superadmin_personal"
    rq.setItemUuid("f3960757-1a06-405e-9eb7-607c34683154");
    rq.setLevel("ERROR");
    rq.setMessage("log message");
    rq.setLogTime(Instant.now());
    mockMvc.perform(
            post(SUPERADMIN_PROJECT_BASE_URL + "/log").with(token(oAuthHelper.getSuperadminToken()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(rq)))
        .andExpect(status().isForbidden());
  }

  @Test
  void createLogForeignLaunchNegative() throws Exception {
    SaveLogRQ rq = new SaveLogRQ();
    // Launch belongs to the "default_personal" project, not "superadmin_personal"
    rq.setLaunchUuid("45a80a5e-d73e-483a-a51f-43cc7f5111af");
    rq.setItemUuid(UUID.randomUUID().toString());
    rq.setLevel("ERROR");
    rq.setMessage("log message");
    rq.setLogTime(Instant.now());
    mockMvc.perform(
            post(SUPERADMIN_PROJECT_BASE_URL + "/log").with(token(oAuthHelper.getSuperadminToken()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(rq)))
        .andExpect(status().isForbidden());
  }

  @Test
  void searchLogsNegative() throws Exception {
    SearchLogRq rq = new SearchLogRq();
    rq.setSearchMode("currentLaunch");
    rq.setFilterId(1L);
    mockMvc.perform(
            post(DEFAULT_PROJECT_BASE_URL + "/log/search/1")
                .with(token(oAuthHelper.getDefaultToken()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsBytes(rq)))
        .andExpect(
            result -> assertTrue(result.getResolvedException() instanceof ReportPortalException))
        .andExpect(result -> assertEquals(
            "Unable to perform operation for non-finished test item.",
            result.getResolvedException().getMessage()
        ));
    ;
  }

  @Test
  void deleteLogPositive() throws Exception {
    mockMvc.perform(
            delete(DEFAULT_PROJECT_BASE_URL + "/log/1").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk());
  }

  @Test
  void getLogsPositive() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/log?filter.eq.item=2").with(
            token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk());
  }

  @Test
  void getLogPositive() throws Exception {
    mockMvc.perform(
            get(DEFAULT_PROJECT_BASE_URL + "/log/2").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk());
  }

  @Test
  void getLogByUuidIsRefused() throws Exception {
    mockMvc.perform(get(
            DEFAULT_PROJECT_BASE_URL + "/log/9ba98f41-2cde-4510-8503-d8eda901cc71").with(
            token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isBadRequest());
  }

  @Test
  void getLogUuidEndpointIsRemoved() throws Exception {
    mockMvc.perform(get(
            DEFAULT_PROJECT_BASE_URL + "/log/uuid/9ba98f41-2cde-4510-8503-d8eda901cc71").with(
            token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isNotFound());
  }

  @Test
  void getLogNegative() throws Exception {
    mockMvc.perform(
            get(DEFAULT_PROJECT_BASE_URL + "/log/100").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isNotFound());
  }
}
