/*
 * Copyright 2019 EPAM Systems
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

import static com.epam.reportportal.base.core.events.domain.ActivityTestHelper.checkActivity;

import com.epam.reportportal.base.infrastructure.persistence.entity.activity.Activity;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.ActivityDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.EventAction;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.EventObject;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.EventPriority;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.EventSubject;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.LaunchModeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.model.activity.LaunchActivityResource;
import com.epam.reportportal.base.ws.rabbit.activity.converter.LaunchDeletedEventConverter;
import com.epam.reportportal.base.ws.rabbit.activity.converter.LaunchFinishedEventConverter;
import com.epam.reportportal.base.ws.rabbit.activity.converter.LaunchStartedEventConverter;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
class LaunchEventsTest {

  private static Activity getExpectedActivity(EventAction action, EventPriority priority) {
    Activity activity = new Activity();
    activity.setAction(action);
    activity.setEventName(action.getValue().concat("Launch"));
    activity.setPriority(priority);
    activity.setObjectType(EventObject.LAUNCH);
    activity.setSubjectId(1L);
    activity.setSubjectName("user");
    activity.setSubjectType(EventSubject.USER);
    activity.setProjectId(3L);
    activity.setObjectId(2L);
    activity.setOrganizationId(1L);
    activity.setCreatedAt(Instant.now());
    activity.setObjectName("name #5");
    activity.setDetails(new ActivityDetails());
    return activity;
  }

  @Test
  void started() {
    final String name = "name";
    LaunchStartedEvent event = new LaunchStartedEvent(getLaunch(name), 1L, "user", 1L);
    LaunchStartedEventConverter converter = new LaunchStartedEventConverter();
    final Activity actual = converter.convert(event);
    final Activity expected = getExpectedActivity(EventAction.START, EventPriority.LOW);
    checkActivity(expected, actual);
  }

  @Test
  void finished() {
    final String name = "name";
    Launch launch = new Launch();
    launch.setId(2L);
    launch.setName(name);
    launch.setNumber(5L);
    launch.setProjectId(3L);
    launch.setMode(LaunchModeEnum.DEFAULT);
    LaunchFinishedEvent event = new LaunchFinishedEvent(launch, 1L, "user", 1L);
    LaunchFinishedEventConverter converter = new LaunchFinishedEventConverter();
    final Activity actual = converter.convert(event);
    final Activity expected = getExpectedActivity(EventAction.FINISH, EventPriority.LOW);
    checkActivity(expected, actual);
  }

  private static LaunchActivityResource getLaunch(String name) {
    LaunchActivityResource launch = new LaunchActivityResource();
    launch.setId(2L);
    launch.setName(name);
    launch.setNumber(5L);
    launch.setProjectId(3L);
    return launch;
  }

  @Test
  void deleted() {
    final String name = "name";
    LaunchDeletedEvent event = new LaunchDeletedEvent(getLaunch(name), 1L, "user", 1L);
    LaunchDeletedEventConverter converter = new LaunchDeletedEventConverter();
    final Activity actual = converter.convert(event);
    final Activity expected = getExpectedActivity(EventAction.DELETE, EventPriority.MEDIUM);
    checkActivity(expected, actual);
  }
}
