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

package com.epam.reportportal.base.core.statistics;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.statistics.repository.StatisticsRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.StatisticsFieldRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemIssueGroup;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemTypeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItemResults;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueEntity;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueGroup;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.statistics.StatisticsField;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class TestItemStatisticsServiceImplTest {

  private static final Map<String, Long> FIELD_IDS = Map.of(
      "statistics$executions$total", 1L,
      "statistics$executions$passed", 2L,
      "statistics$defects$product_bug$total", 8L,
      "statistics$defects$product_bug$pb001", 9L,
      "statistics$defects$product_bug$pb_custom", 42L);

  private final StatisticsRepository statisticsRepository = mock(StatisticsRepository.class);
  private final StatisticsFieldRepository statisticsFieldRepository = mock(
      StatisticsFieldRepository.class);
  private final TestItemStatisticsServiceImpl service = new TestItemStatisticsServiceImpl(
      statisticsRepository, statisticsFieldRepository);

  @BeforeEach
  void setUp() {
    when(statisticsRepository.hasStatistics(any())).thenReturn(false);
    when(statisticsRepository.canHaveExecutionStats(any())).thenReturn(true);
    when(statisticsRepository.canHaveIssueStats(any())).thenReturn(true);
    when(statisticsFieldRepository.findByName(anyString())).thenAnswer(invocation -> {
      String name = invocation.getArgument(0);
      return Optional.ofNullable(FIELD_IDS.get(name)).map(id -> field(name, id));
    });
  }

  @AfterEach
  void tearDown() {
    TransactionSynchronizationManager.setActualTransactionActive(false);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  void lockIsRequestedOncePerTransactionAndLaunch() {
    beginTransaction();
    service.acquireAdvisoryLock(10L);
    service.acquireAdvisoryLock(10L);
    service.acquireAdvisoryLock(11L);
    service.acquireAdvisoryLock(10L);

    verify(statisticsRepository, times(1)).performAdvisoryLock(10L);
    verify(statisticsRepository, times(1)).performAdvisoryLock(11L);
  }

  @Test
  void severalLaunchesAreLockedOnceInAscendingOrder() {
    service.acquireAdvisoryLocks(List.of(30L, 10L, 20L, 10L, 30L));

    InOrder order = inOrder(statisticsRepository);
    order.verify(statisticsRepository).performAdvisoryLock(10L);
    order.verify(statisticsRepository).performAdvisoryLock(20L);
    order.verify(statisticsRepository).performAdvisoryLock(30L);
    verifyNoMoreInteractions(statisticsRepository);
  }

  @Test
  void lockIsRequestedAgainByTheNextTransaction() {
    beginTransaction();
    service.acquireAdvisoryLock(10L);
    TransactionSynchronizationManager.clearSynchronization();

    beginTransaction();
    service.acquireAdvisoryLock(10L);

    verify(statisticsRepository, times(2)).performAdvisoryLock(10L);
  }

  @Test
  void lockIsRequestedAgainByAnInnerTransactionAndNotAfterResume() {
    beginTransaction();
    service.acquireAdvisoryLock(10L);
    // what the transaction manager does to suspend the outer transaction and to start an inner one
    List<TransactionSynchronization> suspended = TransactionSynchronizationManager.getSynchronizations();
    TransactionSynchronizationManager.clearSynchronization();
    TransactionSynchronizationManager.initSynchronization();
    service.acquireAdvisoryLock(10L);
    service.acquireAdvisoryLock(12L);
    verify(statisticsRepository, times(2)).performAdvisoryLock(10L);

    // the inner transaction ends, the outer one is resumed
    TransactionSynchronizationManager.clearSynchronization();
    TransactionSynchronizationManager.initSynchronization();
    suspended.forEach(TransactionSynchronizationManager::registerSynchronization);
    service.acquireAdvisoryLock(10L);
    service.acquireAdvisoryLock(12L);

    verify(statisticsRepository, times(2)).performAdvisoryLock(10L);
    verify(statisticsRepository, times(2)).performAdvisoryLock(12L);
  }

  @Test
  void failedLockRequestIsNotRemembered() {
    beginTransaction();
    doThrow(new IllegalStateException("canceled")).doNothing().when(statisticsRepository)
        .performAdvisoryLock(10L);

    assertThrows(IllegalStateException.class, () -> service.acquireAdvisoryLock(10L));
    service.acquireAdvisoryLock(10L);

    verify(statisticsRepository, times(2)).performAdvisoryLock(10L);
  }

  @Test
  void lockIsAlwaysRequestedWithoutTransaction() {
    service.acquireAdvisoryLock(10L);
    service.acquireAdvisoryLock(10L);
    // synchronization without a real transaction: the connection is in auto-commit mode, the lock is not kept
    TransactionSynchronizationManager.initSynchronization();
    service.acquireAdvisoryLock(10L);
    service.acquireAdvisoryLock(10L);

    verify(statisticsRepository, times(4)).performAdvisoryLock(10L);
  }

  @Test
  void itemWithoutStatsIsFlushedAndNotChecked() {
    TestItem nestedStep = item(1L, null);
    nestedStep.setHasStats(false);

    service.addStatistics(nestedStep);

    verify(statisticsRepository).flush();
    verifyNoMoreInteractions(statisticsRepository);
    verifyNoInteractions(statisticsFieldRepository);
  }

  @Test
  void predefinedFieldsAreLookedUpOnlyOnce() {
    service.addStatistics(item(1L, null));
    service.addStatistics(item(2L, null));
    service.addStatistics(item(3L, null));

    verify(statisticsFieldRepository, times(1)).findByName("statistics$executions$total");
    verify(statisticsFieldRepository, times(1)).findByName("statistics$executions$passed");
    ArgumentCaptor<Long[]> fieldIds = ArgumentCaptor.forClass(Long[].class);
    verify(statisticsRepository, times(3)).incrementIfEligible(any(), eq(10L), any(),
        fieldIds.capture(), eq(new Long[0]));
    fieldIds.getAllValues().forEach(ids -> assertArrayEquals(new Long[]{2L, 1L}, ids));
  }

  @Test
  void countersAreWrittenByOneStatementAfterTheLock() {
    service.addStatistics(item(7L, issueType("pb001")));

    InOrder inOrder = inOrder(statisticsRepository);
    inOrder.verify(statisticsRepository).performAdvisoryLock(10L);
    inOrder.verify(statisticsRepository).incrementIfEligible(7L, 10L, new Long[]{100L, 7L},
        new Long[]{2L, 1L}, new Long[]{9L, 8L});
    inOrder.verify(statisticsRepository).flush();
    verifyNoMoreInteractions(statisticsRepository);
  }

  @Test
  void executionFieldsAreNotPassedForItemThatIsNotStep() {
    TestItem beforeMethod = item(7L, issueType("pb001"));
    beforeMethod.setType(TestItemTypeEnum.BEFORE_METHOD);

    service.addStatistics(beforeMethod);

    verify(statisticsRepository).incrementIfEligible(7L, 10L, new Long[]{100L, 7L}, new Long[0],
        new Long[]{9L, 8L});
    verify(statisticsFieldRepository, never()).findByName("statistics$executions$total");
  }

  @Test
  void missingFieldIsCreatedForItemThatIsCounted() {
    when(statisticsFieldRepository.save(any())).thenAnswer(invocation -> {
      StatisticsField created = invocation.getArgument(0);
      created.setId(77L);
      return created;
    });

    service.addStatistics(item(7L, issueType("pb_new")));

    InOrder inOrder = inOrder(statisticsRepository, statisticsFieldRepository);
    inOrder.verify(statisticsRepository).performAdvisoryLock(10L);
    inOrder.verify(statisticsRepository).hasStatistics(7L);
    inOrder.verify(statisticsRepository).canHaveIssueStats(7L);
    inOrder.verify(statisticsFieldRepository).save(any());
    inOrder.verify(statisticsRepository).incrementIfEligible(7L, 10L, new Long[]{100L, 7L},
        new Long[]{2L, 1L}, new Long[]{77L, 8L});
  }

  @Test
  void missingFieldIsNotCreatedForItemThatAlreadyHasStatistics() {
    when(statisticsRepository.hasStatistics(7L)).thenReturn(true);

    service.addStatistics(item(7L, issueType("pb_new")));

    verify(statisticsFieldRepository, never()).save(any());
    verify(statisticsRepository, never()).incrementIfEligible(any(), any(), any(), any(), any());
    verify(statisticsRepository).flush();
  }

  @Test
  void missingFieldIsNotCreatedForItemThatCannotHaveStatistics() {
    when(statisticsRepository.canHaveIssueStats(7L)).thenReturn(false);

    service.addStatistics(item(7L, issueType("pb_new")));

    verify(statisticsFieldRepository, never()).save(any());
    verify(statisticsRepository, never()).incrementIfEligible(any(), any(), any(), any(), any());
    verify(statisticsRepository).flush();
  }

  @Test
  void customSubTypeFieldIsNotCached() {
    service.addStatistics(item(1L, issueType("pb_custom")));
    service.addStatistics(item(2L, issueType("pb_custom")));

    verify(statisticsFieldRepository, times(2)).findByName(
        "statistics$defects$product_bug$pb_custom");
    verify(statisticsFieldRepository, times(1)).findByName("statistics$defects$product_bug$total");
  }

  @Test
  void fieldIsCachedOnlyAfterCommit() {
    TransactionSynchronizationManager.initSynchronization();
    service.addStatistics(item(1L, null));
    service.addStatistics(item(2L, null));
    // rolled back: the synchronizations are discarded without afterCommit
    TransactionSynchronizationManager.clearSynchronization();

    TransactionSynchronizationManager.initSynchronization();
    service.addStatistics(item(3L, null));
    verify(statisticsFieldRepository, times(2)).findByName("statistics$executions$total");
    TransactionSynchronizationManager.getSynchronizations()
        .forEach(TransactionSynchronization::afterCommit);
    TransactionSynchronizationManager.clearSynchronization();

    service.addStatistics(item(4L, null));
    verify(statisticsFieldRepository, times(2)).findByName("statistics$executions$total");
  }

  @Test
  void coldCacheRegistersOneSynchronizationPerTransaction() {
    TransactionSynchronizationManager.initSynchronization();
    service.addStatistics(item(1L, issueType("pb001")));
    service.addStatistics(item(2L, issueType("pb001")));
    service.addStatistics(item(3L, issueType("pb001")));

    assertEquals(1, TransactionSynchronizationManager.getSynchronizations().size());
    verify(statisticsFieldRepository, times(1)).findByName("statistics$executions$total");
    verify(statisticsFieldRepository, times(1)).findByName("statistics$executions$passed");
    verify(statisticsFieldRepository, times(1)).findByName("statistics$defects$product_bug$total");
    verify(statisticsFieldRepository, times(1)).findByName("statistics$defects$product_bug$pb001");
  }

  private static void beginTransaction() {
    TransactionSynchronizationManager.initSynchronization();
    TransactionSynchronizationManager.setActualTransactionActive(true);
  }

  private static StatisticsField field(String name, Long id) {
    StatisticsField field = new StatisticsField(name);
    field.setId(id);
    return field;
  }

  private static IssueType issueType(String locator) {
    IssueGroup group = new IssueGroup();
    group.setTestItemIssueGroup(TestItemIssueGroup.PRODUCT_BUG);
    IssueType issueType = new IssueType();
    issueType.setLocator(locator);
    issueType.setIssueGroup(group);
    return issueType;
  }

  private static TestItem item(Long id, IssueType issueType) {
    TestItem item = new TestItem();
    item.setItemId(id);
    item.setLaunchId(10L);
    item.setPath("100." + id);
    item.setHasStats(true);
    item.setType(TestItemTypeEnum.STEP);
    TestItemResults results = new TestItemResults();
    results.setStatus(StatusEnum.PASSED);
    if (issueType != null) {
      IssueEntity issue = new IssueEntity();
      issue.setIssueType(issueType);
      results.setIssue(issue);
    }
    item.setItemResults(results);
    return item;
  }
}
