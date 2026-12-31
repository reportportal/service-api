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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries.ItemState;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries.LeafFinishState;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import java.util.Optional;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.mock.env.MockEnvironment;

/**
 * Order of the statements of {@link ItemFinishLock} and the cases in which it refuses.
 */
class ItemFinishLockTest {

  private static final long ITEM_ID = 3L;
  private static final long PARENT_ID = 2L;
  private static final long LAUNCH_ID = 1L;

  private final ReportingItemQueries queries = mock(ReportingItemQueries.class);
  private final DSLContext dsl = mock(DSLContext.class);
  private final MockEnvironment environment = new MockEnvironment();
  private final ItemFinishLock lock = new ItemFinishLock(queries, dsl, environment);

  @Test
  void rowIsLockedAfterTheSavepointAndTheStateIsReadAfterTheLock() {
    when(queries.lockResultsIfInProgress(ITEM_ID)).thenReturn(true);
    when(queries.findLeafFinishState(PARENT_ID, LAUNCH_ID)).thenReturn(
        state(StatusEnum.IN_PROGRESS, new ItemState(false, StatusEnum.IN_PROGRESS, false)));

    assertTrue(lock.lockLeafInProgress(ITEM_ID, PARENT_ID, LAUNCH_ID));

    InOrder order = inOrder(dsl, queries);
    order.verify(dsl).execute("SAVEPOINT rp_leaf_finish");
    order.verify(queries).lockResultsIfInProgress(ITEM_ID);
    order.verify(queries).findLeafFinishState(PARENT_ID, LAUNCH_ID);
    verifyNoMoreInteractions(dsl, queries);
  }

  @Test
  void itemFinishedByAnotherTransactionIsRefusedAndTheRowIsGivenBack() {
    when(queries.lockResultsIfInProgress(ITEM_ID)).thenReturn(false);

    assertFalse(lock.lockLeafInProgress(ITEM_ID, PARENT_ID, LAUNCH_ID));

    // the query may have locked the row it did not return: rolled back, not just released
    InOrder order = inOrder(dsl, queries);
    order.verify(dsl).execute("SAVEPOINT rp_leaf_finish");
    order.verify(queries).lockResultsIfInProgress(ITEM_ID);
    order.verify(dsl).execute("ROLLBACK TO SAVEPOINT rp_leaf_finish");
    order.verify(dsl).execute("RELEASE SAVEPOINT rp_leaf_finish");
    verifyNoMoreInteractions(dsl, queries);
  }

  @Test
  void rowLockIsGivenBackWhenTheParentOrTheLaunchHaveChanged() {
    when(queries.lockResultsIfInProgress(ITEM_ID)).thenReturn(true);

    // a parent whose status is recalculated when a child is finished
    assertRefusedWithRollback(state(StatusEnum.IN_PROGRESS, new ItemState(false, StatusEnum.INTERRUPTED, false)));
    // a parent with children that still has an issue to delete
    assertRefusedWithRollback(state(StatusEnum.IN_PROGRESS, new ItemState(true, StatusEnum.FAILED, true)));
    // the parent has been deleted
    assertRefusedWithRollback(state(StatusEnum.IN_PROGRESS, null));
    // a launch that is not in progress is recalculated
    assertRefusedWithRollback(state(StatusEnum.STOPPED, new ItemState(false, StatusEnum.IN_PROGRESS, false)));
    // the launch has been deleted
    assertRefusedWithRollback(Optional.empty());
  }

  @Test
  void finishedParentThatKeepsItsStatusIsAccepted() {
    when(queries.lockResultsIfInProgress(ITEM_ID)).thenReturn(true);
    when(queries.findLeafFinishState(PARENT_ID, LAUNCH_ID)).thenReturn(
        state(StatusEnum.IN_PROGRESS, new ItemState(false, StatusEnum.FAILED, true)));
    when(queries.findLeafFinishState(null, LAUNCH_ID)).thenReturn(state(StatusEnum.IN_PROGRESS, null));

    assertTrue(lock.lockLeafInProgress(ITEM_ID, PARENT_ID, LAUNCH_ID));
    assertTrue(lock.lockLeafInProgress(ITEM_ID, null, LAUNCH_ID));
  }

  @Test
  void switchedOffByDefaultAndReadOnEveryCall() {
    assertFalse(lock.isEnabled(), "default");
    environment.setProperty(ItemFinishLock.ENABLED_PROPERTY, "true");
    assertTrue(lock.isEnabled(), "switched on");
    // this test runs without a transaction: never allowed, whatever the property says
    assertFalse(lock.isAllowedWithoutLaunchLock(), "no transaction");
    environment.setProperty(ItemFinishLock.ENABLED_PROPERTY, "false");
    assertFalse(lock.isEnabled(), "switched off");
    verifyNoInteractions(dsl, queries);
  }

  private void assertRefusedWithRollback(Optional<LeafFinishState> state) {
    when(queries.findLeafFinishState(PARENT_ID, LAUNCH_ID)).thenReturn(state);
    clearInvocations(dsl);

    assertFalse(lock.lockLeafInProgress(ITEM_ID, PARENT_ID, LAUNCH_ID));

    InOrder order = inOrder(dsl);
    order.verify(dsl).execute("SAVEPOINT rp_leaf_finish");
    order.verify(dsl).execute("ROLLBACK TO SAVEPOINT rp_leaf_finish");
    order.verify(dsl).execute("RELEASE SAVEPOINT rp_leaf_finish");
    verifyNoMoreInteractions(dsl);
  }

  private static Optional<LeafFinishState> state(StatusEnum launchStatus, ItemState parent) {
    return Optional.of(new LeafFinishState(launchStatus, parent));
  }
}
