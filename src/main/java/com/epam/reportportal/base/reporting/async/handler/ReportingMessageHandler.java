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

package com.epam.reportportal.base.reporting.async.handler;

import java.util.List;
import java.util.function.BiConsumer;
import org.springframework.amqp.core.Message;

/**
 * Handler for processing incoming RabbitMQ reporting messages (launch start/finish, item start/finish, logs).
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
public interface ReportingMessageHandler {

  void handleMessage(Message message);

  /**
   * Handles consecutive messages of one queue in their order. A failed message does not affect the other ones.
   *
   * @param messages  messages of the type of this handler
   * @param onHandled called in the order of the messages, exactly once for each of them, as soon as the message (or
   *                  several messages together) is handled; the second argument is the error, {@code null} if there is
   *                  none. An exception thrown by it stops the handling
   */
  default void handleMessages(List<Message> messages,
      BiConsumer<List<Message>, Exception> onHandled) {
    for (Message message : messages) {
      Exception failure = null;
      try {
        handleMessage(message);
      } catch (Exception e) {
        failure = e;
      }
      onHandled.accept(List.of(message), failure);
    }
  }

}
