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

package com.epam.reportportal.base.reporting.async.consumer;

import static com.epam.reportportal.base.reporting.async.config.RequestType.FINISH_TEST;
import static com.epam.reportportal.base.reporting.async.config.RequestType.LOG;
import static com.epam.reportportal.base.reporting.async.config.RequestType.START_TEST;
import static com.epam.reportportal.base.reporting.async.config.ReportingTopologyConfiguration.REPORTING_PARKING_LOT;
import static com.epam.reportportal.base.reporting.async.config.ReportingTopologyConfiguration.RETRY_EXCHANGE;
import static com.epam.reportportal.base.reporting.async.config.ReportingTopologyConfiguration.TTL_QUEUE_MS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.dao.UnknownCommitOutcomeException;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.async.config.MessageHeaders;
import com.epam.reportportal.base.reporting.async.config.RequestType;
import com.epam.reportportal.base.reporting.async.exception.ReportingErrorHandler;
import com.epam.reportportal.base.reporting.async.handler.ReportingMessageHandler;
import com.epam.reportportal.base.reporting.async.handler.provider.ReportingHandlerProvider;
import com.rabbitmq.client.AlreadyClosedException;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.ShutdownSignalException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;

class ReportingConsumerTest {

  private final Channel channel = mock(Channel.class);
  private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
  private final List<String> handled = new ArrayList<>();
  private final List<Long> failing = new ArrayList<>();
  private RuntimeException failure = new ReportPortalException(ErrorType.TEST_ITEM_NOT_FOUND, "x");

  private ReportingConsumer consumer;

  @BeforeEach
  void setUp() {
    when(channel.isOpen()).thenReturn(true);
    var errorHandler = new ReportingErrorHandler(rabbitTemplate);
    ReflectionTestUtils.setField(errorHandler, "maxRetryCount", 20);
    consumer = new ReportingConsumer(new ReportingHandlerProvider(Map.of(
        START_TEST, message -> handle("start", message),
        FINISH_TEST, message -> handle("finish", message),
        LOG, new ReportingMessageHandler() {
          @Override
          public void handleMessage(Message message) {
            handle("log", message);
          }

          @Override
          public void handleMessages(List<Message> messages,
              BiConsumer<List<Message>, Exception> onHandled) {
            if (failing.isEmpty()) {
              handled.add("logs " + messages.stream().map(ReportingConsumerTest::tag).toList());
              onHandled.accept(messages, null);
            } else {
              ReportingMessageHandler.super.handleMessages(messages, onHandled);
            }
          }
        })), errorHandler);
  }

  @Test
  void onlyConsecutiveLogsAreGroupedAndEachGroupIsAckedWhenHandled() throws Exception {
    consumer.onMessageBatch(messages(START_TEST, LOG, LOG, LOG, LOG, LOG, FINISH_TEST, LOG, LOG),
        channel);

    assertThat(handled).containsExactly("start 1", "logs [2, 3, 4, 5, 6]", "finish 7",
        "logs [8, 9]");
    var order = inOrder(channel);
    order.verify(channel).basicAck(1, true);
    order.verify(channel).basicAck(6, true);
    order.verify(channel).basicAck(7, true);
    order.verify(channel).basicAck(9, true);
    verifyNoMoreInteractions(channel);
    verifyNoInteractions(rabbitTemplate);
  }

  @Test
  void failedMessageIsRetriedAndItsNeighboursAreNot() throws Exception {
    failing.add(2L);
    var messages = messages(LOG, LOG, LOG);

    consumer.onMessageBatch(messages, channel);

    assertThat(handled).containsExactly("log 1", "log 2", "log 3");
    verify(rabbitTemplate).send(RETRY_EXCHANGE, TTL_QUEUE_MS, messages.get(1));
    verifyNoMoreInteractions(rabbitTemplate);
    assertThat(messages.get(1).getMessageProperties().getHeaders())
        .containsEntry("x-retry-count", 1).containsKey("exception");
    var order = inOrder(channel);
    order.verify(channel).basicAck(1, true);
    order.verify(channel).basicReject(2, false);
    order.verify(channel).basicAck(3, true);
  }

  @Test
  void messageWithOtherErrorOrUnknownTypeIsParked() throws Exception {
    failing.add(1L);
    failure = new IllegalArgumentException("wrong");
    var messages = messages(START_TEST, LOG, LOG);
    messages.get(1).getMessageProperties().setHeader(MessageHeaders.REQUEST_TYPE, "UNKNOWN");
    messages.get(2).getMessageProperties().getHeaders().remove(MessageHeaders.REQUEST_TYPE);

    consumer.onMessageBatch(messages, channel);

    for (Message message : messages) {
      verify(rabbitTemplate).send(REPORTING_PARKING_LOT, message);
      verify(channel).basicReject(tag(message), false);
    }
    verify(channel, never()).basicAck(anyLong(), anyBoolean());
  }

  @Test
  void messageIsRequeuedOnceAfterUnknownCommitOutcome() throws Exception {
    failing.add(1L);
    failure = new UnknownCommitOutcomeException(new IllegalStateException("connection lost"));
    var messages = messages(LOG);

    consumer.onMessageBatch(messages, channel);

    verify(channel).basicReject(1, true);
    verifyNoInteractions(rabbitTemplate);

    messages.getFirst().getMessageProperties().setRedelivered(true);
    consumer.onMessageBatch(messages, channel);

    verify(channel).basicReject(1, false);
    verify(rabbitTemplate).send(REPORTING_PARKING_LOT, messages.getFirst());
  }

  @Test
  void nothingIsHandledAfterFailedAck() throws Exception {
    doThrow(new AlreadyClosedException(new ShutdownSignalException(true, false, null, null)))
        .when(channel).basicAck(2, true);
    var messages = messages(LOG, LOG, FINISH_TEST);

    assertThatThrownBy(() -> consumer.onMessageBatch(messages, channel))
        .isInstanceOf(AlreadyClosedException.class);

    assertThat(handled).containsExactly("logs [1, 2]");
  }

  @Test
  void failedMessageIsNotSentToRetryWhenItWillBeDeliveredAgain() {
    failing.add(1L);
    when(channel.isOpen()).thenReturn(false);
    var messages = messages(LOG, LOG);

    assertThatThrownBy(() -> consumer.onMessageBatch(messages, channel))
        .hasMessageContaining("delivered again");

    assertThat(handled).containsExactly("log 1");
    verifyNoInteractions(rabbitTemplate);
  }

  @Test
  void errorOfRetryPublishingDoesNotStopTheConsumer() throws Exception {
    failing.add(1L);
    doThrow(new AmqpConnectException(new RuntimeException("no broker"))).when(rabbitTemplate)
        .send(anyString(), eq(TTL_QUEUE_MS), any(Message.class));

    consumer.onMessageBatch(messages(LOG, LOG), channel);

    verify(channel).basicReject(1, false);
    verify(channel).basicAck(2, true);
  }

  private void handle(String type, Message message) {
    handled.add(type + " " + tag(message));
    if (failing.contains(tag(message))) {
      throw failure;
    }
  }

  private static long tag(Message message) {
    return message.getMessageProperties().getDeliveryTag();
  }

  private List<Message> messages(RequestType... types) {
    List<Message> messages = new ArrayList<>();
    for (RequestType type : types) {
      var properties = new MessageProperties();
      properties.setDeliveryTag(messages.size() + 1L);
      properties.setHeader(MessageHeaders.REQUEST_TYPE, type.name());
      messages.add(new Message(new byte[0], properties));
    }
    return messages;
  }
}
