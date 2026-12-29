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

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * Tracks which of the messages published in one {@code invoke} scope the broker has confirmed. A
 * message is identified by its position in the request. The confirms arrive on a
 * thread of the RabbitMQ client.
 */
final class BatchConfirms {

  private final ConcurrentNavigableMap<Long, Integer> unconfirmed = new ConcurrentSkipListMap<>();
  private final Set<Integer> sent = ConcurrentHashMap.newKeySet();
  private final Set<Integer> rejected = ConcurrentHashMap.newKeySet();

  /**
   * Must be called before the message is published, otherwise its confirm can arrive too early.
   */
  void expect(long deliveryTag, int position) {
    sent.add(position);
    unconfirmed.put(deliveryTag, position);
  }

  void ack(long deliveryTag, boolean multiple) {
    confirmed(deliveryTag, multiple).clear();
  }

  void nack(long deliveryTag, boolean multiple) {
    Map<Long, Integer> positions = confirmed(deliveryTag, multiple);
    rejected.addAll(positions.values());
    positions.clear();
  }

  private Map<Long, Integer> confirmed(long deliveryTag, boolean multiple) {
    return multiple ? unconfirmed.headMap(deliveryTag, true)
        : unconfirmed.subMap(deliveryTag, true, deliveryTag, true);
  }

  boolean isSent(int position) {
    return sent.contains(position);
  }

  boolean isRejected(int position) {
    return rejected.contains(position);
  }

  boolean isUnconfirmed(int position) {
    return unconfirmed.containsValue(position);
  }
}
