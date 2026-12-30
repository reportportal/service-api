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

package com.epam.reportportal.base.ws.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.ws.BaseMvcTest;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jooq.ExecuteContext;
import org.jooq.ExecuteListener;
import org.jooq.ExecuteListenerProvider;
import org.jooq.impl.DefaultConfiguration;
import org.jooq.impl.DefaultExecuteListenerProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The membership of the caller is read from the database once in every request.
 */
class MembershipQueryPerRequestTest extends BaseMvcTest {

  private static final String LAUNCHES_URL = DEFAULT_PROJECT_BASE_URL + "/launch";

  private final List<String> membershipQueries = new CopyOnWriteArrayList<>();

  @Autowired
  private DefaultConfiguration jooqConfiguration;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  private ExecuteListenerProvider[] originalListeners;

  @BeforeEach
  void listenToQueries() {
    membershipQueries.clear();
    originalListeners = jooqConfiguration.executeListenerProviders();
    jooqConfiguration.set(new DefaultExecuteListenerProvider(new ExecuteListener() {
      @Override
      public void executeStart(ExecuteContext ctx) {
        if (ctx.sql() != null && ctx.sql().contains("full outer join \"public\".\"project_user\"")) {
          membershipQueries.add(ctx.sql());
        }
      }
    }));
  }

  @AfterEach
  void restoreListeners() {
    jooqConfiguration.set(originalListeners);
  }

  @Test
  void everyRequestReadsTheMembershipOnce() throws Exception {
    getLaunches(200);
    assertThat(membershipQueries).hasSize(1);

    getLaunches(200);
    assertThat(membershipQueries).hasSize(2);
  }

  @Test
  void unassignedUserIsRejectedByTheNextRequest() throws Exception {
    getLaunches(200);

    var userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE login = 'default@reportportal.internal'",
        Long.class);
    jdbcTemplate.update("DELETE FROM project_user WHERE user_id = ?", userId);
    jdbcTemplate.update("DELETE FROM organization_user WHERE user_id = ?", userId);

    getLaunches(403);
  }

  private void getLaunches(int expectedStatus) throws Exception {
    mockMvc.perform(get(LAUNCHES_URL).with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().is(expectedStatus));
  }
}
