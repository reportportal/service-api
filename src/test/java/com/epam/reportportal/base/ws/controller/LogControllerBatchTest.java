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
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.core.log.CreateLogEntry;
import com.epam.reportportal.base.core.log.CreateLogHandler;
import com.epam.reportportal.base.core.log.CreateLogResult;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.reporting.BatchElementCreatedRS;
import com.epam.reportportal.base.reporting.BatchSaveOperatingRS;
import com.epam.reportportal.base.reporting.Constants;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockPart;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.Sql.ExecutionPhase;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Batches of logs. The logs are saved in transactions of their own, so the test runs without the test-managed
 * transaction and uses committed data.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Sql("/db/log/log-batch-fill.sql")
@Sql(scripts = "/db/log/log-batch-clean.sql", executionPhase = ExecutionPhase.AFTER_TEST_METHOD)
class LogControllerBatchTest extends BaseMvcTest {

  private static final String LAUNCH = "log-batch-launch";
  private static final String STEP = "log-batch-step";

  @Autowired
  private JsonMapper objectMapper;

  @Autowired
  private CreateLogHandler createLogHandler;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Test
  void wrongLogsDoNotAffectTheOthers() throws Exception {
    var badLevel = log(LAUNCH, STEP);
    badLevel.setLevel("!");
    var logs = List.of(log(LAUNCH, STEP), badLevel, log(null, STEP),
        log(null, "log-batch-foreign-step"), log(LAUNCH, STEP));

    var responses = send(logs);

    assertThat(responses).extracting(BatchElementCreatedRS::getId)
        .containsExactly(logs.get(0).getUuid(), null, logs.get(2).getUuid(), null,
            logs.get(4).getUuid());
    assertThat(responses.get(1).getMessage()).contains("Incorrect value in save log request");
    assertThat(responses.get(3).getMessage()).isEqualTo(
        "ReportPortalException: You do not have enough permissions.");
    awaitLogs("item_id = 9801", 3);
    awaitLogs("item_id = 9803", 0);
  }

  @Test
  void everyLogIsCheckedAgainstItsOwnLaunch() throws Exception {
    var logs = List.of(log(LAUNCH, STEP), log("log-batch-foreign-launch", STEP),
        log("unknown", STEP), log(" ", STEP));

    var responses = send(logs);

    assertThat(responses).extracting(BatchElementCreatedRS::getId)
        .containsExactly(logs.get(0).getUuid(), null, null, logs.get(3).getUuid());
    awaitLogs("item_id = 9801", 2);
  }

  @Test
  void logOfUnknownItemBecomesLaunchLog() throws Exception {
    var logs = List.of(log(LAUNCH, null), log(LAUNCH, "unknown"), log("unknown", "unknown"),
        log(null, null), log("log-batch-foreign-launch", "unknown"), log(LAUNCH, STEP));

    var responses = send(logs);

    assertThat(responses).extracting(BatchElementCreatedRS::getId)
        .containsExactly(logs.get(0).getUuid(), logs.get(1).getUuid(), null, null, null,
            logs.get(5).getUuid());
    assertThat(responses.get(2).getMessage()).isEqualTo(
        "ReportPortalException: Launch 'unknown' not found. Did you use correct Launch ID?");
    awaitLogs("launch_id = 9800 AND item_id IS NULL", 2);
    awaitLogs("item_id = 9801 AND launch_id IS NULL", 1);
  }

  @Test
  void logOfRetryBelongsToTheRetry() throws Exception {
    var responses = send(List.of(log(LAUNCH, "log-batch-retry"), log(LAUNCH, STEP),
        log(LAUNCH, "log-batch-orphan")));

    assertThat(responses).extracting(BatchElementCreatedRS::getId).element(0).isNotNull();
    assertThat(responses.get(2).getMessage()).startsWith("ReportPortalException: Launch");
    awaitLogs("item_id = 9802", 1);
    awaitLogs("item_id = 9801", 1);
  }

