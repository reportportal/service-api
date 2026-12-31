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

package com.epam.reportportal.base.core.item.impl.status;

import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries.FinishedLeafState;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries.LeafFinishState;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import java.util.Optional;
import javax.annotation.Nullable;
import org.jooq.DSLContext;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.NoTransactionException;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

/**
 * The row locks of an item finish.
 * <p>
 * An item that is counted in no statistics and has no children (a nested step) may be finished without the advisory
 * lock of the launch, so that such finishes do not queue behind each other and behind the counted items. The lock of
 * the launch is then replaced by three rules, which every writer of a terminal status follows:
 * <ol>
 * <li><b>Compare-and-set.</b> A results row leaves {@code IN_PROGRESS} only while its writer holds the row lock and
 * has seen {@code IN_PROGRESS} under it. This class does it for the finish of one item,
 * {@code AbstractFinishHierarchyHandler} for the descendants of a finished parent or launch; the statements that
 * interrupt a launch and finish the retries carry the condition themselves.</li>
 * <li><b>Order.</b> The results row is the first row of an item a transaction locks, and a transaction that finishes
 * an item without the lock of the launch locks rows of this item only and never asks for the lock of the launch while
 * it holds one. Whoever waits for such a transaction is therefore never waited for by it.</li>
 * <li><b>No stale decision.</b> The finish without the lock of the launch does nothing to the parent and the launch,
 * which is right only while the launch is in progress and the parent keeps its status. It checks both after it has
 * the row lock. A transaction under the lock of the launch that decides on "no item is in progress any more" waits
 * for the row locks ({@link ReportingItemQueries#noneInProgressAfterWaiting(Long)}): either it sees the item
 * finished, or the item is locked first and its finish, which starts later, sees what that transaction has seen.
 * </li>
 * </ol>
 * The finish without the lock of the launch is switched on with {@link #ENABLED_PROPERTY} and is off by default; every
 * case it does not cover takes the lock of the launch as before.
 */
@Component
public class ItemFinishLock {

  /**
   * Switches the finish without the lock of the launch on this instance. Off by default.
   * <p>
   * <b>May be switched on only when every instance that writes to the database runs a version with this class.</b> An
   * older version finishes the descendants of a parent or a launch without rule 1: it would write its status over
   * the one such a finish has just committed. Instances that have this class follow the three rules whatever the
   * value is, so among them the property may differ, and it may be switched on and off one instance at a time.
   * <p>
   * The value is read from the environment on every call, not once at start-up.
   */
  public static final String ENABLED_PROPERTY = "rp.reporting.nested-finish-without-launch-lock";

  private static final String SAVEPOINT = "rp_leaf_finish";

  private final ReportingItemQueries reportingItemQueries;
  private final DSLContext dsl;
  private final Environment environment;

  /**
   * @param reportingItemQueries row locks and the state a finish depends on
   * @param dsl                  for the savepoint statements, on the connection of the transaction
   * @param environment          source of {@link #ENABLED_PROPERTY}
   */
  public ItemFinishLock(ReportingItemQueries reportingItemQueries, DSLContext dsl, Environment environment) {
    this.reportingItemQueries = reportingItemQueries;
    this.dsl = dsl;
    this.environment = environment;
  }

  /**
   * Whether the caller may try {@link #lockLeafInProgress}: the feature is on and the caller runs in a transaction
   * that was started for it. A wider transaction may have written other rows already, so it always takes the lock of
   * the launch.
   *
   * @return {@code false} also if there is no transaction
   */
  public boolean isAllowedWithoutLaunchLock() {
    if (!isEnabled()) {
      return false;
    }
    try {
      return TransactionAspectSupport.currentTransactionStatus().isNewTransaction();
    } catch (NoTransactionException e) {
      return false;
    }
  }

  /**
   * The current value of {@link #ENABLED_PROPERTY}, {@code false} if it is not set.
   */
  boolean isEnabled() {
    return Boolean.TRUE.equals(environment.getProperty(ENABLED_PROPERTY, Boolean.class, Boolean.FALSE));
  }

  /**
   * Tries to take what replaces the lock of the launch for the finish of an item without children and statistics:
   * the lock of its results row, with the item still in progress, the launch in progress and a parent the finish
   * changes nothing in.
   * <p>
   * The caller needs the lock of the launch when the attempt fails and must not wait for it with a row locked. So the
   * row is locked after a savepoint and every failed attempt rolls back to it. That includes the item that another
   * transaction has finished meanwhile: a locking read that had to wait for that transaction keeps the lock on the
   * new version of the row although it does not return it.
   * Must be called before the first write of the transaction.
   *
   * @param itemId   id of the item to finish
   * @param parentId id of its parent, {@code null} for a root item
   * @param launchId id of its launch
   * @return {@code true} if the row is locked and the caller may finish the item without the lock of the launch;
   * {@code false} if nothing is locked and the caller has to take the lock of the launch and read the item again
   */
  public boolean lockLeafInProgress(Long itemId, @Nullable Long parentId, Long launchId) {
    dsl.execute("SAVEPOINT " + SAVEPOINT);
    if (reportingItemQueries.lockResultsIfInProgress(itemId)) {
      // A statement of its own, after the lock: it has to see what was committed while the lock was waited for.
      Optional<LeafFinishState> state = reportingItemQueries.findLeafFinishState(parentId, launchId);
      if (state.filter(it -> isUnchangedByLeafFinish(it, parentId)).isPresent()) {
        // The savepoint is left as it is, the transaction end releases it: one statement less.
        return true;
      }
    }
    // Finished by another transaction meanwhile, or the launch or the parent are different. The row may be locked
    // in both cases (see above): the rollback gives it back before the caller asks for the lock of the launch.
    dsl.execute("ROLLBACK TO SAVEPOINT " + SAVEPOINT);
    dsl.execute("RELEASE SAVEPOINT " + SAVEPOINT);
    return false;
  }

  /**
   * Locks the results row of an item that is finished under the lock of the launch, before the first write to its
   * rows. Needed for an item that could also be finished without the lock of the launch (a repeated finish, a
   * request with a retry): both transactions then lock the rows of the item in the same order.
   *
   * @param itemId id of the item to finish
   * @return the status of the item under the lock, {@code null} if it has no results row
   */
  @Nullable
  public StatusEnum lockResults(Long itemId) {
    return reportingItemQueries.lockResults(itemId).orElse(null);
  }

  /**
   * The second look at an item that is finished under the lock of the launch and has no row lock of its own (an item
   * that is counted in the statistics). The item was read before the lock was waited for; this is what the
   * transactions that held the lock meanwhile have committed. The state of the parent comes with it, so the finish
   * needs no statement more than before.
   * <p>
   * Must be called after the lock of the launch is taken and before the finish changes the item.
   *
   * @param itemId   id of the item to finish
   * @param parentId id of its parent, {@code null} for a root item
   * @return the committed state, or empty if there is no such item
   */
  public Optional<FinishedLeafState> committedStateUnderLaunchLock(Long itemId, @Nullable Long parentId) {
    return reportingItemQueries.findStateOfLeafAndParent(itemId, parentId);
  }

  private boolean isUnchangedByLeafFinish(LeafFinishState state, @Nullable Long parentId) {
    if (state.launchStatus() != StatusEnum.IN_PROGRESS) {
      return false;
    }
    if (parentId == null) {
      return true;
    }
    return state.parent() != null && ChangeStatusHandlerImpl.isNothingToChange(state.parent());
  }
}
