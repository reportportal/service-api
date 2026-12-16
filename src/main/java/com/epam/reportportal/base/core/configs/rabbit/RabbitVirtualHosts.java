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

package com.epam.reportportal.base.core.configs.rabbit;

import com.rabbitmq.http.client.Client;

/**
 * Virtual host handling through the RabbitMQ management API.
 */
public final class RabbitVirtualHosts {

  private RabbitVirtualHosts() {
  }

  /**
   * Creates the virtual host unless it already exists. Creating a virtual host, like reading a
   * single one, requires the {@code administrator} tag, while the virtual host list shows a
   * {@code management} user every virtual host it has access to. Checking the list first lets an
   * installation whose virtual hosts were created in advance run without broker-wide administrator
   * rights.
   *
   * @param client      management API client
   * @param virtualHost virtual host name
   */
  public static void createIfMissing(Client client, String virtualHost) {
    boolean exists = client.getVhosts().stream().anyMatch(it -> virtualHost.equals(it.getName()));
    if (!exists) {
      client.createVhost(virtualHost);
    }
  }
}
