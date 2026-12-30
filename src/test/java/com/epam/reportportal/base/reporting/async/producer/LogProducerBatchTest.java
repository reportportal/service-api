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

package com.epam.reportportal.base.reporting.async.producer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.log.CreateLogEntry;
import com.epam.reportportal.base.core.log.CreateLogResult;
import com.epam.reportportal.base.core.log.impl.SaveLogBinaryDataTaskAsync;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import com.epam.reportportal.base.reporting.async.config.MessageHeaders;
import com.epam.reportportal.base.reporting.async.config.ReportingTopologyConfiguration;
import com.rabbitmq.client.AMQP.BasicProperties;
import com.rabbitmq.client.ConfirmCallback;
import com.rabbitmq.client.ConfirmListener;
import jakarta.inject.Provider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.ChannelProxy;
import org.springframework.amqp.rabbit.connection.Connection;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.core.task.TaskExecutor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

/**
 * Batches of logs published through a real {@link RabbitTemplate} to a channel that plays the broker.
 */
class LogProducerBatchTest {

  /**
   * What the broker does with the published messages before the wait for the confirms ends.
   */
  private interface Broker {

    boolean confirm(ConfirmCallback acks, ConfirmCallback nacks) throws Exception;
  }

  private static final long FIRST_TAG = 7;

  private final List<String> published = new ArrayList<>();
  private final List<BasicProperties> properties = new ArrayList<>();
  private final List<ConfirmCallback> callbacks = new ArrayList<>();
  private ChannelProxy channel;
  private LogProducer producer;
  private MembershipDetails membership;
  private String failingMessage;

  @BeforeEach
  void setUp() throws Exception {
    published.clear();
    properties.clear();
    callbacks.clear();
    failingMessage = null;
    channel = mock(ChannelProxy.class);
    when(channel.isConfirmSelected()).thenReturn(true);
    when(channel.isOpen()).thenReturn(true);
    when(channel.getNextPublishSeqNo()).thenAnswer(call -> FIRST_TAG + published.size());
    when(channel.addConfirmListener(any(ConfirmCallback.class), any(ConfirmCallback.class)))
        .thenAnswer(call -> {
          callbacks.clear();
          callbacks.add(call.getArgument(0));
          callbacks.add(call.getArgument(1));
          return mock(ConfirmListener.class);
        });
    doAnswer(call -> {
      String body = new String(call.getArgument(4, byte[].class), StandardCharsets.UTF_8);
      if (failingMessage != null && body.contains(failingMessage)) {
        throw new IOException("channel is closed");
      }
      assertThat(call.getArgument(0, String.class))
          .isEqualTo(ReportingTopologyConfiguration.REPORTING_EXCHANGE);
      published.add(body);
      properties.add(call.getArgument(3));
      return null;
    }).when(channel).basicPublish(any(), any(), anyBoolean(), any(), any());

    Connection connection = mock(Connection.class);
    when(connection.createChannel(anyBoolean())).thenReturn(channel);
    ConnectionFactory connectionFactory = mock(ConnectionFactory.class);
    when(connectionFactory.createConnection()).thenReturn(connection);
    when(connectionFactory.isSimplePublisherConfirms()).thenReturn(true);
    RabbitTemplate rabbitTemplate = new RabbitTemplate(connectionFactory);
    rabbitTemplate.setMessageConverter(
        new JacksonJsonMessageConverter(JsonMapper.builder().build()));

    producer = new LogProducer();
    ReflectionTestUtils.setField(producer, "rabbitTemplate", rabbitTemplate);
    ReflectionTestUtils.setField(producer, "taskExecutor", (TaskExecutor) Runnable::run);
    membership = mock(MembershipDetails.class);
    when(membership.getProjectId()).thenReturn(1L);
  }

  @Test
  void confirmsAreAwaitedOnceForTheBatch() throws Exception {
    broker((acks, nacks) -> {
      acks.handle(FIRST_TAG + 49, true);
      return true;
    });

    var results = send(logs(50));

    assertThat(results).extracting(CreateLogResult::id)
        .containsExactlyElementsOf(IntStream.range(0, 50).mapToObj(i -> "log-" + i).toList());
    assertThat(published).hasSize(50);
    assertThat(published.get(3)).contains("log-3");
    assertThat(properties.get(3).getHeaders()).containsEntry(MessageHeaders.HASH_ON, "launch")
        .containsEntry(MessageHeaders.PROJECT_ID, 1L)
        .containsEntry(MessageHeaders.ITEM_ID, "item-3")
        .containsEntry(MessageHeaders.REQUEST_TYPE, "LOG");
    verify(channel, times(1)).waitForConfirms(anyLong());
  }

  @Test
  void largeBatchIsConfirmedInParts() throws Exception {
    broker((acks, nacks) -> true);

    var results = send(logs(LogProducer.CONFIRM_BATCH_SIZE + 1));

    assertThat(results).noneMatch(CreateLogResult::isFailed);
    verify(channel, times(2)).waitForConfirms(anyLong());
  }

