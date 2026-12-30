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

import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.LAUNCH;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

/**
 * Reads what an access check needs to know about a launch. The {@code Launch} entity is not suitable for that, it comes
 * with all attributes and statistics.
 */
@Repository
@RequiredArgsConstructor
public class LaunchAccessQueries {

  private final DSLContext dsl;

  /**
   * Finds the project of a launch.
   *
   * @param launchId id of the launch
   * @return id of the project, empty when there is no such launch
   */
  public Optional<Long> findProjectId(Long launchId) {
    return dsl.select(LAUNCH.PROJECT_ID)
        .from(LAUNCH)
        .where(LAUNCH.ID.eq(launchId))
        .fetchOptional(LAUNCH.PROJECT_ID);
  }
}
