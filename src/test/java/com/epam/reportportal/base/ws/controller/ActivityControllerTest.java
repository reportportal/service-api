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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.ws.BaseMvcTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.jdbc.Sql;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@Sql("/db/activity/activity-fill.sql")
class ActivityControllerTest extends BaseMvcTest {

  @Test
  void getActivityByWrongTestItemId() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/activity/1111").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().is(404));
  }

  @Test
  void getActivityByWrongProjectName() throws Exception {
    mockMvc.perform(get("/v1/wrong_project/activity/1").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().is(403));
  }

  @Test
  void getTestItemActivitiesByWrongTestItem() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/activity/item/1111").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().is(404));
  }

  @Test
  void getTestItemActivitiesPositive() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/activity/item/1").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().is(200));
  }

  @Test
  void getActivityPositive() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/activity/1").with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().is(200));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "created                | 1",
      "Updated external ID    | 1",
      "john                   | 1",
      "old-ext                | 1",
      "new-ext                | 1",
      "first, second          | 1",
      "first, missing         | 0",
      "test case              | 1",
      "TMS_TEST_CASE          | 0",
      "login                  | 0",
      "no such value          | 0"
  })
  @Sql({"/db/activity/activity-fill.sql", "/db/activity/test-case-activity-fill.sql"})
  void getTestCaseActivitiesByPredefinedFilter(String term, int expectedCount) throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/activity/test-case/100")
            .param("predefinedFilter.testCaseActivities", term)
            .with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.totalElements").value(expectedCount));
  }

  @Test
  @Sql({"/db/activity/activity-fill.sql", "/db/activity/test-case-activity-fill.sql"})
  void getTestCaseActivitiesWithoutPredefinedFilter() throws Exception {
    mockMvc.perform(get(DEFAULT_PROJECT_BASE_URL + "/activity/test-case/100")
            .with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.page.totalElements").value(3));
  }
}
