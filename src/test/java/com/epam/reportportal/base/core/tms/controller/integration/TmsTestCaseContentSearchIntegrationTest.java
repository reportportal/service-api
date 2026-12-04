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

package com.epam.reportportal.base.core.tms.controller.integration;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.api.model.FilterOperation;
import com.epam.reportportal.api.model.SearchCriteriaRQ;
import com.epam.reportportal.api.model.SearchCriteriaSearchCriteriaInner;
import com.epam.reportportal.base.ws.BaseMvcTest;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/**
 * Search of test cases by precondition, instructions and expected result (EPMRPP-123497).
 *
 * <p>Fixture: TC4 (folder 4) has a text scenario "Execute test case 4 functionality" / "Test
 * should pass with high priority" and the precondition "System must be ready". TC18 (folder 6) has a step-based default
 * version (steps added here) and a non-default text version "Execute draft version functionality" with the precondition
 * "Draft version setup".
 */
@Sql("/db/tms/tms-test-case/tms-test-case-fill.sql")
class TmsTestCaseContentSearchIntegrationTest extends BaseMvcTest {

  private static final String PROJECT_KEY = "superadmin_personal";
  private static final String TEST_CASES_URL = "/v1/project/" + PROJECT_KEY + "/tms/test-case";

  @PersistenceContext
  private EntityManager entityManager;

  @Autowired
  private JsonMapper objectMapper;

  @BeforeEach
  void addStepsToDefaultVersionOfTestCase18() {
    entityManager.createNativeQuery(
            "INSERT INTO tms_steps_manual_scenario (manual_scenario_id) VALUES (15)"
                + " ON CONFLICT DO NOTHING")
        .executeUpdate();
    insertStep(9001, "Open the Login page", "Login form is shown", 0);
    insertStep(9002, "Enter the password", "Dashboard opens", 1);
  }

  private void insertStep(long id, String instructions, String expectedResult, int number) {
    entityManager.createNativeQuery(
            "INSERT INTO tms_step (id, instructions, expected_result, number,"
                + " steps_manual_scenario_id) VALUES (:id, :instructions, :expected, :number, 15)")
        .setParameter("id", id)
        .setParameter("instructions", instructions)
        .setParameter("expected", expectedResult)
        .setParameter("number", number)
        .executeUpdate();
  }

  private MockHttpServletRequestBuilder testCases() {
    return get(TEST_CASES_URL).with(token(oAuthHelper.getSuperadminToken()));
  }

  private MockHttpServletRequestBuilder folders(SearchCriteriaSearchCriteriaInner... criteria)
      throws Exception {
    var rq = new SearchCriteriaRQ();
    for (var criterion : criteria) {
      rq.addSearchCriteriaItem(criterion);
    }
    return post("/projects/" + PROJECT_KEY + "/test-folders/searches")
        .contentType(APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(rq))
        .with(token(oAuthHelper.getSuperadminToken()));
  }

  @Test
  void instructions_MatchAnyStepOfStepBasedScenario_IgnoringCase() throws Exception {
    mockMvc.perform(testCases().param("filter.cnt.instructions", "enter the PASSWORD"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(18)));
  }

  @Test
  void instructions_MatchTextScenario() throws Exception {
    mockMvc.perform(testCases().param("filter.cnt.instructions", "test case 4 functionality"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(4)));
  }

