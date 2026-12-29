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
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.LAUNCH;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TEST_ITEM;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TEST_ITEM_RESULTS;

import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.jooq.enums.JStatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JIssue;
import com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JTestItem;
import com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JTestItemResults;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import javax.annotation.Nullable;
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
   * Locks the results row of an item if the item is still in progress: the compare half of the compare-and-set every
   * writer of a terminal status does. A concurrent transaction that holds the row is waited for; afterwards the
   * status is checked again on the row it has committed.
   * <p>
   * The lock is {@code FOR NO KEY UPDATE}, the strength the status update itself takes. It must be the first lock the
   * transaction takes on a row of the item: the results trigger and the attributes lock the {@code test_item} row
   * after it.
   *
   * @param itemId {@link TestItem#getItemId()}
   * @return {@code true} if the row is locked and the item is in progress. {@code false} if it is not in progress;
   * the row may be locked all the same: if the query had to wait for the transaction that finished the item,
   * PostgreSQL keeps the lock on the new version of the row although the row is not returned
   */
  public boolean lockResultsIfInProgress(Long itemId) {
    return dsl.select(TEST_ITEM_RESULTS.RESULT_ID)
        .from(TEST_ITEM_RESULTS)
        .where(TEST_ITEM_RESULTS.RESULT_ID.eq(itemId))
        .and(TEST_ITEM_RESULTS.STATUS.eq(JStatusEnum.IN_PROGRESS))
        .forNoKeyUpdate()
        .fetchOptional()
        .isPresent();
  }

  /**
   * The same check for many items with one statement. The rows are locked in the order of their ids.
   *
   * @param itemIds ids of {@link TestItem}
   * @return the ids, in ascending order, of the items that are in progress; their results rows are locked
   */
  public List<Long> lockResultsOfInProgress(Collection<Long> itemIds) {
    return dsl.select(TEST_ITEM_RESULTS.RESULT_ID)
        .from(TEST_ITEM_RESULTS)
        .where(TEST_ITEM_RESULTS.RESULT_ID.eq(DSL.any(itemIds.toArray(new Long[0]))))
        .and(TEST_ITEM_RESULTS.STATUS.eq(JStatusEnum.IN_PROGRESS))
        .orderBy(TEST_ITEM_RESULTS.RESULT_ID)
        .forNoKeyUpdate()
        .fetch(TEST_ITEM_RESULTS.RESULT_ID);
  }

  /**
   * Locks the results row of an item whatever its status is, see {@link #lockResultsIfInProgress(Long)} for the lock.
   *
   * @param itemId {@link TestItem#getItemId()}
   * @return the status of the item under the lock, or empty if there is no such row
   */
  public Optional<StatusEnum> lockResults(Long itemId) {
    return dsl.select(TEST_ITEM_RESULTS.STATUS)
        .from(TEST_ITEM_RESULTS)
        .where(TEST_ITEM_RESULTS.RESULT_ID.eq(itemId))
        .forNoKeyUpdate()
        .fetchOptional(r -> StatusEnum.valueOf(r.get(TEST_ITEM_RESULTS.STATUS).getLiteral()));
  }

  /**
   * What the finish of an item without children depends on outside its own rows: the status of the launch and the
   * state of the parent. A plain read of committed data that locks nothing.
   *
   * @param parentId {@link TestItem#getParentId()}, {@code null} for a root item
   * @param launchId id of the launch
   * @return the state, or empty if there is no such launch
   */
  public Optional<LeafFinishState> findLeafFinishState(@Nullable Long parentId, Long launchId) {
    return dsl.select(LAUNCH.STATUS, TEST_ITEM.ITEM_ID, TEST_ITEM.HAS_CHILDREN, TEST_ITEM_RESULTS.STATUS,
            ISSUE.ISSUE_ID)
        .from(LAUNCH)
        .leftJoin(TEST_ITEM).on(parentId == null ? DSL.falseCondition() : TEST_ITEM.ITEM_ID.eq(parentId))
        .leftJoin(TEST_ITEM_RESULTS).on(TEST_ITEM_RESULTS.RESULT_ID.eq(TEST_ITEM.ITEM_ID))
        .leftJoin(ISSUE).on(ISSUE.ISSUE_ID.eq(TEST_ITEM.ITEM_ID))
        .where(LAUNCH.ID.eq(launchId))
        .fetchOptional(r -> new LeafFinishState(StatusEnum.valueOf(r.get(LAUNCH.STATUS).getLiteral()),
            r.get(TEST_ITEM.ITEM_ID) == null ? null
                : new ItemState(Boolean.TRUE.equals(r.get(TEST_ITEM.HAS_CHILDREN)),
                    Optional.ofNullable(r.get(TEST_ITEM_RESULTS.STATUS))
                        .map(status -> StatusEnum.valueOf(status.getLiteral())).orElse(null),
                    r.get(ISSUE.ISSUE_ID) != null)));
  }

  /**
   * The committed state of an item without children that is about to be finished, together with the state of its
   * parent: one statement in place of {@link #findItemState(Long)} for the parent. A plain read that locks nothing.
   * <p>
   * The item was loaded before the lock of the launch was waited for. Called as a statement of its own after the
   * lock, this shows what the transactions that held the lock meanwhile have committed: every writer of the status of
   * a counted item, and the retry that takes an item out of the launch, hold that lock.
   * <p>
   * The caller must have no unflushed change of the item, the parent, their results or the issue of the parent in
   * the persistence context.
   *
   * @param itemId   {@link TestItem#getItemId()}
   * @param parentId {@link TestItem#getParentId()}, {@code null} for a root item
   * @return the state, or empty if there is no such item
   */
  public Optional<FinishedLeafState> findStateOfLeafAndParent(Long itemId, @Nullable Long parentId) {
    JTestItem parent = TEST_ITEM.as("parent");
    JTestItemResults parentResults = TEST_ITEM_RESULTS.as("parent_results");
    JIssue parentIssue = ISSUE.as("parent_issue");
    return dsl.select(TEST_ITEM_RESULTS.STATUS, TEST_ITEM.RETRY_OF, TEST_ITEM.LAUNCH_ID, TEST_ITEM.HAS_RETRIES,
            parent.ITEM_ID, parent.HAS_CHILDREN, parentResults.STATUS, parentIssue.ISSUE_ID)
        .from(TEST_ITEM)
        .leftJoin(TEST_ITEM_RESULTS).on(TEST_ITEM_RESULTS.RESULT_ID.eq(TEST_ITEM.ITEM_ID))
        .leftJoin(parent).on(parentId == null ? DSL.falseCondition() : parent.ITEM_ID.eq(parentId))
        .leftJoin(parentResults).on(parentResults.RESULT_ID.eq(parent.ITEM_ID))
        .leftJoin(parentIssue).on(parentIssue.ISSUE_ID.eq(parent.ITEM_ID))
        .where(TEST_ITEM.ITEM_ID.eq(itemId))
        .fetchOptional(r -> new FinishedLeafState(toStatus(r.get(TEST_ITEM_RESULTS.STATUS)),
            r.get(TEST_ITEM.RETRY_OF), r.get(TEST_ITEM.LAUNCH_ID), Boolean.TRUE.equals(r.get(TEST_ITEM.HAS_RETRIES)),
            r.get(parent.ITEM_ID) == null ? null
                : new ItemState(Boolean.TRUE.equals(r.get(parent.HAS_CHILDREN)),
                    toStatus(r.get(parentResults.STATUS)), r.get(parentIssue.ISSUE_ID) != null)));
  }

  @Nullable
  private static StatusEnum toStatus(@Nullable JStatusEnum status) {
    return status == null ? null : StatusEnum.valueOf(status.getLiteral());
  }

  /**
   * Tells whether the descendants of an item have all left {@link StatusEnum#IN_PROGRESS}, for a caller that has just
   * seen one in progress. A descendant may be finishing right now in a transaction that does not hold the lock of
   * the launch: such a transaction holds the results row, so this query waits for it and checks the row again. If a
   * descendant is still in progress after that, its results row stays locked {@code FOR SHARE} until the caller's
   * transaction ends: its finish starts only afterwards and sees everything the caller has seen.
   * <p>
   * The same rows as {@code TestItemRepository.hasItemsInStatusByParent}. The query does not flush the persistence
   * context; that query, called just before, has done it.
   *
   * @param parentId   {@link TestItem#getItemId()} of the parent
   * @param launchId   {@link TestItem#getLaunchId()} of the parent
   * @param parentPath {@link TestItem#getPath()} of the parent
   * @return {@code true} if no descendant is in progress any more
   */
  public boolean noneInProgressAfterWaiting(Long parentId, Long launchId, String parentPath) {
    return dsl.select(TEST_ITEM_RESULTS.RESULT_ID)
        .from(TEST_ITEM)
        .join(TEST_ITEM_RESULTS).on(TEST_ITEM_RESULTS.RESULT_ID.eq(TEST_ITEM.ITEM_ID))
        .where(TEST_ITEM.LAUNCH_ID.eq(launchId))
        .and(DSL.condition("CAST({0} AS text) ~>=~ {1}", TEST_ITEM.PATH, DSL.val(parentPath + ".")))
        .and(DSL.condition("CAST({0} AS text) ~<~ {1}", TEST_ITEM.PATH, DSL.val(parentPath + "/")))
        .and(TEST_ITEM.ITEM_ID.ne(parentId))
        .and(TEST_ITEM_RESULTS.STATUS.eq(JStatusEnum.IN_PROGRESS))
        .limit(1)
        .forShare().of(TEST_ITEM_RESULTS)
        .fetchOptional()
        .isEmpty();
  }

  /**
   * The same as {@link #noneInProgressAfterWaiting(Long, Long, String)} for all items of a launch.
   *
   * @param launchId id of the launch
   * @return {@code true} if no item of the launch is in progress any more
   */
  public boolean noneInProgressAfterWaiting(Long launchId) {
    return dsl.select(TEST_ITEM_RESULTS.RESULT_ID)
        .from(TEST_ITEM)
        .join(TEST_ITEM_RESULTS).on(TEST_ITEM_RESULTS.RESULT_ID.eq(TEST_ITEM.ITEM_ID))
        .where(TEST_ITEM.LAUNCH_ID.eq(launchId))
        .and(TEST_ITEM_RESULTS.STATUS.eq(JStatusEnum.IN_PROGRESS))
        .limit(1)
        .forShare().of(TEST_ITEM_RESULTS)
        .fetchOptional()
        .isEmpty();
  }

  /**
   * The committed state of the launch and of the parent as an item without children sees them when it is finished.
   *
   * @param launchStatus status of the launch
   * @param parent       state of the parent, {@code null} if the item has none or the parent does not exist
   */
  public record LeafFinishState(StatusEnum launchStatus, @Nullable ItemState parent) {

  }

  /**
   * The committed state of an item without children and of its parent, as the finish of the item sees them under the
   * lock of the launch.
   *
   * @param status     status of the item, {@code null} if the item has no results row
   * @param retryOf    {@link TestItem#getRetryOf()}
   * @param launchId   {@link TestItem#getLaunchId()}
   * @param hasRetries {@link TestItem#isHasRetries()}
   * @param parent     state of the parent, {@code null} if the item has none or the parent does not exist
   */
  public record FinishedLeafState(@Nullable StatusEnum status, @Nullable Long retryOf, @Nullable Long launchId,
                                  boolean hasRetries, @Nullable ItemState parent) {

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
