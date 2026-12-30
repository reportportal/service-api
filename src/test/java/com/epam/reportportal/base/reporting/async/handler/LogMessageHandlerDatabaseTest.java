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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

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
import com.epam.reportportal.base.reporting.async.config.ReportingTopologyConfiguration;
import com.epam.reportportal.base.reporting.async.config.RequestType;
import com.epam.reportportal.base.reporting.async.consumer.ReportingConsumer;
import com.epam.reportportal.base.reporting.async.exception.ReportingErrorHandler;
import com.epam.reportportal.base.reporting.async.handler.provider.ReportingHandlerProvider;
import com.epam.reportportal.base.ws.BaseMvcTest;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpIOException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.Sql.ExecutionPhase;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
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
  @Autowired
  private DSLContext dsl;
  @Autowired
  private PlatformTransactionManager transactionManager;

  private DataStoreService dataStoreService;

  private LogMessageHandler handler;

  @BeforeEach
  void setUp() {
    dataStoreService = mock(DataStoreService.class);
    handler = handler(logBatchWriter);
  }

  private LogMessageHandler handler(LogBatchWriter writer) {
    return new LogMessageHandler(logTargetResolver, writer,
        new AttachmentBinaryDataServiceImpl(mock(ContentTypeResolver.class),
            mock(FilePathGenerator.class), dataStoreService, attachmentRepository,
            createLogAttachmentService, writer, mock(FeatureFlagHandler.class)),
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
    request.setUuid("x".repeat(37));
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

  @Test
  void consecutiveLogsAreSavedWithOneStatementAndWrongOnesDoNotAffectThem() {
    var messages = List.of(plain("log-batch-step", "1"), plain("log-batch-retry", "2"),
        plain(null, "3"), plain("unknown", "4"), plain("log-batch-foreign-step", "5"),
        plain("log-batch-step", "6"), plain("log-batch-step", "7"));

    var results = handleTogether(messages);

    assertThat(results).containsExactly("3 null", "1 ReportPortalException", "1 null", "2 null");
    assertThat(logs()).containsExactly("9801 0 1 40000 0", "9802 0 2 40000 0", "0 9800 3 40000 0",
        "9801 0 6 40000 0", "9801 0 7 40000 0");
    assertThat(statements()).containsExactly("1 2 3", "6 7");
  }

  @Test
  void logWithAttachmentKeepsItsPlaceInTheGroup() {
    var request = request("log-batch-step");
    request.setMessage("3");
    request.setFile(file("report.txt"));

    var results = handleTogether(List.of(plain("log-batch-step", "1"), plain("log-batch-step", "2"),
        message(request, binary()), plain("log-batch-step", "4"), plain("log-batch-step", "5")));

    assertThat(results).containsExactly("2 null", "1 null", "2 null");
    assertThat(statements()).containsExactly("1 2", "3", "4 5");
    assertThat(jdbcTemplate.queryForObject("""
        SELECT l.log_message FROM log l JOIN attachment a ON a.id = l.attachment_id
        WHERE l.item_id = 9801
        """, String.class)).isEqualTo("3");
  }

  @Test
  void logTheDatabaseRefusesFailsAlone() {
    // the log uuid is made of the text and is too long
    var results = handleTogether(List.of(plain("log-batch-step", "1"),
        plain("log-batch-step", "x".repeat(37)), plain("log-batch-step", "3")));

    assertThat(results).hasSize(3);
    assertThat(results.get(0)).isEqualTo("1 null");
    assertThat(results.get(1)).startsWith("1 ").isNotEqualTo("1 null");
    assertThat(results.get(2)).isEqualTo("1 null");
    assertThat(logs()).containsExactly("9801 0 1 40000 0", "9801 0 3 40000 0");
  }

  @Test
  void nulCharactersAreReplaced() {
    var request = request("log-batch-step");
    request.setMessage("a\u0000b");
    request.setFile(file("re\u0000port.txt"));
    handler.handleMessage(message(request, binary()));

    var inGroup = request("log-batch-step");
    inGroup.setMessage("2\u0000");
    assertThat(handleTogether(List.of(plain("log-batch-step", "1"), message(inGroup, null),
        plain("log-batch-step", "3")))).containsExactly("3 null");

    assertThat(logMessages()).containsExactly("a\uFFFDb", "1", "2\uFFFD", "3");
    assertThat(statements()).containsExactly("a\uFFFDb", "1 2\uFFFD 3");
    assertThat(jdbcTemplate.queryForList("SELECT file_name FROM attachment WHERE item_id = 9801", String.class))
        .containsExactly("re\uFFFDport.txt");
  }

  private List<String> logMessages() {
    return jdbcTemplate.queryForList("SELECT log_message FROM log WHERE item_id = 9801 ORDER BY id", String.class);
  }

  @Test
  void wrongMessageIsDiscardedInTheGroup() {
    var wrong = new Message("not a json".getBytes(StandardCharsets.UTF_8),
        plain("log-batch-step", "2").getMessageProperties());

    assertThat(handleTogether(List.of(plain("log-batch-step", "1"), wrong,
        plain("log-batch-step", "3")))).containsExactly("1 null", "1 null", "1 null");

    assertThat(logs()).containsExactly("9801 0 1 40000 0", "9801 0 3 40000 0");
  }

  /**
   * START, LOG x5, FINISH, LOG x3 with an unknown item in the middle, through the consumer.
   */
  @Test
  void mixedSequenceKeepsItsOrder() throws Exception {
    List<Integer> logsSeen = new ArrayList<>();
    ReportingMessageHandler countLogs = message -> logsSeen.add(logs().size());
    var rabbitTemplate = mock(RabbitTemplate.class);
    var channel = openChannel();
    var messages = delivered(List.of(plain(null, "start"), plain("log-batch-step", "1"),
        plain("log-batch-step", "2"), plain("log-batch-step", "3"), plain("log-batch-step", "4"),
        plain("log-batch-step", "5"), plain(null, "finish"), plain("log-batch-step", "6"),
        plain("unknown", "7"), plain("log-batch-step", "8")));
    messages.get(0).getMessageProperties()
        .setHeader(MessageHeaders.REQUEST_TYPE, RequestType.START_TEST.name());
    messages.get(6).getMessageProperties()
        .setHeader(MessageHeaders.REQUEST_TYPE, RequestType.FINISH_TEST.name());

    consumer(countLogs, rabbitTemplate).onMessageBatch(messages, channel);

    assertThat(logsSeen).containsExactly(0, 5);
    assertThat(statements()).containsExactly("1 2 3 4 5", "6", "8");
    verify(rabbitTemplate).send(ReportingTopologyConfiguration.RETRY_EXCHANGE,
        ReportingTopologyConfiguration.TTL_QUEUE_MS, messages.get(8));
    verifyNoMoreInteractions(rabbitTemplate);
    var order = inOrder(channel);
    order.verify(channel).basicAck(1, true);
    order.verify(channel).basicAck(6, true);
    order.verify(channel).basicAck(7, true);
    order.verify(channel).basicAck(8, true);
    order.verify(channel).basicReject(9, false);
    order.verify(channel).basicAck(10, true);
  }

  /**
   * The ack of the first group is lost, so the broker delivers everything again.
   */
  @Test
  void storedLogsAreNotSavedAgainAfterRedelivery() throws Exception {
    var rabbitTemplate = mock(RabbitTemplate.class);
    List<Integer> logsSeen = new ArrayList<>();
    var consumer = consumer(message -> logsSeen.add(logs().size()), rabbitTemplate);
    var messages = delivered(List.of(plain("log-batch-step", "1"), plain("log-batch-step", "2"),
        plain(null, "finish"), plain("log-batch-step", "3"), plain("log-batch-step", "4")));
    messages.get(2).getMessageProperties()
        .setHeader(MessageHeaders.REQUEST_TYPE, RequestType.FINISH_TEST.name());
    var closedChannel = openChannel();
    doThrow(new IOException("connection lost")).when(closedChannel).basicAck(2, true);

    assertThatThrownBy(() -> consumer.onMessageBatch(messages, closedChannel))
        .isInstanceOf(AmqpIOException.class);
    assertThat(statements()).containsExactly("1 2");
    assertThat(logsSeen).isEmpty();

    messages.forEach(message -> message.getMessageProperties().setRedelivered(true));
    consumer.onMessageBatch(messages, openChannel());

    assertThat(statements()).containsExactly("1 2", "3", "4");
    assertThat(logsSeen).containsExactly(2);
    verifyNoInteractions(rabbitTemplate);
  }

  /**
   * The rows are committed, but the answer to the commit is lost.
   */
  @Test
  void logsAreNotLostOrRepeatedAfterUnknownCommitOutcome() throws Exception {
    var rabbitTemplate = mock(RabbitTemplate.class);
    var brokenTransactions = mock(PlatformTransactionManager.class);
    when(brokenTransactions.getTransaction(any()))
        .thenAnswer(call -> transactionManager.getTransaction(call.getArgument(0)));
    doAnswer(call -> {
      transactionManager.commit(call.getArgument(0));
      throw new TransactionSystemException("connection lost");
    }).when(brokenTransactions).commit(any());
    var normalHandler = handler;
    var messages = delivered(List.of(plain("log-batch-step", "1"), plain("log-batch-step", "2")));
    var channel = openChannel();

    handler = handler(new LogBatchWriter(dsl, brokenTransactions));
    consumer(null, rabbitTemplate).onMessageBatch(messages, channel);
    verify(channel).basicReject(1, true);
    verify(channel).basicReject(2, true);

    handler = normalHandler;
    messages.forEach(message -> message.getMessageProperties().setRedelivered(true));
    consumer(null, rabbitTemplate).onMessageBatch(messages, channel);

    verify(channel).basicAck(1, true);
    verify(channel).basicAck(2, true);
    assertThat(statements()).containsExactly("1 2");
    verifyNoInteractions(rabbitTemplate);
  }

  @Test
  void redeliveredLogIsComparedWithLogsOfItsOwner() {
    var withAttachment = request("log-batch-step");
    withAttachment.setFile(file("report.txt"));
    // all the logs have the same UUID and different owners
    var messages = List.of(message(withAttachment, binary()),
        message(request("log-batch-retry"), null), message(request(null), null));
    messages.forEach(message -> message.getMessageProperties().setRedelivered(true));

    handler.handleMessages(messages, (handled, failure) -> assertThat(failure).isNull());
    handler.handleMessages(messages, (handled, failure) -> assertThat(failure).isNull());

    assertThat(logs()).hasSize(3);
    assertThat(jdbcTemplate.queryForObject(
        "SELECT count(*) FROM attachment WHERE item_id = 9801", Integer.class)).isOne();
    verifyNoInteractions(dataStoreService);
  }

  private Channel openChannel() {
    var channel = mock(Channel.class);
    when(channel.isOpen()).thenReturn(true);
    return channel;
  }

  private ReportingConsumer consumer(ReportingMessageHandler itemHandler,
      RabbitTemplate rabbitTemplate) {
    var errorHandler = new ReportingErrorHandler(rabbitTemplate);
    ReflectionTestUtils.setField(errorHandler, "maxRetryCount", 20);
    ReportingMessageHandler items = itemHandler == null ? message -> { } : itemHandler;
    return new ReportingConsumer(new ReportingHandlerProvider(Map.of(RequestType.LOG, handler,
        RequestType.START_TEST, items, RequestType.FINISH_TEST, items)), errorHandler);
  }

  private List<Message> delivered(List<Message> messages) {
    for (int i = 0; i < messages.size(); i++) {
      var properties = messages.get(i).getMessageProperties();
      properties.setDeliveryTag(i + 1L);
      properties.setHeader(MessageHeaders.REQUEST_TYPE, RequestType.LOG.name());
    }
    return messages;
  }

  /**
   * Returns the number of messages and the error of each call back.
   */
  private List<String> handleTogether(List<Message> messages) {
    List<String> results = new ArrayList<>();
    handler.handleMessages(messages, (handled, failure) -> results.add(handled.size() + " "
        + (failure == null ? null : failure.getClass().getSimpleName())));
    return results;
  }

  private Message plain(String itemUuid, String text) {
    var request = request(itemUuid);
    request.setMessage(text);
    request.setUuid("log-uuid-" + text);
    return message(request, null);
  }

  /**
   * Returns the messages of the logs saved by each transaction.
   */
  private List<String> statements() {
    return jdbcTemplate.queryForList("""
        SELECT string_agg(log_message, ' ' ORDER BY id)
        FROM log WHERE item_id BETWEEN 9800 AND 9805 OR launch_id IN (9800, 9801)
        GROUP BY xmin::text, cmin::text ORDER BY min(id)
        """, String.class);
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
