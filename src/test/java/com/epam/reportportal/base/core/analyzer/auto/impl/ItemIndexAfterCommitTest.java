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

package com.epam.reportportal.base.core.analyzer.auto.impl;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.analyzer.auto.LogIndexer;
import com.epam.reportportal.base.core.project.config.ProjectConfigProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class ItemIndexAfterCommitTest {

  private static final long PROJECT = 1L;
  private static final long LAUNCH = 2L;

  private final LogIndexer logIndexer = mock(LogIndexer.class);
  private final ProjectConfigProvider projectConfigProvider = mock(ProjectConfigProvider.class);
  private final List<Runnable> handedOver = new ArrayList<>();
  private final ItemIndexAfterCommit itemIndex = new ItemIndexAfterCommit(logIndexer, projectConfigProvider,
      handedOver::add);

  @AfterEach
  void clear() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  void withoutTransactionRemovesThenIndexesAtOnce() {
    when(projectConfigProvider.provide(PROJECT)).thenReturn(Map.of());

    itemIndex.reindex(PROJECT, LAUNCH, List.of(5L, 3L));

    InOrder order = inOrder(logIndexer);
    order.verify(logIndexer).indexItemsRemoveAsync(PROJECT, List.of(5L, 3L));
    order.verify(logIndexer).indexItemsLogs(eq(PROJECT), eq(LAUNCH), eq(List.of(5L, 3L)), any());
    verifyNoMoreInteractions(logIndexer);
    assertEquals(0, handedOver.size());
  }

  @Test
  void inTransactionNothingIsSentBeforeTheCommitAndOneTaskIsHandedOverAfterIt() {
    when(projectConfigProvider.provide(PROJECT)).thenReturn(Map.of());
    TransactionSynchronizationManager.initSynchronization();

    itemIndex.reindex(PROJECT, LAUNCH, List.of(3L));
    verifyNoInteractions(logIndexer, projectConfigProvider);
    assertEquals(0, handedOver.size());

    commit();
    verifyNoInteractions(logIndexer, projectConfigProvider);
    assertEquals(1, handedOver.size());

    handedOver.get(0).run();
    InOrder order = inOrder(logIndexer);
    order.verify(logIndexer).indexItemsRemoveAsync(PROJECT, List.of(3L));
    order.verify(logIndexer).indexItemsLogs(eq(PROJECT), eq(LAUNCH), eq(List.of(3L)), any());
  }

  @Test
  void nothingIsSentAfterRollback() {
    TransactionSynchronizationManager.initSynchronization();

    itemIndex.reindex(PROJECT, LAUNCH, List.of(3L));
    TransactionSynchronizationManager.getSynchronizations()
        .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

    assertEquals(0, handedOver.size());
    verifyNoInteractions(logIndexer);
  }

  @Test
  void idsAreTakenWhenTheCallIsMade() {
    TransactionSynchronizationManager.initSynchronization();
    List<Long> ids = new ArrayList<>(List.of(5L, 3L));

    itemIndex.reindex(PROJECT, LAUNCH, ids);
    ids.clear();
    commit();
    handedOver.get(0).run();

    verify(logIndexer).indexItemsRemoveAsync(PROJECT, List.of(5L, 3L));
    verify(logIndexer).indexItemsLogs(eq(PROJECT), eq(LAUNCH), eq(List.of(5L, 3L)), any());
  }

  @Test
  void failingAnalyzerIsLoggedAndNothingIsIndexedAfterAFailedRemoval() {
    doThrow(new IllegalStateException("analyzer exchanges not available")).when(logIndexer)
        .indexItemsRemoveAsync(anyLong(), anyCollection());

    assertDoesNotThrow(() -> itemIndex.reindex(PROJECT, LAUNCH, List.of(3L)));

    verify(logIndexer, never()).indexItemsLogs(any(), any(), any(), any());
  }

  @Test
  void failingAnalyzerDoesNotFailTheCommitNorTheExecutorThread() {
    doThrow(new IllegalStateException("analyzer exchanges not available")).when(logIndexer)
        .indexItemsRemoveAsync(anyLong(), anyCollection());
    TransactionSynchronizationManager.initSynchronization();

    itemIndex.reindex(PROJECT, LAUNCH, List.of(3L));

    assertDoesNotThrow(ItemIndexAfterCommitTest::commit);
    assertDoesNotThrow(() -> handedOver.get(0).run());
  }

  @Test
  void executorThatRejectsTheTaskDoesNotFailTheCommit() {
    ItemIndexAfterCommit rejecting = new ItemIndexAfterCommit(logIndexer, projectConfigProvider, task -> {
      throw new IllegalStateException("executor is shut down");
    });
    TransactionSynchronizationManager.initSynchronization();

    rejecting.reindex(PROJECT, LAUNCH, List.of(3L));

    assertDoesNotThrow(ItemIndexAfterCommitTest::commit);
    verifyNoInteractions(logIndexer);
  }

  private static void commit() {
    TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
  }
}
