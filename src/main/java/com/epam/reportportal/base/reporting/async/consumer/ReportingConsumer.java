/*
 * Copyright 2025 EPAM Systems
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

import com.epam.reportportal.base.infrastructure.persistence.dao.UnknownCommitOutcomeException;
import com.epam.reportportal.base.reporting.async.config.MessageHeaders;
import com.epam.reportportal.base.reporting.async.config.RequestType;
import com.epam.reportportal.base.reporting.async.exception.ReportingErrorHandler;
import com.epam.reportportal.base.reporting.async.handler.ReportingMessageHandler;
import com.epam.reportportal.base.reporting.async.handler.provider.ReportingHandlerProvider;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpIOException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.listener.ListenerExecutionFailedException;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareBatchMessageListener;

/**
 * RabbitMQ message listener that receives reporting messages and dispatches them to the appropriate
 * {@link com.epam.reportportal.base.reporting.async.handler.ReportingMessageHandler}. Consecutive messages of one type
 * are passed to the handler together, the order of the messages does not change.
 *
 * <p>Settles the messages itself, as soon as they are handled: after a crash only the messages which were in work are
 * handled again, not the whole batch.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
@Slf4j
@RequiredArgsConstructor
public class ReportingConsumer implements ChannelAwareBatchMessageListener {

  private final ReportingHandlerProvider handlerProvider;
  private final ReportingErrorHandler errorHandler;

  @Override
  public void onMessageBatch(List<Message> messages, Channel channel) {
    int from = 0;
    while (from < messages.size()) {
      Object type = getRequestType(messages.get(from));
      int to = from + 1;
      while (to < messages.size() && Objects.equals(type, getRequestType(messages.get(to)))) {
        to++;
      }
      handle(type, messages.subList(from, to), channel);
      from = to;
    }
  }

  private void handle(Object requestType, List<Message> messages, Channel channel) {
    Optional<ReportingMessageHandler> messageHandler;
    try {
      messageHandler = handlerProvider.provideHandler(RequestType.valueOf((String) requestType));
    } catch (RuntimeException e) {
      settle(messages, e, channel);
      return;
    }
    messageHandler.ifPresentOrElse(
        handler -> handler.handleMessages(messages,
            (handled, failure) -> settle(handled, failure, channel)),
        () -> settle(messages, null, channel));
  }

  /**
   * An exception thrown here means that the channel is closed. The broker delivers again all the messages which are not
   * settled, so nothing else from the batch may be handled now.
   *
   * <p>After an unknown outcome of a commit the message goes back to the queue once: the handler skips a redelivered
   * message if its data is stored. If the commit fails again, the message is parked.
   */
  private void settle(List<Message> messages, Exception failure, Channel channel) {
    try {
      if (failure == null) {
        // all the previous messages are already settled, so one frame is enough
        channel.basicAck(getDeliveryTag(messages.getLast()), true);
        return;
      }
      for (Message message : messages) {
        if (!channel.isOpen()) {
          throw new IOException("Channel is closed, the message will be delivered again", failure);
        }
        boolean requeue = failure instanceof UnknownCommitOutcomeException
            && !Boolean.TRUE.equals(message.getMessageProperties().getRedelivered());
        if (!requeue) {
          handleFailure(message, failure);
        }
        channel.basicReject(getDeliveryTag(message), requeue);
      }
    } catch (IOException e) {
      throw new AmqpIOException(e);
    }
  }

  private void handleFailure(Message message, Exception failure) {
    try {
      errorHandler.handleError(
          new ListenerExecutionFailedException("Listener threw exception", failure, message));
    } catch (RuntimeException e) {
      log.error("Unable to send a failed reporting message to a retry or parking lot queue", e);
    }
  }

  private Object getRequestType(Message message) {
    return message.getMessageProperties().getHeaders().get(MessageHeaders.REQUEST_TYPE);
  }

  private long getDeliveryTag(Message message) {
    return message.getMessageProperties().getDeliveryTag();
  }
}
