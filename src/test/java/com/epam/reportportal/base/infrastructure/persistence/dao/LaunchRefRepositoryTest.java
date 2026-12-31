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

package com.epam.reportportal.base.infrastructure.persistence.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.jdbc.Sql;

@Sql("/db/fill/launch/launch-fill.sql")
class LaunchRefRepositoryTest extends BaseMvcTest {

  @Autowired
  private LaunchRefRepository launchRefRepository;

  @Autowired
  private LaunchRepository launchRepository;

  @PersistenceContext
  private EntityManager entityManager;

  @Test
  void refByIdEqualsEntity() {
    Launch launch = launchRepository.findById(100L).orElseThrow();

    assertRefEqualsEntity(launch, launchRefRepository.findRefById(100L).orElseThrow());
  }

  @Test
  void refByUuidEqualsEntity() {
    Launch launch = launchRepository.findByUuid("uuid 11").orElseThrow();

    assertRefEqualsEntity(launch, launchRefRepository.findRefByUuid("uuid 11").orElseThrow());
  }

  @Test
  void refOfRerunLaunchWithExplicitStartTime() {
    Instant startTime = Instant.parse("2024-06-01T12:34:56.123456Z");
    Launch launch = launchRepository.findById(100L).orElseThrow();
    launch.setRerun(true);
    launch.setStartTime(startTime);
    entityManager.flush();

    LaunchRef ref = launchRefRepository.findRefById(100L).orElseThrow();

    assertTrue(ref.rerun());
    assertEquals(startTime, ref.startTime());
  }

  @Test
  void emptyWhenLaunchDoesNotExist() {
    assertTrue(launchRefRepository.findRefById(-1L).isEmpty());
    assertTrue(launchRefRepository.findRefByUuid("no such uuid").isEmpty());
  }

  private static void assertRefEqualsEntity(Launch launch, LaunchRef ref) {
    assertEquals(launch.getId(), ref.id());
    assertEquals(launch.getUuid(), ref.uuid());
    assertEquals(launch.getProjectId(), ref.projectId());
    assertEquals(launch.getUserId(), ref.userId());
    assertEquals(launch.getStatus(), ref.status());
    assertEquals(launch.isRerun(), ref.rerun());
    assertEquals(launch.getName(), ref.name());
    assertEquals(launch.getStartTime().truncatedTo(ChronoUnit.MICROS),
        ref.startTime().truncatedTo(ChronoUnit.MICROS));
  }
}
