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

package com.epam.reportportal.base.health;

import org.springframework.amqp.rabbit.connection.Connection;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.connection.ConnectionListener;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.stereotype.Component;

/**
 * Health Indicator for rabbitmq. Reports the state of the shared connection tracked through connection events, so a
 * health request never opens a channel or talks to the broker and cannot stall behind reporting traffic.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
@Component
public class RabbitHealthIndicator extends AbstractHealthIndicator implements ConnectionListener {

  private volatile Connection connection;

  public RabbitHealthIndicator(
      @Qualifier("connectionFactory") ConnectionFactory connectionFactory) {
    super("Rabbit health check failed");
    connectionFactory.addConnectionListener(this);
  }

  @Override
  public void onCreate(Connection connection) {
    this.connection = connection;
  }

  @Override
  protected void doHealthCheck(Health.Builder builder) {
    Connection current = connection;
    if (current != null && current.isOpen()) {
      builder.up();
    } else {
      builder.down();
    }
  }
}
