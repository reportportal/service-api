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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.infrastructure.persistence.entity.activity.Activity;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.EventAction;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.EventObject;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.EventPriority;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.EventSubject;
import com.epam.reportportal.base.model.activity.ApiKeyActivityResource;
import com.epam.reportportal.base.ws.rabbit.activity.converter.ApiKeyCreatedEventConverter;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class ApiKeyCreatedEventTest {

  @Test
  void toActivityWhenApiKeyProvidedShouldBuildActivityWithExpectedFields() {
    var resource = new ApiKeyActivityResource();
    resource.setId(5L);
    resource.setName("ci-token");
    resource.setUserId(42L);

    var createdAt = Instant.parse("2025-01-15T10:00:00Z");
    var event = new ApiKeyCreatedEvent(resource, 100L, "actor", createdAt);

    Activity activity = new ApiKeyCreatedEventConverter().convert(event);

    assertTrue(event.shouldPublishToRabbitMq());
    assertNotNull(activity);
    assertEquals(EventAction.CREATE, activity.getAction());
    assertEquals("createApiKey", activity.getEventName());
    assertEquals(EventPriority.HIGH, activity.getPriority());
    assertEquals(5L, activity.getObjectId());
    assertEquals("ci-token", activity.getObjectName());
    assertEquals(EventObject.API_KEY, activity.getObjectType());
    assertEquals(createdAt, activity.getCreatedAt());
    assertEquals(100L, activity.getSubjectId());
    assertEquals("actor", activity.getSubjectName());
    assertEquals(EventSubject.USER, activity.getSubjectType());
  }
}
