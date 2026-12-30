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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rabbitmq.client.AMQP.BasicProperties;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Consumer;
import com.rabbitmq.client.Envelope;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.Connection;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareBatchMessageListener;

/**
 * The real container on a mocked channel: the deliveries come from the test instead of a broker.
 */
class ReportingListenerContainerTest {

  private static final String QUEUE = "queue";
  private static final int MAX_BATCH = 20;

  private final Channel channel = mock(Channel.class);
  private final BlockingQueue<Consumer> consumers = new LinkedBlockingQueue<>();
  private final BlockingQueue<List<String>> batches = new LinkedBlockingQueue<>();
  private final Semaphore permits = new Semaphore(0);

  private ReportingListenerContainer container;
  private long deliveryTag;

  @BeforeEach
  void setUp() throws Exception {
    Connection connection = mock(Connection.class);
    ConnectionFactory connectionFactory = mock(ConnectionFactory.class);
    when(connectionFactory.createConnection()).thenReturn(connection);
    when(connection.isOpen()).thenReturn(true);
    when(connection.createChannel(anyBoolean())).thenReturn(channel);
    when(channel.isOpen()).thenReturn(true);
    when(channel.basicConsume(anyString(), anyBoolean(), anyString(), anyBoolean(), anyBoolean(),
        anyMap(), any(Consumer.class))).thenAnswer(invocation -> {
          Consumer consumer = invocation.getArgument(6);
          consumer.handleConsumeOk("tag");
          consumers.add(consumer);
          return "tag";
        });
    container = new ReportingListenerContainer(connectionFactory, MAX_BATCH);
    container.setQueueNames(QUEUE);
    container.setPrefetchCount(50);
  }

  @AfterEach
  void tearDown() {
    permits.release(1000);
    container.stop();
  }

  @Test
  void singleMessageIsNotDelayed() throws Exception {
    Consumer consumer = start(blockingListener());
    permits.release(1000);

    for (int i = 0; i < 5; i++) {
      deliver(consumer, "m" + i);
      // the standard batch would wait one second for the next message
      assertThat(batches.poll(700, TimeUnit.MILLISECONDS)).containsExactly("m" + i);
    }
  }

  @Test
  void deliveredMessagesAreTakenTogetherInOrder() throws Exception {
    Consumer consumer = start(blockingListener());
    deliver(consumer, "first");
    assertThat(nextBatch()).containsExactly("first");

    for (int i = 0; i < 25; i++) {
      deliver(consumer, "m" + i);
    }
    permits.release(1000);

    assertThat(nextBatch()).hasSize(MAX_BATCH).startsWith("m0", "m1").endsWith("m19");
    assertThat(nextBatch()).containsExactly("m20", "m21", "m22", "m23", "m24");
    verify(channel).basicQos(50, false);
  }

  @Test
  void containerDoesNotSettleMessages() throws Exception {
    Consumer consumer = start(blockingListener());
    permits.release(1000);

    deliver(consumer, "m1");
    nextBatch();
    deliver(consumer, "m2");
    nextBatch();
    container.stop();

    verify(channel, never()).basicAck(anyLong(),
        anyBoolean());
  }

  @Test
  void deliveredMessagesAreHandledOnStop() throws Exception {
    Consumer consumer = start(blockingListener());
    deliver(consumer, "first");
    assertThat(nextBatch()).containsExactly("first");
    for (int i = 0; i < 5; i++) {
      deliver(consumer, "m" + i);
    }

    var stop = CompletableFuture.runAsync(container::stop);
    verify(channel, timeout(5000)).basicCancel("tag");
    permits.release(1000);
    stop.get(10, TimeUnit.SECONDS);

    assertThat(batches.stream().flatMap(List::stream).toList())
        .containsExactly("m0", "m1", "m2", "m3", "m4");
  }

  @Test
  void consumerRestartsWithNewChannelWhenListenerThrows() throws Exception {
    var failures = new Semaphore(1);
    Consumer consumer = start((messages, channelOfMessages) -> {
      if (failures.tryAcquire()) {
        throw new IllegalStateException("ack failed");
      }
      batches.add(List.of(new String(messages.getFirst().getBody(), StandardCharsets.UTF_8)));
    });

    deliver(consumer, "m");

    Consumer newConsumer = consumers.poll(10, TimeUnit.SECONDS);
    assertThat(newConsumer).isNotNull().isNotSameAs(consumer);
    deliver(newConsumer, "m");
    assertThat(nextBatch()).containsExactly("m");
    // the broker delivers the unsettled messages again only when their channel is closed
    verify(channel).close();
  }

  private ChannelAwareBatchMessageListener blockingListener() {
    return (messages, channelOfMessages) -> {
      batches.add(messages.stream()
          .map(message -> new String(message.getBody(), StandardCharsets.UTF_8)).toList());
      permits.acquireUninterruptibly();
    };
  }

  private Consumer start(ChannelAwareBatchMessageListener listener) throws InterruptedException {
    container.setMessageListener(listener);
    container.afterPropertiesSet();
    container.start();
    return consumers.poll(10, TimeUnit.SECONDS);
  }

  private void deliver(Consumer consumer, String body) throws Exception {
    consumer.handleDelivery("tag", new Envelope(++deliveryTag, false, "", QUEUE),
        new BasicProperties(), body.getBytes(StandardCharsets.UTF_8));
  }

  private List<String> nextBatch() throws InterruptedException {
    return batches.poll(10, TimeUnit.SECONDS);
  }
}