  @Test
  void expectedResult_MatchStepsAndText_AndIsNotSearchedInInstructions() throws Exception {
    mockMvc.perform(testCases().param("filter.cnt.expectedResult", "DASHBOARD opens"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(18)));
    mockMvc.perform(testCases().param("filter.cnt.expectedResult", "pass with high priority"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(4)));
    mockMvc.perform(testCases().param("filter.cnt.instructions", "Dashboard opens"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", empty()));
  }

  @Test
  void precondition_MatchDefaultVersion() throws Exception {
    mockMvc.perform(testCases().param("filter.cnt.precondition", "SYSTEM MUST be ready"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(4)));
    mockMvc.perform(testCases().param("filter.cnt.precondition", "complex scenario SETUP"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(18)));
  }

  @Test
  void nonDefaultVersion_IsNotSearched() throws Exception {
    mockMvc.perform(testCases().param("filter.cnt.instructions", "draft version functionality"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", empty()));
    mockMvc.perform(testCases().param("filter.cnt.precondition", "Draft version setup"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", empty()));
  }

  @Test
  void severalCriteria_CombinedWithAnd() throws Exception {
    mockMvc.perform(testCases()
            .param("filter.cnt.instructions", "open the login page")
            .param("filter.cnt.expectedResult", "login form")
            .param("filter.eq.testFolderId", "6"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(18)));
    mockMvc.perform(testCases()
            .param("filter.cnt.instructions", "open the login page")
            .param("filter.cnt.expectedResult", "high priority"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", empty()));
  }

  @Test
  void repeatedName_AllValuesMustMatch() throws Exception {
    mockMvc.perform(testCases().param("filter.cnt.name", "Test Case", "complex", " "))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id", contains(18)));
    mockMvc.perform(testCases().param("filter.cnt.name", "Complex", "no such name"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", empty()));
  }

  @Test
  void wildcardIsLiteral() throws Exception {
    mockMvc.perform(testCases().param("filter.cnt.instructions", "%"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", empty()));
  }

  @Test
  void onlyContainsAllowed() throws Exception {
    mockMvc.perform(testCases().param("filter.eq.instructions", "Enter the password"))
        .andExpect(status().isBadRequest());
    mockMvc.perform(folders(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_expected_result")
            .operation(FilterOperation.EQ)
            .value("Dashboard opens")))
        .andExpect(status().isBadRequest());
  }

  @Test
  void folders_CountOnlyMatchingTestCases() throws Exception {
    mockMvc.perform(folders(new SearchCriteriaSearchCriteriaInner()
            .filterKey("test_case_instructions")
            .operation(FilterOperation.CNT)
            .value("enter the password")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.id == 6)].count_of_test_cases", contains(1)))
        .andExpect(jsonPath("$.items[?(@.id == 4)]", empty()));

    mockMvc.perform(folders(
            new SearchCriteriaSearchCriteriaInner()
                .filterKey("test_case_expected_result").operation(FilterOperation.CNT)
                .value("high priority"),
            new SearchCriteriaSearchCriteriaInner()
                .filterKey("test_case_precondition").operation(FilterOperation.CNT)
                .value("system must be ready"),
            new SearchCriteriaSearchCriteriaInner()
                .filterKey("test_case_description").operation(FilterOperation.CNT)
                .value("test case 4")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.id == 4)].count_of_test_cases", contains(1)))
        .andExpect(jsonPath("$.items[?(@.id == 6)]", empty()));

    mockMvc.perform(folders(
            new SearchCriteriaSearchCriteriaInner()
                .filterKey("test_case_name").operation(FilterOperation.CNT).value("Test Case"),
            new SearchCriteriaSearchCriteriaInner()
                .filterKey("test_case_name").operation(FilterOperation.CNT).value("complex")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.id == 6)].count_of_test_cases", contains(1)))
        .andExpect(jsonPath("$.items[?(@.id == 4)]", empty()));
  }

  /**
   * A negated "contains" excludes the matching test case from the folder count, and the count equals the number of test
   * cases that the test case list returns for the same negated filter. Test cases without a value (no steps, no
   * precondition) are kept, as in the list.
   */
  @ParameterizedTest
  @CsvSource({
      "test_case_name, name, complex",
      "test_case_description, description, complex scenario",
      "test_case_precondition, precondition, complex scenario setup",
      "test_case_instructions, instructions, enter the password",
      "test_case_expected_result, expectedResult, dashboard opens"
  })
  void folders_NegatedContains_CountMatchesTestCaseList(String folderCriterion,
      String testCaseCriterion, String value) throws Exception {
    var allInFolder = totalTestCases(testCases().param("filter.eq.testFolderId", "6"));
    var listed = totalTestCases(testCases()
        .param("filter.eq.testFolderId", "6")
        .param("filter.!cnt." + testCaseCriterion, value));
    assertEquals(allInFolder - 1, listed);

    mockMvc.perform(folders(new SearchCriteriaSearchCriteriaInner()
            .filterKey(folderCriterion)
            .operation(FilterOperation.NOT_CNT)
            .value(value)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.id == 6)].count_of_test_cases", contains(listed)));
  }

  @Test
  void folders_PositiveAndNegatedName_BothApplied() throws Exception {
    var listed = totalTestCases(testCases()
        .param("filter.eq.testFolderId", "6")
        .param("filter.cnt.name", "test case")
        .param("filter.!cnt.name", "complex"));

    mockMvc.perform(folders(
            new SearchCriteriaSearchCriteriaInner()
                .filterKey("test_case_name").operation(FilterOperation.CNT).value("test case"),
            new SearchCriteriaSearchCriteriaInner()
                .filterKey("test_case_name").operation(FilterOperation.NOT_CNT).value("complex")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[?(@.id == 6)].count_of_test_cases", contains(listed)));
  }

  private int totalTestCases(MockHttpServletRequestBuilder request) throws Exception {
    var body = mockMvc.perform(request.param("limit", "100"))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    return JsonPath.<Integer>read(body, "$.page.totalElements");
  }
}