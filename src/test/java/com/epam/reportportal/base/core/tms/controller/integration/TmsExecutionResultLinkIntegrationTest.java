package com.epam.reportportal.base.core.tms.controller.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.jdbc.Sql;
import com.epam.reportportal.base.ws.BaseMvcTest;

// The public base URL comes from application-unittest.yaml: a @TestPropertySource here would fork the
// Spring context cache and start a second EmbeddedPostgres, which fails on the port the first one holds.
@Sql("/db/tms/tms-manual-launch/tms-manual-launch-fill.sql")
class TmsExecutionResultLinkIntegrationTest extends BaseMvcTest {

  private static final String PROJECT_KEY = "superadmin_personal";
  private static final String BASE_URL = "https://rp.example.com";

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Test
  void resultLink_ShouldReturnAbsoluteUrlsAndEmptyStepsForScenarioWithoutSteps() throws Exception {
    var body = mockMvc.perform(
            post("/v1/project/" + PROJECT_KEY + "/launch/manual/200/test-case/execution/10/result-link")
                .contentType(APPLICATION_JSON).content("{}")
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();

    assertEquals(PROJECT_KEY, JsonPath.read(body, "$.projectKey"));
    assertEquals(200, JsonPath.<Number>read(body, "$.launchId").intValue());
    assertEquals(10, JsonPath.<Number>read(body, "$.executionId").intValue());
    assertTrue(JsonPath.<String>read(body, "$.resultUrl").startsWith(BASE_URL + "/v1/public/"));
    assertTrue(JsonPath.<String>read(body, "$.attachmentUrl").startsWith(BASE_URL + "/v1/public/"));
    assertEquals(0, JsonPath.<java.util.List<?>>read(body, "$.steps").size());
  }

  @Test
  void resultLink_ShouldReturnStepsInScenarioOrderWithStepExecutionIds() throws Exception {
    jdbcTemplate.update("UPDATE tms_test_case_execution SET test_case_snapshot = ?::jsonb WHERE id = 10",
        """
            {"id": 4, "name": "Login", "manualScenario": {"manualScenarioType": "STEPS", "steps": [
              {"id": 501, "instructions": "Open the app", "expectedResult": "Login screen is shown"},
              {"id": 502, "instructions": "Enter credentials", "expectedResult": "Home screen is shown"}]}}
            """);
    // inserted in reverse order on purpose: the result must follow the scenario, not the row order
    jdbcTemplate.update("INSERT INTO tms_step_execution (test_case_execution_id, test_item_id, launch_id, tms_step_id) VALUES (10, 2001, 200, 502)");
    jdbcTemplate.update("INSERT INTO tms_step_execution (test_case_execution_id, test_item_id, launch_id, tms_step_id) VALUES (10, 2000, 200, 501)");
    var firstStepExecutionId = jdbcTemplate.queryForObject(
        "SELECT id FROM tms_step_execution WHERE test_case_execution_id = 10 AND tms_step_id = 501", Long.class);
    var secondStepExecutionId = jdbcTemplate.queryForObject(
        "SELECT id FROM tms_step_execution WHERE test_case_execution_id = 10 AND tms_step_id = 502", Long.class);

    var body = mockMvc.perform(
            post("/v1/project/" + PROJECT_KEY + "/launch/manual/200/test-case/execution/10/result-link")
                .contentType(APPLICATION_JSON).content("{}")
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();

    assertEquals(2, JsonPath.<java.util.List<?>>read(body, "$.steps").size());
    assertEquals(firstStepExecutionId.intValue(), JsonPath.<Number>read(body, "$.steps[0].id").intValue());
    assertEquals(1, JsonPath.<Number>read(body, "$.steps[0].order").intValue());
    assertEquals("Open the app", JsonPath.read(body, "$.steps[0].instructions"));
    assertEquals("Login screen is shown", JsonPath.read(body, "$.steps[0].expectedResult"));
    assertEquals(secondStepExecutionId.intValue(), JsonPath.<Number>read(body, "$.steps[1].id").intValue());
    assertEquals(2, JsonPath.<Number>read(body, "$.steps[1].order").intValue());
  }

  private record Link(String attachmentUrl, String resultUrl) {

  }

  private Link issueLink(long executionId) throws Exception {
    var body = mockMvc.perform(
            post("/v1/project/" + PROJECT_KEY + "/launch/manual/200/test-case/execution/"
                + executionId + "/result-link")
                .contentType(APPLICATION_JSON)
                .content("{}")
                .with(token(oAuthHelper.getSuperadminToken())))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    return new Link(JsonPath.read(body, "$.attachmentUrl"), JsonPath.read(body, "$.resultUrl"));
  }

  private long uploadViaLink(Link link) throws Exception {
    var file = new MockMultipartFile("file", "evidence.png", "image/png", new byte[]{1, 2, 3});
    var body = mockMvc.perform(multipart(link.attachmentUrl()).file(file))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    return JsonPath.<Number>read(body, "$.id").longValue();
  }

  private String resultBody(String status, long attachmentId) {
    return """
        {"status":"%s","executionComment":{"comment":"from device","attachments":[{"id":"%d"}]}}
        """.formatted(status, attachmentId);
  }

  @Test
  void signedLink_UploadAndPatchResult_ShouldWorkWithoutToken_AndBeIdempotent() throws Exception {
    var link = issueLink(10L);
    var attachmentId = uploadViaLink(link);

    var first = mockMvc.perform(patch(link.resultUrl()).contentType(APPLICATION_JSON)
            .content(resultBody("PASSED", attachmentId)))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    var second = mockMvc.perform(patch(link.resultUrl()).contentType(APPLICATION_JSON)
            .content(resultBody("PASSED", attachmentId)))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();

    assertEquals("PASSED", JsonPath.read(second, "$.executionStatus"));
    assertEquals("from device", JsonPath.read(second, "$.executionComment.comment"));
    assertEquals(JsonPath.<Number>read(first, "$.testItemId").longValue(),
        JsonPath.<Number>read(second, "$.testItemId").longValue(),
        "repeat must not create a retry item");
  }

  @Test
  void signedLink_Get_ShouldReturnExecutionAndCurrentResultWithoutToken() throws Exception {
    var link = issueLink(10L);
    var attachmentId = uploadViaLink(link);
    mockMvc.perform(patch(link.resultUrl()).contentType(APPLICATION_JSON)
            .content(resultBody("PASSED", attachmentId)))
        .andExpect(status().isOk());

    var body = mockMvc.perform(get(link.resultUrl()))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();

    assertEquals(10, JsonPath.<Number>read(body, "$.executionId").intValue());
    assertNotNull(JsonPath.read(body, "$.testCaseName"));
    assertEquals("PASSED", JsonPath.read(body, "$.executionStatus"));
    assertNotNull(JsonPath.read(body, "$.finishedAt"));
    assertEquals("from device", JsonPath.read(body, "$.executionComment.comment"));
    assertEquals(java.util.List.of(attachmentId),
        JsonPath.<java.util.List<Number>>read(body, "$.executionComment.attachments[*].id").stream()
            .map(Number::longValue).toList());
    // only what the external system needs: no internal ids or bug tracker data
    var allowed = java.util.Set.of("executionId", "testCaseId", "testCaseName", "displayId", "description",
        "preconditions", "requirements", "attributes", "steps", "instructions", "expectedResult",
        "executionStatus", "finishedAt", "executionComment");
    var returned = JsonPath.<java.util.Map<String, Object>>read(body, "$").keySet();
    assertTrue(allowed.containsAll(returned), "unexpected fields: " + returned);
    assertNotNull(JsonPath.read(body, "$.steps"));
  }

  @Test
  void signedLink_Get_TamperedOrForeignLink_ShouldBeRejected() throws Exception {
    var link = issueLink(10L);

    mockMvc.perform(get(link.resultUrl().replaceAll("sig=(.)", "sig=x$1")))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(get(link.resultUrl().replace("/execution/10/", "/execution/11/")))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(get(link.resultUrl().replace("/launch/200/", "/launch/201/")))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(get(link.resultUrl().replace("/project/" + PROJECT_KEY + "/", "/project/other_project/")))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(get(link.resultUrl().replaceAll("[?].*", "")))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void signedLink_PatchWithNewAttachments_ShouldAddThemToTheExistingOnesWithoutDuplicates()
      throws Exception {
    var link = issueLink(10L);
    var first = uploadViaLink(link);
    var second = uploadViaLink(link);

    mockMvc.perform(patch(link.resultUrl()).contentType(APPLICATION_JSON)
            .content(resultBody("FAILED", first)))
        .andExpect(status().isOk());
    mockMvc.perform(patch(link.resultUrl()).contentType(APPLICATION_JSON)
            .content(resultBody("PASSED", second)))
        .andExpect(status().isOk());
    var body = mockMvc.perform(patch(link.resultUrl()).contentType(APPLICATION_JSON)
            .content(resultBody("PASSED", second)))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();

    assertEquals("PASSED", JsonPath.read(body, "$.executionStatus"));
    var ids = JsonPath.<java.util.List<Number>>read(body, "$.executionComment.attachments[*].id")
        .stream().map(Number::longValue).sorted().toList();
    assertEquals(java.util.List.of(first, second).stream().sorted().toList(), ids);
  }

  @Test
  void signedLink_PatchWithMalformedAttachmentIds_ShouldBeRejected() throws Exception {
    var link = issueLink(10L);

    mockMvc.perform(patch(link.resultUrl()).contentType(APPLICATION_JSON)
            .content("{\"status\":\"PASSED\",\"executionComment\":{\"attachments\":[{\"id\":\"abc\"}]}}"))
        .andExpect(status().isBadRequest());
    mockMvc.perform(patch(link.resultUrl()).contentType(APPLICATION_JSON)
            .content("{\"status\":\"PASSED\",\"executionComment\":{\"attachments\":[null]}}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void signedLink_PatchWithoutExecutionComment_ShouldKeepExistingAttachments() throws Exception {
    var link = issueLink(10L);
    var attachmentId = uploadViaLink(link);
    mockMvc.perform(patch(link.resultUrl()).contentType(APPLICATION_JSON)
            .content(resultBody("PASSED", attachmentId)))
        .andExpect(status().isOk());

    var body = mockMvc.perform(patch(link.resultUrl()).contentType(APPLICATION_JSON)
            .content("{\"status\":\"FAILED\"}"))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();

    assertEquals("FAILED", JsonPath.read(body, "$.executionStatus"));
    assertEquals(1, JsonPath.<java.util.List<?>>read(body, "$.executionComment.attachments").size());
  }

  @Test
  void signedLink_TamperedSignature_ShouldBeRejected() throws Exception {
    var link = issueLink(10L);
    var tampered = link.resultUrl().replaceAll("sig=(.)", "sig=x$1");

    mockMvc.perform(patch(tampered).contentType(APPLICATION_JSON)
            .content("{\"status\":\"PASSED\"}"))
        .andExpect(status().is4xxClientError());
  }

  @Test
  void signedLink_ForAnotherExecution_ShouldBeRejected() throws Exception {
    var link = issueLink(10L);
    var other = link.resultUrl().replace("/execution/10/", "/execution/11/");

    mockMvc.perform(patch(other).contentType(APPLICATION_JSON)
            .content("{\"status\":\"PASSED\"}"))
        .andExpect(status().is4xxClientError());
  }

  @Test
  void signedLink_ActiveStatus_ShouldBeRejected() throws Exception {
    var link = issueLink(10L);

    mockMvc.perform(patch(link.resultUrl()).contentType(APPLICATION_JSON)
            .content("{\"status\":\"TO_RUN\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void signedLink_EmptyExecutionComment_ShouldBeRejected() throws Exception {
    var link = issueLink(10L);

    mockMvc.perform(patch(link.resultUrl()).contentType(APPLICATION_JSON)
            .content("{\"status\":\"PASSED\",\"executionComment\":{}}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void signedLink_Preflight_ShouldAllowCrossOrigin() throws Exception {
    var link = issueLink(10L);
    var path = link.resultUrl().substring(0, link.resultUrl().indexOf('?'));

    mockMvc.perform(options(path)
            .header("Origin", "https://app.mobitru.com")
            .header("Access-Control-Request-Method", "PATCH")
            .header("Access-Control-Request-Headers", "content-type"))
        .andExpect(status().isOk())
        .andExpect(header().exists("Access-Control-Allow-Origin"));
  }

  @Test
  void signedLink_ActualRequest_ShouldCarryCorsHeader() throws Exception {
    var link = issueLink(10L);

    var response = mockMvc.perform(patch(link.resultUrl())
            .header("Origin", "https://app.mobitru.com")
            .contentType(APPLICATION_JSON)
            .content("{\"status\":\"PASSED\"}"))
        .andExpect(status().isOk())
        .andReturn().getResponse();

    assertNotNull(response.getHeader("Access-Control-Allow-Origin"));
    assertNotEquals("", response.getHeader("Access-Control-Allow-Origin"));
  }
}
