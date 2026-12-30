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

import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JLaunch.LAUNCH;

import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.ResultQuery;
import org.springframework.stereotype.Repository;

/**
 * Reads {@link LaunchRef} projections of {@link Launch}.
 * <p>
 * The queries go through jOOQ: they do not flush the persistence context and do not see changes of a managed
 * {@link Launch} that are not flushed yet. Use them where the launch is not modified earlier in the same transaction.
 */
@Repository
@RequiredArgsConstructor
public class LaunchRefRepository {

  private final DSLContext dsl;

  /**
   * Finds the projection of the launch by its id.
   *
   * @param id {@link Launch#getId()}
   * @return the projection, or empty if there is no such launch
   */
  public Optional<LaunchRef> findRefById(Long id) {
    return findRef(LAUNCH.ID.eq(id));
  }

  /**
   * Finds the projection of the launch by its uuid.
   *
   * @param uuid {@link Launch#getUuid()}
   * @return the projection, or empty if there is no such launch
   */
  public Optional<LaunchRef> findRefByUuid(String uuid) {
    return findRef(LAUNCH.UUID.eq(uuid));
  }

  /**
   * Finds the projections of several launches. Unknown ids are ignored.
   *
   * @param ids {@link Launch#getId()}
   * @return the projections in no particular order
   */
  public List<LaunchRef> findRefsByIds(Collection<Long> ids) {
    return selectRefs(LAUNCH.ID.in(ids)).fetch(LaunchRefRepository::toRef);
  }

  private Optional<LaunchRef> findRef(Condition condition) {
    return selectRefs(condition).fetchOptional(LaunchRefRepository::toRef);
  }

  private ResultQuery<? extends Record> selectRefs(Condition condition) {
    return dsl.select(LAUNCH.ID, LAUNCH.UUID, LAUNCH.PROJECT_ID, LAUNCH.USER_ID, LAUNCH.STATUS,
            LAUNCH.RERUN, LAUNCH.NAME, LAUNCH.START_TIME)
        .from(LAUNCH)
        .where(condition);
  }

  private static LaunchRef toRef(Record r) {
    return new LaunchRef(r.get(LAUNCH.ID), r.get(LAUNCH.UUID),
        r.get(LAUNCH.PROJECT_ID), r.get(LAUNCH.USER_ID),
        StatusEnum.valueOf(r.get(LAUNCH.STATUS).getLiteral()), r.get(LAUNCH.RERUN),
        r.get(LAUNCH.NAME), r.get(LAUNCH.START_TIME));
  }
}
