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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/**
 * PostgreSQL cannot store U+0000 in a text. Every text that a client reports is stored with U+FFFD instead of it.
 */
class ReportingNulCharacterTest extends BaseMvcTest {

  /**
   * U+0000 inside a text, as clients send it in JSON.
   */
  private static final String NUL = "\\u0000";
  private static final String TEXT = "a" + NUL + "b";
  private static final String STORED = "a\uFFFDb";
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

  @Autowired
  private JdbcTemplate jdbcTemplate;
  @Autowired
  private JsonMapper jsonMapper;

  @PersistenceContext
  private EntityManager entityManager;

  @Test
  void launchStartAndFinish() throws Exception {
    String launch = startLaunch(TEXT, "\"description\": \"%s\", \"attributes\": [%s]".formatted(TEXT, attribute("s")));
    assertThat(launchTexts(launch)).containsExactly(STORED, STORED);

    send(put(url("/launch/" + launch + "/finish")), """
        {"endTime": "%s", "description": "f%s", "attributes": [%s]}
        """.formatted(START.plusSeconds(1), TEXT, attribute("f")));

    assertThat(launchTexts(launch)).containsExactly(STORED, STORED + " f" + STORED);
    assertThat(attributes("launch_id = " + launchId(launch))).contains("s" + STORED + "=" + STORED,
        "f" + STORED + "=" + STORED);
  }

  @Test
  void launchUpdates() throws Exception {
    String launch = startLaunch("launch", "\"attributes\": [{\"key\": \"k\", \"value\": \"v\"}]");
    long id = launchId(launch);

    send(put(url("/launch/" + id + "/update")), """
        {"description": "%s", "attributes": [{"key": "k", "value": "v"}, %s]}
        """.formatted(TEXT, attribute("u")));
    assertThat(launchTexts(launch)).containsExactly("launch", STORED);

    send(put(url("/launch/info")), bulk(id));

    assertThat(launchTexts(launch)).containsExactly("launch", STORED + " " + STORED);
    assertThat(attributes("launch_id = " + id)).containsExactlyInAnyOrder("u" + STORED + "=" + STORED,
        "c" + STORED + "=" + STORED, "to" + STORED + "=" + STORED);
  }

  @Test
  void launchMerge() throws Exception {
    String first = startLaunch("first", "\"description\": \"d\"");
    String second = startLaunch("second", "\"description\": \"d\"");
    for (String launch : List.of(first, second)) {
      send(put(url("/launch/" + launch + "/finish")), "{\"endTime\": \"%s\"}".formatted(START.plusSeconds(1)));
    }

    String response = send(post(url("/launch/merge")), """
        {"name": "%s", "description": "%s", "attributes": [%s], "launches": [%d, %d], "mergeType": "BASIC",
         "extendSuitesDescription": false}
        """.formatted(TEXT, TEXT, attribute("m"), launchId(first), launchId(second)));

    String merged = jsonMapper.readTree(response).get("uuid").asString();
    assertThat(launchTexts(merged)).containsExactly(STORED, STORED);
    assertThat(attributes("launch_id = " + launchId(merged))).containsExactly("m" + STORED + "=" + STORED);
  }

