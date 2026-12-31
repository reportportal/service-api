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

import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import java.time.Instant;

/**
 * The columns of a {@link Launch} the reporting hot paths need to resolve and validate a launch. Read with one
 * single-row statement instead of loading the entity with its attributes and statistics. It is a snapshot of the
 * committed row: not managed, not cached and never written back.
 *
 * @param id        {@link Launch#getId()}
 * @param uuid      {@link Launch#getUuid()}
 * @param projectId {@link Launch#getProjectId()}
 * @param userId    {@link Launch#getUserId()}, the owner; may be {@code null}
 * @param status    {@link Launch#getStatus()}
 * @param rerun     {@link Launch#isRerun()}
 * @param name      {@link Launch#getName()}
 * @param startTime {@link Launch#getStartTime()}
 */
public record LaunchRef(Long id, String uuid, Long projectId, Long userId, StatusEnum status,
                        boolean rerun, String name, Instant startTime) {

}
