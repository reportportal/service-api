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

package com.epam.reportportal.base.reporting.async.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.epam.reportportal.base.core.configs.rabbit.DeserializablePair;
import com.epam.reportportal.base.infrastructure.commons.ContentTypeResolver;
import com.epam.reportportal.base.infrastructure.persistence.binary.CreateLogAttachmentService;
import com.epam.reportportal.base.infrastructure.persistence.binary.DataStoreService;
import com.epam.reportportal.base.infrastructure.persistence.binary.impl.AttachmentBinaryDataServiceImpl;
import com.epam.reportportal.base.infrastructure.persistence.commons.BinaryDataMetaInfo;
import com.epam.reportportal.base.infrastructure.persistence.dao.AttachmentRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogBatchWriter;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogTargetResolver;
import com.epam.reportportal.base.infrastructure.persistence.filesystem.FilePathGenerator;
import com.epam.reportportal.base.infrastructure.persistence.service.LogTypeResolver;
import com.epam.reportportal.base.infrastructure.persistence.util.FeatureFlagHandler;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import com.epam.reportportal.base.reporting.async.config.MessageHeaders;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.Sql.ExecutionPhase;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Log messages against the database. The handler is not a bean of the test context, so it is built here.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Sql("/db/log/log-batch-fill.sql")
@Sql(scripts = "/db/log/log-batch-clean.sql", executionPhase = ExecutionPhase.AFTER_TEST_METHOD)
class LogMessageHandlerDatabaseTest extends BaseMvcTest {

  private static final long PROJECT_ID = 2L;

  @Autowired
  private LogTargetResolver logTargetResolver;
  @Autowired
  private LogBatchWriter logBatchWriter;
  @Autowired
  private CreateLogAttachmentService createLogAttachmentService;
  @Autowired
  private AttachmentRepository attachmentRepository;
  @Autowired
  private LogTypeResolver logTypeResolver;
  @Autowired
  private JsonMapper jsonMapper;
  @Autowired
  private JdbcTemplate jdbcTemplate;

  private DataStoreService dataStoreService;

  private LogMessageHandler handler;

  @BeforeEach
  void setUp() {
    dataStoreService = mock(DataStoreService.class);
    handler = new LogMessageHandler(logTargetResolver, logBatchWriter,
        new AttachmentBinaryDataServiceImpl(mock(ContentTypeResolver.class),
            mock(FilePathGenerator.class), dataStoreService, attachmentRepository,
            createLogAttachmentService, logBatchWriter, mock(FeatureFlagHandler.class)),
        jsonMapper, logTypeResolver);
  }

  @Test
  void savesItemRetryAndLaunchLogs() {
    handler.handleMessage(message(request("log-batch-step"), null));
    handler.handleMessage(message(request("log-batch-retry"), null));
    handler.handleMessage(message(request(null), null));

    assertThat(logs()).containsExactly("9801 0 message 40000 0", "9802 0 message 40000 0",
        "0 9800 message 40000 0");
  }

  @Test
  void savesLogAndAttachmentInOneTransaction() {
    var request = request("log-batch-step");
    request.setFile(file("report.txt"));

    handler.handleMessage(message(request, binary()));

    assertThat(jdbcTemplate.queryForList("""
        SELECT concat_ws(' ', a.file_id, a.thumbnail_id, a.file_name, a.content_type, a.file_size,
          a.project_id, a.launch_id, a.item_id, a.xmin::text = l.xmin::text)
        FROM log l JOIN attachment a ON a.id = l.attachment_id WHERE l.item_id = 9801
        """, String.class)).containsExactly(
        "file-id thumb-id report.txt text/plain 10 2 9800 9801 t");
    verifyNoInteractions(dataStoreService);
  }

  @Test
  void logIsKeptWhenItsAttachmentCannotBeSaved() {
    var request = request("log-batch-step");
    request.setFile(file("x".repeat(513)));
    var message = message(request, binary());

    assertThatThrownBy(() -> handler.handleMessage(message)).isInstanceOf(RuntimeException.class);

    assertThat(logs()).containsExactly("9801 0 message 40000 0");
    verify(dataStoreService).delete("file-id");
    verify(dataStoreService).delete("thumb-id");
  }

  @Test
  void fileIsKeptWhenTheLogItselfCannotBeSaved() {
    var request = request("log-batch-step");
    request.setMessage("nul \u0000");
    request.setFile(file("report.txt"));
    var message = message(request, binary());

    assertThatThrownBy(() -> handler.handleMessage(message)).isInstanceOf(RuntimeException.class);

    assertThat(logs()).isEmpty();
    verifyNoInteractions(dataStoreService);
  }

  @Test
  void logOfUnknownItemOrLaunchIsRetried() {
    var unknownItem = message(request("unknown"), null);
    assertThatThrownBy(() -> handler.handleMessage(unknownItem))
        .isInstanceOfSatisfying(ReportPortalException.class,
            e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.TEST_ITEM_NOT_FOUND));

    var request = request(null);
    request.setLaunchUuid("unknown");
    var unknownLaunch = message(request, null);
    assertThatThrownBy(() -> handler.handleMessage(unknownLaunch))
        .isInstanceOfSatisfying(ReportPortalException.class,
            e -> assertThat(e.getErrorType()).isEqualTo(ErrorType.LAUNCH_NOT_FOUND));
  }

  @Test
  void foreignLogIsDroppedWithItsFile() {
    var request = request("log-batch-foreign-step");
    request.setFile(file("report.txt"));

    handler.handleMessage(message(request, binary()));

    assertThat(logs()).isEmpty();
    verify(dataStoreService).delete("file-id");
    verify(dataStoreService).delete("thumb-id");
  }

  private List<String> logs() {
    return jdbcTemplate.queryForList("""
        SELECT concat_ws(' ', coalesce(item_id, 0), coalesce(launch_id, 0), log_message, log_level,
          coalesce(attachment_id, 0))
        FROM log WHERE item_id BETWEEN 9800 AND 9805 OR launch_id IN (9800, 9801) ORDER BY id
        """, String.class);
  }

  private BinaryDataMetaInfo binary() {
    return new BinaryDataMetaInfo("file-id", "thumb-id", "text/plain", 10L);
  }

  private SaveLogRQ.File file(String name) {
    var file = new SaveLogRQ.File();
    file.setName(name);
    return file;
  }

  private SaveLogRQ request(String itemUuid) {
    var request = new SaveLogRQ();
    request.setUuid("log-uuid");
    request.setLaunchUuid("log-batch-launch");
    request.setItemUuid(itemUuid);
    request.setLevel("error");
    request.setMessage("message");
    request.setLogTime(Instant.now());
    return request;
  }

  private Message message(SaveLogRQ request, BinaryDataMetaInfo metaInfo) {
    var properties = new MessageProperties();
    properties.setHeader(MessageHeaders.PROJECT_ID, PROJECT_ID);
    return new Message(jsonMapper.writeValueAsString(DeserializablePair.of(request, metaInfo))
        .getBytes(StandardCharsets.UTF_8), properties);
  }
}
