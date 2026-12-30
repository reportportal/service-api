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

import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.USERS;

import java.util.Collection;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

/**
 * Reads the logins of many users with one query.
 */
@Repository
@RequiredArgsConstructor
public class UserLoginQueries {

  private final DSLContext dsl;

  /**
   * Finds logins by user ids.
   *
   * @param ids ids of the users
   * @return logins by user id, an unknown id has no entry
   */
  public Map<Long, String> findLoginsByIds(Collection<Long> ids) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    return dsl.select(USERS.ID, USERS.LOGIN)
        .from(USERS)
        .where(USERS.ID.eq(DSL.any(ids.toArray(Long[]::new))))
        .fetchMap(USERS.ID, USERS.LOGIN);
  }
}