  @Test
  void itemUuidTheDatabaseRefusesFailsAlone() throws Exception {
    var logs = List.of(log(LAUNCH, STEP), log(LAUNCH, "a\u0000b"), log(LAUNCH, STEP));

    var responses = send(logs);

    assertThat(responses).extracting(BatchElementCreatedRS::getId)
        .containsExactly(logs.get(0).getUuid(), null, logs.get(2).getUuid());
    awaitLogs("item_id = 9801", 2);
  }

  @Test
  void uuidIsGeneratedWhenItIsNotSent() throws Exception {
    var log = log(LAUNCH, STEP);
    log.setUuid(null);

    var responses = send(List.of(log));

    awaitLogs("item_id = 9801 AND uuid = '" + responses.getFirst().getId() + "'", 1);
  }

  @Test
  void singleLogUsesTheSamePath() throws Exception {
    var log = log(LAUNCH, STEP);

    mockMvc.perform(post(DEFAULT_PROJECT_BASE_URL + "/log/entry")
        .with(token(oAuthHelper.getDefaultToken()))
        .contentType(MediaType.APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(log))).andExpect(status().isCreated());

    awaitLogs("item_id = 9801 AND log_level = 40000 AND project_id = 2 AND uuid = '"
        + log.getUuid() + "'", 1);
  }

  @Test
  void filesAreAttachedToTheirLogs() throws Exception {
    var logs = IntStream.range(0, 3).mapToObj(i -> log(LAUNCH, i == 2 ? null : STEP)).toList();
    logs.get(1).setFile(file("first.txt"));
    logs.get(2).setFile(file("second.txt"));

    var responses = send(logs, new MockPart("first.txt", "first.txt", "1".getBytes(), MediaType.TEXT_PLAIN),
        new MockPart("second.txt", "second.txt", "22".getBytes()));

    assertThat(responses).extracting(BatchElementCreatedRS::getId)
        .containsExactlyElementsOf(logs.stream().map(SaveLogRQ::getUuid).toList());
    awaitLogs("attachment_id IS NOT NULL", 2);
    assertThat(jdbcTemplate.queryForList("""
        SELECT l.uuid || ' ' || a.file_name || ' ' || a.file_size || ' ' || a.content_type || ' '
          || a.launch_id || ' ' || COALESCE(a.item_id, 0) || ' ' || l.log_message
        FROM log l JOIN attachment a ON a.id = l.attachment_id WHERE a.launch_id = 9800
        """, String.class)).containsExactlyInAnyOrder(
        logs.get(1).getUuid() + " first.txt 1 text/plain 9800 9801 message",
        logs.get(2).getUuid() + " second.txt 2 text/plain 9800 0 message");
  }

  @Test
  void acceptedLogsAreCommittedByOneInsertWhenTheResponseIsSent() throws Exception {
    send(IntStream.range(0, 10).mapToObj(i -> log(LAUNCH, STEP)).toList());

    assertThat(jdbcTemplate.queryForList("""
        SELECT count(*) FROM log WHERE item_id = 9801 GROUP BY xmin::text, cmin::text
        """, Integer.class)).containsExactly(10);
  }

  /**
   * Without a web request there is no open persistence context.
   */
  @Test
  void handlerDoesNotNeedAnOpenPersistenceContext() {
    var logs = List.of(log(LAUNCH, "log-batch-retry"), log(LAUNCH, "log-batch-child"),
        log(LAUNCH, null));

    var results = createLogHandler.createLogs(
        logs.stream().map(log -> new CreateLogEntry(log, null)).toList(),
        MembershipDetails.builder().withProjectId(2L).build());

    assertThat(results).extracting(CreateLogResult::id)
        .containsExactlyElementsOf(logs.stream().map(SaveLogRQ::getUuid).toList());
    awaitLogs("item_id IN (9802, 9805) OR launch_id = 9800", 3);
  }

  @Test
  void logTheDatabaseRefusesIsLostAlone() throws Exception {
    var logs = List.of(log(LAUNCH, STEP), log(LAUNCH, STEP), log(LAUNCH, STEP));
    logs.get(1).setUuid("x".repeat(37));

    var responses = send(logs);

    assertThat(responses).extracting(BatchElementCreatedRS::getId)
        .containsExactlyElementsOf(logs.stream().map(SaveLogRQ::getUuid).toList());
    awaitLogs("item_id = 9801", 2);
  }

