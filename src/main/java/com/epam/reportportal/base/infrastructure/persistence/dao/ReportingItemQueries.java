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

import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.ISSUE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TEST_ITEM;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TEST_ITEM_RESULTS;

import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

/**
 * Single-row and single-statement reads for the item start and finish paths, where loading a {@link TestItem} with
 * its results, parameters and attributes costs several statements.
 * <p>
 * The queries go through jOOQ: they do not flush the persistence context and do not see changes of managed entities
 * that are not flushed yet. Each method says what its caller has to guarantee.
 */
@Repository
@RequiredArgsConstructor
public class ReportingItemQueries {

  private final DSLContext dsl;

  /**
   * What a finished child needs to know about its parent, see {@link ItemState}.
   * <p>
   * The caller must have no unflushed change of the item, its results or its issue in the persistence context.
   *
   * @param itemId {@link TestItem#getItemId()}
   * @return the state, or empty if there is no such item
   */
  public Optional<ItemState> findItemState(Long itemId) {
    return dsl.select(TEST_ITEM.HAS_CHILDREN, TEST_ITEM_RESULTS.STATUS, ISSUE.ISSUE_ID)
        .from(TEST_ITEM)
        .leftJoin(TEST_ITEM_RESULTS).on(TEST_ITEM_RESULTS.RESULT_ID.eq(TEST_ITEM.ITEM_ID))
        .leftJoin(ISSUE).on(ISSUE.ISSUE_ID.eq(TEST_ITEM.ITEM_ID))
        .where(TEST_ITEM.ITEM_ID.eq(itemId))
        .fetchOptional(r -> new ItemState(Boolean.TRUE.equals(r.get(TEST_ITEM.HAS_CHILDREN)),
            Optional.ofNullable(r.get(TEST_ITEM_RESULTS.STATUS))
                .map(status -> StatusEnum.valueOf(status.getLiteral())).orElse(null),
            r.get(ISSUE.ISSUE_ID) != null));
  }

  /**
   * Names of the items with the given ids, for the unique id and the test case hash of a new item. An id without an
   * item is absent from the result; an item without a name is present with a {@code null} value.
   * <p>
   * The caller must have no unflushed new item or name change among the ids in the persistence context.
   *
   * @param itemIds ids of {@link TestItem}
   * @return {@link TestItem#getName()} by {@link TestItem#getItemId()}
   */
  public Map<Long, String> findNamesByIds(Collection<Long> itemIds) {
    Map<Long, String> names = new HashMap<>();
    dsl.select(TEST_ITEM.ITEM_ID, TEST_ITEM.NAME)
        .from(TEST_ITEM)
        .where(TEST_ITEM.ITEM_ID.eq(DSL.any(itemIds.toArray(new Long[0]))))
        .forEach(r -> names.put(r.get(TEST_ITEM.ITEM_ID), r.get(TEST_ITEM.NAME)));
    return names;
  }

  /**
   * The committed state of an item as its finished child sees it.
   *
   * @param hasChildren {@link TestItem#isHasChildren()}
   * @param status      status of the item, {@code null} if the item has no results row
   * @param hasIssue    whether an issue is attached to the item
   */
  public record ItemState(boolean hasChildren, StatusEnum status, boolean hasIssue) {

  }
}