  @Test
  void itemStartAndFinish() throws Exception {
    String launch = startLaunch("launch", "\"description\": \"d\"");
    String item = startItem(launch, TEXT, """
        "description": "%1$s", "codeRef": "%1$s", "attributes": [%2$s],
        "parameters": [{"key": "%1$s", "value": "%1$s"}]
        """.formatted(TEXT, attribute("s")));

    long id = itemId(item);
    assertThat(itemTexts(id)).containsExactly(STORED, STORED, STORED, STORED + "[" + STORED + "]");
    assertThat(jdbcTemplate.queryForObject("SELECT test_case_hash FROM test_item WHERE item_id = ?", Integer.class,
        id)).isEqualTo((STORED + "[" + STORED + "]").hashCode());
    assertThat(jdbcTemplate.queryForList("SELECT key || '=' || value FROM parameter WHERE item_id = ?",
        String.class, id)).containsExactly(STORED + "=" + STORED);

    send(put(url("/item/" + item)), """
        {"launchUuid": "%1$s", "endTime": "%2$s", "status": "FAILED", "description": "f%3$s",
         "testCaseId": "f%3$s", "attributes": [%4$s],
         "issue": {"issueType": "pb001", "comment": "%3$s", "externalSystemIssues": [%5$s]}}
        """.formatted(launch, START.plusSeconds(1), TEXT, attribute("f"), ticket("t")));

    assertThat(itemTexts(id)).containsExactly(STORED, "f" + STORED, STORED, "f" + STORED);
    assertThat(attributes("item_id = " + id)).containsExactlyInAnyOrder("s" + STORED + "=" + STORED,
        "f" + STORED + "=" + STORED);
    assertThat(comment(id)).isEqualTo(STORED);
    assertThat(tickets(id)).containsExactly(storedTicket("t"));
  }

  @Test
  void itemUpdates() throws Exception {
    long id = failedItem();

    send(put(url("/item/" + id + "/update")), """
        {"description": "%s", "attributes": [{"key": "k", "value": "v"}, %s]}
        """.formatted(TEXT, attribute("u")));
    assertThat(itemTexts(id).get(1)).isEqualTo(STORED);

    send(put(url("/item/info")), bulk(id));

    assertThat(itemTexts(id).get(1)).isEqualTo(STORED + " " + STORED);
    assertThat(attributes("item_id = " + id)).containsExactlyInAnyOrder("u" + STORED + "=" + STORED,
        "c" + STORED + "=" + STORED, "to" + STORED + "=" + STORED);
  }

