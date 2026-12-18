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

package com.epam.reportportal.base.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.connection.Connection;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.boot.health.contributor.Status;

@ExtendWith(MockitoExtension.class)
class RabbitHealthIndicatorTest {

  @Mock
  private ConnectionFactory connectionFactory;

  @Mock
  private Connection connection;

  private RabbitHealthIndicator indicator;

  @BeforeEach
  void setUp() {
    indicator = new RabbitHealthIndicator(connectionFactory);
    verify(connectionFactory).addConnectionListener(indicator);
  }

  @Test
  void downBeforeConnectionIsCreated() {
    assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);
  }

  @Test
  void upWhileConnectionIsOpen() {
    when(connection.isOpen()).thenReturn(true);
    indicator.onCreate(connection);

    assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
  }

  @Test
  void downOnceConnectionIsLost() {
    when(connection.isOpen()).thenReturn(false);
    indicator.onCreate(connection);

    assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);
  }

  @Test
  void healthCheckDoesNotTouchTheBroker() {
    when(connection.isOpen()).thenReturn(true);
    indicator.onCreate(connection);

    indicator.health();

    verify(connection).isOpen();
    verifyNoMoreInteractions(connection, connectionFactory);
  }
}