  @Test
  void refusedMessageFailsAlone() throws Exception {
    broker((acks, nacks) -> {
      acks.handle(FIRST_TAG + 1, true);
      nacks.handle(FIRST_TAG + 2, false);
      acks.handle(FIRST_TAG + 4, true);
      return false;
    });

    var results = send(logs(5));

    assertThat(results).extracting(CreateLogResult::id)
        .containsExactly("log-0", "log-1", null, "log-3", "log-4");
    assertThat(results.get(2).error()).isInstanceOf(ReportPortalException.class)
        .hasMessageContaining(
            "The message broker rejected (nack) the LOG request for 'log-2', so it was not saved.");
  }

  @Test
  void onlyUnconfirmedMessagesFailOnTimeout() throws Exception {
    broker((acks, nacks) -> {
      acks.handle(FIRST_TAG, false);
      acks.handle(FIRST_TAG + 2, false);
      throw new TimeoutException();
    });

    var results = send(logs(4));

    assertThat(results).extracting(CreateLogResult::id)
        .containsExactly("log-0", null, "log-2", null);
    verify(channel, times(1)).waitForConfirms(anyLong());
  }

  @Test
  void wrongLogDoesNotStopTheOthers() throws Exception {
    broker((acks, nacks) -> true);
    var logs = logs(3);
    logs.get(1).setLaunchUuid(null);
    logs.get(2).setUuid(" ");

    var results = send(logs);

    assertThat(results).extracting(CreateLogResult::isFailed).containsExactly(false, true, false);
    assertThat(results.get(1).error())
        .hasMessageContaining("Launch UUID should not be null or empty.");
    assertThat(results.get(2).id()).isNotBlank().isEqualTo(logs.get(2).getUuid());
    assertThat(published).hasSize(2);
  }

  @Test
  void messagesAfterAClosedChannelArePublishedOnTheirOwn() throws Exception {
    broker((acks, nacks) -> true);
    failingMessage = "log-1";

    var results = send(logs(4));

    assertThat(results).extracting(CreateLogResult::id)
        .containsExactly(null, null, "log-2", "log-3");
    assertThat(published).hasSize(3);
  }

  @Test
  void allLogsFailWhenThereIsNoConnection() throws Exception {
    ConnectionFactory connectionFactory = mock(ConnectionFactory.class);
    when(connectionFactory.createConnection()).thenThrow(new IllegalStateException("no broker"));
    RabbitTemplate rabbitTemplate = new RabbitTemplate(connectionFactory);
    ReflectionTestUtils.setField(producer, "rabbitTemplate", rabbitTemplate);
    rabbitTemplate.setMessageConverter(
        new JacksonJsonMessageConverter(JsonMapper.builder().build()));

    var results = send(logs(3));

    assertThat(results).allMatch(result -> result.error().getMessage().contains("no broker"));
    verify(connectionFactory, times(1)).createConnection();
    verify(channel, never()).waitForConfirms(anyLong());
  }

  @Test
  @SuppressWarnings("unchecked")
  void logWithFileIsPublishedOnItsOwn() throws Exception {
    broker((acks, nacks) -> true);
    var task = mock(SaveLogBinaryDataTaskAsync.class);
    when(task.withRequest(any())).thenReturn(task);
    when(task.withFile(any())).thenReturn(task);
    when(task.withProjectId(any())).thenReturn(task);
    Provider<SaveLogBinaryDataTaskAsync> provider = mock(Provider.class);
    when(provider.get()).thenReturn(task);
    ReflectionTestUtils.setField(producer, "saveLogBinaryDataTask", provider);
    var logs = logs(3);

    var results = producer.createLogs(List.of(new CreateLogEntry(logs.get(0), null),
        new CreateLogEntry(logs.get(1), new MockMultipartFile("file", new byte[]{1})),
        new CreateLogEntry(logs.get(2), null)), membership);

    assertThat(results).extracting(CreateLogResult::id)
        .containsExactly("log-0", "log-1", "log-2");
    assertThat(published).hasSize(3);
    verify(channel, times(2)).waitForConfirms(anyLong());
  }

  private void broker(Broker broker) throws Exception {
    when(channel.waitForConfirms(anyLong())).thenAnswer(
        call -> broker.confirm(callbacks.get(0), callbacks.get(1)));
  }

  private List<CreateLogResult> send(List<SaveLogRQ> logs) {
    return producer.createLogs(logs.stream().map(log -> new CreateLogEntry(log, null)).toList(),
        membership);
  }

  private List<SaveLogRQ> logs(int count) {
    return IntStream.range(0, count).mapToObj(i -> {
      var log = new SaveLogRQ();
      log.setUuid("log-" + i);
      log.setLaunchUuid("launch");
      log.setItemUuid("item-" + i);
      log.setMessage("message");
      return log;
    }).toList();
  }
}