  @Test
  void nulCharactersAreReplacedAndTheBatchIsOneInsert() throws Exception {
    var logs = List.of(log(LAUNCH, STEP), log(LAUNCH, STEP), log(LAUNCH, STEP));
    logs.get(1).setMessage("before\u0000after");

    var responses = send(logs);

    assertThat(responses).extracting(BatchElementCreatedRS::getId)
        .containsExactlyElementsOf(logs.stream().map(SaveLogRQ::getUuid).toList());
    assertThat(jdbcTemplate.queryForList("SELECT log_message FROM log WHERE item_id = 9801 ORDER BY id",
        String.class)).containsExactly("message", "before\uFFFDafter", "message");
    assertThat(jdbcTemplate.queryForList("""
        SELECT count(*) FROM log WHERE item_id = 9801 GROUP BY xmin::text, cmin::text
        """, Integer.class)).containsExactly(3);
  }

  @Test
  void nulCharactersOfSingleLogAreReplaced() throws Exception {
    var log = log(LAUNCH, STEP);
    log.setMessage("before\u0000after");

    mockMvc.perform(post(DEFAULT_PROJECT_BASE_URL + "/log/entry")
        .with(token(oAuthHelper.getDefaultToken()))
        .contentType(MediaType.APPLICATION_JSON)
        .content(objectMapper.writeValueAsBytes(log))).andExpect(status().isCreated());

    awaitLogs("item_id = 9801 AND log_message = 'before\uFFFDafter'", 1);
  }

  @Test
  void customAndUnknownLevelsAreResolved() throws Exception {
    jdbcTemplate.update("""
        INSERT INTO log_type (project_id, name, level, label_color, background_color, text_color, text_style)
        VALUES (2, 'batch level', 45123, '#000000', '#000000', '#000000', 'normal')
        """);
    try {
      var logs = List.of(log(LAUNCH, STEP), log(LAUNCH, STEP), log(LAUNCH, STEP));
      logs.get(0).setLevel("Batch Level");
      logs.get(1).setLevel("no such level");
      logs.get(2).setLevel(null);

      send(logs);

      awaitLogs("item_id = 9801 AND log_level = 45123", 1);
      awaitLogs("item_id = 9801 AND log_level = 60000", 2);
    } finally {
      jdbcTemplate.update("DELETE FROM log_type WHERE name = 'batch level'");
    }
  }

  private SaveLogRQ.File file(String name) {
    var file = new SaveLogRQ.File();
    file.setName(name);
    return file;
  }

  private SaveLogRQ log(String launchUuid, String itemUuid) {
    var log = new SaveLogRQ();
    log.setUuid(UUID.randomUUID().toString());
    log.setLaunchUuid(launchUuid);
    log.setItemUuid(itemUuid);
    log.setLevel("ERROR");
    log.setMessage("message");
    log.setLogTime(Instant.now());
    return log;
  }

  /**
   * The parts are added to a plain request, so that they are parsed by the multipart resolver as in production.
   */
  private List<BatchElementCreatedRS> send(List<SaveLogRQ> logs, MockPart... files)
      throws Exception {
    var json = new MockPart(Constants.LOG_REQUEST_JSON_PART, null,
        objectMapper.writeValueAsBytes(logs), MediaType.APPLICATION_JSON);
    var body = mockMvc.perform(post(DEFAULT_PROJECT_BASE_URL + "/log")
            .contentType(MediaType.MULTIPART_FORM_DATA)
            .with(request -> {
              request.addPart(json);
              Arrays.stream(files).forEach(request::addPart);
              return request;
            })
            .with(token(oAuthHelper.getDefaultToken())))
        .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    return objectMapper.readValue(body, BatchSaveOperatingRS.class).getResponses();
  }

  private void awaitLogs(String condition, int count) {
    await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(
        jdbcTemplate.queryForObject("SELECT count(*) FROM log WHERE " + condition, Integer.class))
        .isEqualTo(count));
  }
}
