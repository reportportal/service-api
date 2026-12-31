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
import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JTestItem.TEST_ITEM;
import static org.jooq.impl.DSL.coalesce;

import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JTestItem;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

/**
 * Finds the launches of items without loading the items.
 * <p>
 * The query goes through jOOQ: it puts no {@link TestItem} into the persistence context. A writer that has to take the
 * locks of the launches first can load the items after that and gets their committed state.
 */
@Repository
@RequiredArgsConstructor
public class ItemLaunchRepository {

  private static final JTestItem MAIN_ITEM = TEST_ITEM.as("main_item");

  private final DSLContext dsl;

  /**
   * Finds the launches the items belong to. A retry has no launch of its own, it belongs to the launch of its main
   * item. Unknown ids are ignored.
   *
   * @param itemIds {@link TestItem#getItemId()}
   * @return every launch once, in no particular order
   */
  public List<ItemLaunch> findLaunches(Collection<Long> itemIds) {
    return dsl.selectDistinct(LAUNCH.ID, LAUNCH.PROJECT_ID)
        .from(TEST_ITEM)
        .leftJoin(MAIN_ITEM).on(MAIN_ITEM.ITEM_ID.eq(TEST_ITEM.RETRY_OF))
        .join(LAUNCH).on(LAUNCH.ID.eq(coalesce(TEST_ITEM.LAUNCH_ID, MAIN_ITEM.LAUNCH_ID)))
        .where(TEST_ITEM.ITEM_ID.in(itemIds))
        .fetch(r -> new ItemLaunch(r.get(LAUNCH.ID), r.get(LAUNCH.PROJECT_ID)));
  }

  /**
   * A launch and its project.
   */
  public record ItemLaunch(Long launchId, Long projectId) {

  }
}
