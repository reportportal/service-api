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

import com.rabbitmq.client.Channel;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.BlockingQueueConsumer;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;

/**
 * Passes to the listener, as one batch, the messages which the broker has already delivered. The standard batch of
 * {@link SimpleMessageListenerContainer} waits for each next message up to the receive timeout, so the last messages of
 * a burst would be late. Here only the first message of a batch is waited for, the next ones are taken without waiting.
 *
 * <p>The listener settles the messages itself. If it throws an exception, the channel is closed, and the broker
 * delivers the messages which are not settled again. Has one consumer: the timeout is a property of the container.
 */
public class ReportingListenerContainer extends SimpleMessageListenerContainer {

  private final int maxBatchSize;

  /**
   * Creates a container.
   *
   * @param connectionFactory connection factory
   * @param maxBatchSize      the largest number of messages in a batch
   */
  public ReportingListenerContainer(ConnectionFactory connectionFactory, int maxBatchSize) {
    super(connectionFactory);
    this.maxBatchSize = maxBatchSize;
    setAcknowledgeMode(AcknowledgeMode.MANUAL);
    setConsumerBatchEnabled(true);
    setAfterReceivePostProcessors(this::onReceived);
  }

  @Override
  protected void doStart() {
    setBatchSize(maxBatchSize);
    super.doStart();
  }

  @Override
  protected BlockingQueueConsumer createBlockingQueueConsumer() {
    waitForNextMessage();
    return super.createBlockingQueueConsumer();
  }

  @Override
  protected void executeListener(Channel channel, Object data) {
    waitForNextMessage();
    super.executeListener(channel, data);
  }

  /**
   * An exception of this type is not swallowed by the consumer: it restarts with a new channel.
   */
  @Override
  protected void handleListenerException(Throwable ex) {
    throw new IllegalStateException("Reporting messages are not settled", ex);
  }

  /**
   * Called on the consumer thread for each message, before the next one is requested. A stopping container does not
   * collect batches: a cancelled consumer without deliveries throws an exception, and the messages collected before it
   * would go back to the queue.
   */
  private Message onReceived(Message message) {
    setReceiveTimeout(0);
    if (!isActive()) {
      setBatchSize(1);
    }
    return message;
  }

  private void waitForNextMessage() {
    setReceiveTimeout(DEFAULT_RECEIVE_TIMEOUT);
  }
}
