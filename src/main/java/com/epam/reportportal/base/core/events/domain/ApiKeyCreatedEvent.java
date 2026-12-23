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

package com.epam.reportportal.base.core.events.domain;

import com.epam.reportportal.base.model.activity.ApiKeyActivityResource;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Event published when a user API key is created.
 */
@Getter
@NoArgsConstructor
public class ApiKeyCreatedEvent extends AbstractEvent<Void> {

  private ApiKeyActivityResource apiKeyActivityResource;

  /**
   * Constructs an ApiKeyCreatedEvent.
   *
   * @param apiKeyActivityResource The created API key, without the secret
   * @param userId                 The ID of the user who created the key
   * @param userLogin              The login of the user who created the key
   * @param occurredAt             The key creation time
   */
  public ApiKeyCreatedEvent(ApiKeyActivityResource apiKeyActivityResource, Long userId, String userLogin,
      Instant occurredAt) {
    super(userId, userLogin);
    this.apiKeyActivityResource = apiKeyActivityResource;
    this.occurredAt = occurredAt;
  }
}