  @Test
  void defectCommentAndTickets() throws Exception {
    long id = failedItem();

    send(put(url("/item")), """
        {"issues": [{"testItemId": %d, "issue": {"issueType": "ab001", "comment": " %s ",
          "externalSystemIssues": [%s]}}]}
        """.formatted(id, TEXT, ticket("d")));
    assertThat(comment(id)).isEqualTo(STORED);
    assertThat(tickets(id)).containsExactly(storedTicket("d"));

    String link = "{\"testItemIds\": [%d], \"issues\": [%s, %s]}".formatted(id, ticket("d"), ticket("l"));
    send(put(url("/item/issue/link")), link);
    // the tickets are found by their stored ids, so the second request creates nothing
    send(put(url("/item/issue/link")), link);

    assertThat(tickets(id)).containsExactly(storedTicket("d"), storedTicket("l"));
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM ticket WHERE ticket_id LIKE '%' || ?",
        Integer.class, STORED)).isEqualTo(2);
  }

  @Test
  void rerunFindsLaunchAndRootItemByTheStoredName() throws Exception {
    // U+0000 at the end is cut, inside it is replaced
    String name = TEXT + NUL;
    String launch = startLaunch(name, "\"description\": \"d\"");
    long item = itemId(startItem(launch, name, "\"type\": \"SUITE\""));

    String rerun = startLaunch(name, "\"rerun\": true");
    long sameItem = itemId(startItem(rerun, name, "\"type\": \"SUITE\""));

    assertThat(launchTexts(rerun).getFirst()).isEqualTo(STORED);
    assertThat(sameItem).isEqualTo(item);
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM launch WHERE name = ?", Integer.class, STORED))
        .isOne();
  }

  private long failedItem() throws Exception {
    String launch = startLaunch("launch", "\"description\": \"d\"");
    String item = startItem(launch, "item", "\"attributes\": [{\"key\": \"k\", \"value\": \"v\"}]");
    send(put(url("/item/" + item)), """
        {"launchUuid": "%s", "endTime": "%s", "status": "FAILED"}
        """.formatted(launch, START.plusSeconds(1)));
    return itemId(item);
  }

  /**
   * Appends the description, creates an attribute and changes the attribute k:v.
   */
  private static String bulk(long id) {
    return """
        {"ids": [%d], "description": {"comment": "%s", "action": "UPDATE"},
         "attributes": [{"to": %s, "action": "CREATE"},
           {"from": {"key": "k", "value": "v"}, "to": %s, "action": "UPDATE"}]}
        """.formatted(id, TEXT, attribute("c"), attribute("to"));
  }

  private static String attribute(String prefix) {
    return "{\"key\": \"%s%s\", \"value\": \"%s\"}".formatted(prefix, TEXT, TEXT);
  }

  private static String ticket(String prefix) {
    return """
        {"ticketId": "%1$s%2$s", "btsProject": "p%2$s", "url": "u%2$s", "btsUrl": "b%2$s", "pluginName": "n%2$s"}
        """.formatted(prefix, TEXT);
  }

  private static String storedTicket(String prefix) {
    return "%1$s%2$s p%2$s u%2$s b%2$s n%2$s".formatted(prefix, STORED);
  }

  private static String url(String path) {
    return SUPERADMIN_PROJECT_BASE_URL + path;
  }

  private String startLaunch(String name, String fields) throws Exception {
    return id(send(post(url("/launch")), """
        {"name": "%s", "startTime": "%s", %s}
        """.formatted(name, START, fields)));
  }

  private String startItem(String launch, String name, String fields) throws Exception {
    String type = fields.contains("\"type\"") ? "" : "\"type\": \"STEP\",";
    return id(send(post(url("/item")), """
        {"name": "%s", "startTime": "%s", "launchUuid": "%s", %s %s}
        """.formatted(name, START, launch, type, fields)));
  }

  private String id(String response) {
    return jsonMapper.readTree(response).get("id").asString();
  }

  private String send(MockHttpServletRequestBuilder request, String body) throws Exception {
    String response = mockMvc.perform(request.with(token(oAuthHelper.getSuperadminToken()))
            .contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString();
    entityManager.flush();
    entityManager.clear();
    return response;
  }

  private long launchId(String uuid) {
    return jdbcTemplate.queryForObject("SELECT id FROM launch WHERE uuid = ?", Long.class, uuid);
  }

  private long itemId(String uuid) {
    return jdbcTemplate.queryForObject("SELECT item_id FROM test_item WHERE uuid = ?", Long.class, uuid);
  }

  private List<String> launchTexts(String uuid) {
    return jdbcTemplate.queryForObject("SELECT name, description FROM launch WHERE uuid = ?",
        (row, i) -> List.of(row.getString(1), row.getString(2)), uuid);
  }

  /**
   * Name, description, code reference and test case id.
   */
  private List<String> itemTexts(long id) {
    return jdbcTemplate.queryForObject("""
        SELECT name, coalesce(description, ''), coalesce(code_ref, ''), coalesce(test_case_id, '')
        FROM test_item WHERE item_id = ?
        """, (row, i) -> List.of(row.getString(1), row.getString(2), row.getString(3), row.getString(4)), id);
  }

  private List<String> attributes(String condition) {
    return jdbcTemplate.queryForList("SELECT key || '=' || value FROM "
        + (condition.startsWith("launch_id") ? "launch_attribute" : "item_attribute")
        + " WHERE NOT system AND " + condition, String.class);
  }

  private String comment(long itemId) {
    return jdbcTemplate.queryForObject("SELECT issue_description FROM issue WHERE issue_id = ?", String.class, itemId);
  }

  private List<String> tickets(long itemId) {
    return jdbcTemplate.queryForList("""
        SELECT concat_ws(' ', t.ticket_id, t.bts_project, t.url, t.bts_url, t.plugin_name)
        FROM ticket t JOIN issue_ticket it ON it.ticket_id = t.id WHERE it.issue_id = ? ORDER BY t.ticket_id
        """, String.class, itemId);
  }
}
