/*
 * Copyright 2019 EPAM Systems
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

package com.epam.reportportal.base.core.item.impl;

import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static com.epam.reportportal.base.infrastructure.persistence.util.MembershipUtils.rpUserToMembership;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.events.domain.item.IssueResolvedEvent;
import com.epam.reportportal.base.core.item.attribute.TestItemAttributeHandlerService;
import com.epam.reportportal.base.core.item.impl.status.ChangeStatusHandler;
import com.epam.reportportal.base.core.item.impl.status.ItemFinishLock;
import com.epam.reportportal.base.core.item.impl.status.StatusChangingStrategy;
import com.epam.reportportal.base.core.item.repository.TestItemPathContext;
import com.epam.reportportal.base.core.statistics.TestItemStatisticsService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.IssueEntityRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRef;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRefRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemTypeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItemResults;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueEntity;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueGroup;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.FinishTestItemRQ;
import com.epam.reportportal.base.reporting.Issue;
import com.epam.reportportal.base.reporting.OperationCompletionRS;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@ExtendWith(MockitoExtension.class)
class FinishTestItemHandlerImplTest {

  @Mock
  private TestItemRepository testItemRepository;

  @Mock
  private LaunchRepository launchRepository;

  @Mock
  private LaunchRefRepository launchRefRepository;

  @Mock
  private IssueTypeHandler issueTypeHandler;

  @Mock
  private Map<StatusEnum, StatusChangingStrategy> statusChangingStrategyMapping;

  @Mock
  private StatusChangingStrategy statusChangingStrategy;

  @Mock
  private ChangeStatusHandler changeStatusHandler;

  @Mock
  private IssueEntityRepository issueEntityRepository;

  @Mock
  private ApplicationEventPublisher eventPublisher;

  @Mock
  private TestItemAttributeHandlerService testItemAttributeHandlerService;

  @Mock
  private TestItemStatisticsService statisticsService;

  @Mock
  private ItemFinishLock itemFinishLock;

  @InjectMocks
  private FinishTestItemHandlerImpl handler;

  @Test
  void finishNotExistedTestItem() {
    final ReportPortalUser rpUser = getRpUser("test", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.VIEWER, 1L);
    when(testItemRepository.findByUuid("1")).thenReturn(Optional.empty());
    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "1",
            new FinishTestItemRQ()
        )
    );
    assertEquals("Test Item '1' not found. Did you use correct Test Item ID?",
        exception.getMessage()
    );
  }

  @Test
  void finishTestItemUnderNotExistedLaunch() {
    final ReportPortalUser rpUser = getRpUser("test", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.VIEWER, 1L);
    TestItem item = new TestItem();
    TestItemResults results = new TestItemResults();
    results.setStatus(StatusEnum.IN_PROGRESS);
    item.setItemResults(results);
    item.setItemId(1L);
    when(testItemRepository.findByUuid("1")).thenReturn(Optional.of(item));

    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "1",
            new FinishTestItemRQ()
        )
    );
    assertEquals("Launch '' not found. Did you use correct Launch ID?", exception.getMessage());
  }

  @Test
  void finishTestItemByNotLaunchOwner() {
    final ReportPortalUser rpUser = getRpUser("not owner", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.VIEWER, 1L);
    TestItem item = new TestItem();
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setProjectId(1L);
    User user = new User();
    user.setId(2L);
    user.setLogin("owner");
    launch.setUserId(user.getId());
    item.setItemId(1L);
    item.setLaunchId(launch.getId());
    item.setHasChildren(false);
    when(testItemRepository.findByUuid("1")).thenReturn(Optional.of(item));
    TestItemResults results = new TestItemResults();
    results.setStatus(StatusEnum.IN_PROGRESS);
    item.setItemResults(results);
    item.setItemId(1L);
    when(launchRefRepository.findRefById(any())).thenReturn(Optional.of(ref(launch)));

    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "1",
            new FinishTestItemRQ()
        )
    );
    assertEquals("Finish test item is not allowed. You are not a launch owner.",
        exception.getMessage()
    );
    verify(statisticsService, never()).acquireAdvisoryLock(any());
  }

  @Test
  void issueTypeIsResolvedBeforeTheLockAndTheIssueIsSavedAfterIt() {
    final ReportPortalUser rpUser = getRpUser("test", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.EDITOR, 1L);
    TestItem item = inProgressStep();
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setUserId(1L);
    launch.setProjectId(1L);
    launch.setStatus(StatusEnum.IN_PROGRESS);
    when(launchRefRepository.findRefById(1L)).thenReturn(Optional.of(ref(launch)));
    when(testItemRepository.findByUuid("1")).thenReturn(Optional.of(item));
    IssueType toInvestigate = new IssueType();
    toInvestigate.setLocator("ti001");
    when(issueTypeHandler.defineIssueType(1L, "ti001")).thenReturn(toInvestigate);

    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setStatus("FAILED");
    rq.setEndTime(Instant.now());
    handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "1", rq);

    InOrder order = inOrder(issueTypeHandler, statisticsService, issueEntityRepository, changeStatusHandler);
    order.verify(issueTypeHandler).defineIssueType(1L, "ti001");
    order.verify(statisticsService).acquireAdvisoryLock(1L);
    order.verify(issueEntityRepository).save(any(IssueEntity.class));
    order.verify(changeStatusHandler).changeParentStatusOfFinishedLeaf(any(), any(), any());
    order.verify(statisticsService).addStatistics(item);
    assertEquals(StatusEnum.FAILED, item.getItemResults().getStatus());
    assertEquals(toInvestigate, item.getItemResults().getIssue().getIssueType());
  }

  @Test
  void unknownIssueTypeFailsBeforeTheLock() {
    final ReportPortalUser rpUser = getRpUser("test", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.EDITOR, 1L);
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setUserId(1L);
    launch.setProjectId(1L);
    when(launchRefRepository.findRefById(1L)).thenReturn(Optional.of(ref(launch)));
    when(testItemRepository.findByUuid("1")).thenReturn(Optional.of(inProgressStep()));
    when(issueTypeHandler.defineIssueType(1L, "unknown")).thenThrow(
        new ReportPortalException(ErrorType.FAILED_TEST_ITEM_ISSUE_TYPE_DEFINITION, "unknown"));

    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setStatus("FAILED");
    rq.setEndTime(Instant.now());
    Issue issue = new Issue();
    issue.setIssueType("unknown");
    rq.setIssue(issue);

    assertThrows(ReportPortalException.class,
        () -> handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "1", rq));
    verify(statisticsService, never()).acquireAdvisoryLock(any());
  }

  @Test
  void notIssueAndPassedItemsGetNoIssue() {
    final ReportPortalUser rpUser = getRpUser("test", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.EDITOR, 1L);
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setUserId(1L);
    launch.setProjectId(1L);
    launch.setStatus(StatusEnum.IN_PROGRESS);
    when(launchRefRepository.findRefById(1L)).thenReturn(Optional.of(ref(launch)));
    TestItem failedNotIssue = inProgressStep();
    TestItem passed = inProgressStep();
    when(testItemRepository.findByUuid("1")).thenReturn(Optional.of(failedNotIssue));
    when(testItemRepository.findByUuid("2")).thenReturn(Optional.of(passed));

    FinishTestItemRQ notIssueRq = new FinishTestItemRQ();
    notIssueRq.setStatus("FAILED");
    notIssueRq.setEndTime(Instant.now());
    Issue issue = new Issue();
    issue.setIssueType("NOT_ISSUE");
    notIssueRq.setIssue(issue);
    handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "1", notIssueRq);

    FinishTestItemRQ passedRq = new FinishTestItemRQ();
    passedRq.setStatus("PASSED");
    passedRq.setEndTime(Instant.now());
    handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "2", passedRq);

    verifyNoInteractions(issueTypeHandler);
    verify(issueEntityRepository, never()).save(any());
    assertNull(failedNotIssue.getItemResults().getIssue());
    assertNull(passed.getItemResults().getIssue());
  }

  @Test
  void launchInProgressIsNotLoadedAndItsStatusIsNotRecalculated() {
    final ReportPortalUser rpUser = getRpUser("test", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.EDITOR, 1L);
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setUserId(1L);
    launch.setProjectId(1L);
    launch.setStatus(StatusEnum.IN_PROGRESS);
    when(launchRefRepository.findRefById(1L)).thenReturn(Optional.of(ref(launch)));
    when(testItemRepository.findByUuid("1")).thenReturn(Optional.of(inProgressStep()));

    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setStatus("PASSED");
    rq.setEndTime(Instant.now());
    handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "1", rq);

    verifyNoInteractions(launchRepository);
    verify(changeStatusHandler, never()).changeLaunchStatus(any());
    verify(statisticsService).acquireAdvisoryLock(1L);
  }

  @Test
  void launchThatIsNotInProgressIsLoadedBeforeTheLockAndItsStatusIsRecalculated() {
    final ReportPortalUser rpUser = getRpUser("test", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.EDITOR, 1L);
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setUserId(1L);
    launch.setProjectId(1L);
    launch.setStatus(StatusEnum.INTERRUPTED);
    when(launchRefRepository.findRefById(1L)).thenReturn(Optional.of(ref(launch)));
    when(launchRepository.findById(1L)).thenReturn(Optional.of(launch));
    when(testItemRepository.findByUuid("1")).thenReturn(Optional.of(inProgressStep()));

    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setStatus("PASSED");
    rq.setEndTime(Instant.now());
    handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "1", rq);

    InOrder order = inOrder(launchRepository, statisticsService, changeStatusHandler);
    order.verify(launchRepository).findById(1L);
    order.verify(statisticsService).acquireAdvisoryLock(1L);
    order.verify(changeStatusHandler).changeLaunchStatus(launch);
  }

  @Test
  void pendingChangesAreFlushedBeforeTheLaunchIsRead() {
    final ReportPortalUser rpUser = getRpUser("test", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.EDITOR, 1L);
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setUserId(1L);
    launch.setProjectId(1L);
    launch.setStatus(StatusEnum.IN_PROGRESS);
    when(launchRefRepository.findRefById(1L)).thenReturn(Optional.of(ref(launch)));
    when(testItemRepository.findByUuid("1")).thenReturn(Optional.of(inProgressStep()));

    FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setStatus("PASSED");
    rq.setEndTime(Instant.now());
    handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "1", rq);

    InOrder order = inOrder(testItemRepository, launchRefRepository);
    order.verify(testItemRepository).flush();
    order.verify(launchRefRepository).findRefById(1L);
  }

  private static LaunchRef ref(Launch launch) {
    return new LaunchRef(launch.getId(), launch.getUuid(), launch.getProjectId(), launch.getUserId(),
        launch.getStatus(), launch.isRerun(), launch.getName(), launch.getStartTime());
  }

  private static TestItem inProgressStep() {
    TestItem item = new TestItem();
    item.setItemId(1L);
    item.setLaunchId(1L);
    item.setPath("1");
    item.setStartTime(Instant.now().minusSeconds(5L));
    item.setType(TestItemTypeEnum.STEP);
    item.setHasStats(true);
    item.setHasChildren(false);
    TestItemResults results = new TestItemResults();
    results.setStatus(StatusEnum.IN_PROGRESS);
    item.setItemResults(results);
    return item;
  }

  @Test
  void finishStepItemWithoutProvidedStatus() {
    final ReportPortalUser rpUser = getRpUser("test", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.VIEWER, 1L);
    TestItem item = new TestItem();
    item.setItemId(1L);
    item.setStartTime(Instant.now());
    item.setType(TestItemTypeEnum.SUITE);
    TestItemResults results = new TestItemResults();
    results.setStatus(StatusEnum.IN_PROGRESS);
    item.setItemResults(results);
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setUserId(1L);
    launch.setProjectId(1L);
    item.setLaunchId(launch.getId());
    item.setHasChildren(false);
    when(testItemRepository.findByUuid("1")).thenReturn(Optional.of(item));
    when(launchRefRepository.findRefById(any())).thenReturn(Optional.of(ref(launch)));
    when(launchRepository.findById(any())).thenReturn(Optional.of(launch));
    doNothing().when(changeStatusHandler).changeLaunchStatus(any());
    doNothing().when(changeStatusHandler).changeParentStatus(any(), any(), any());

    final FinishTestItemRQ rq = new FinishTestItemRQ();
    rq.setEndTime(Instant.now());
    handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "1",
        rq);
  }

  @Test
  void updateFinishedItemTest() {
    final ReportPortalUser rpUser = getRpUser("test", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.VIEWER, 1L);
    TestItem item = new TestItem();
    item.setItemId(1L);
    item.setLaunchId(1L);
    TestItemResults results = new TestItemResults();
    results.setStatus(StatusEnum.PASSED);
    item.setItemResults(results);
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setUserId(1L);
    launch.setProjectId(1L);
    item.setStartTime(Instant.now().minusSeconds(5L));
    item.setLaunchId(launch.getId());
    item.setType(TestItemTypeEnum.STEP);
    item.setHasStats(true);
    item.setHasChildren(false);
    when(launchRefRepository.findRefById(1L)).thenReturn(Optional.of(ref(launch)));
    when(launchRepository.findById(1L)).thenReturn(Optional.of(launch));
    when(testItemRepository.findByUuid("1")).thenReturn(Optional.of(item));

    IssueType issueType = new IssueType();
    issueType.setLocator("123");
    issueType.setIssueGroup(new IssueGroup());
    issueType.setLongName("123123");
    issueType.setHexColor("#1232asd");
    issueType.setShortName("short");

    when(issueTypeHandler.defineIssueType(any(), any())).thenReturn(issueType);
    when(statusChangingStrategyMapping.get(any(StatusEnum.class))).thenReturn(
        statusChangingStrategy);

    FinishTestItemRQ finishExecutionRQ = new FinishTestItemRQ();
    finishExecutionRQ.setStatus("FAILED");
    finishExecutionRQ.setEndTime(Instant.now());

    OperationCompletionRS operationCompletionRS =
        handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "1",
            finishExecutionRQ
        );

    assertEquals("TestItem with ID = '1' successfully finished.",
        operationCompletionRS.getResultMessage());
    verify(statusChangingStrategy, times(1)).changeStatus(any(), any(), any(), eq(false));
    verify(issueEntityRepository, times(1)).save(any());
    verify(eventPublisher, times(1)).publishEvent(any(IssueResolvedEvent.class));
    verify(statisticsService, times(1)).addStatistics(any(TestItem.class));
  }

  @Test
  void refinishWithExplicitIssueRecomputesStatisticsForFinalIssue() {
    final ReportPortalUser rpUser = getRpUser("test", UserRole.USER, OrganizationRole.MEMBER,
        ProjectRole.EDITOR, 1L);
    TestItem item = new TestItem();
    item.setItemId(1L);
    item.setPath("1");
    TestItemResults results = new TestItemResults();
    results.setStatus(StatusEnum.INTERRUPTED);
    item.setItemResults(results);
    Launch launch = new Launch();
    launch.setId(1L);
    launch.setUserId(1L);
    launch.setProjectId(1L);
    item.setStartTime(Instant.now().minusSeconds(5L));
    item.setLaunchId(launch.getId());
    item.setType(TestItemTypeEnum.STEP);
    item.setHasStats(true);
    item.setHasChildren(false);
    when(launchRefRepository.findRefById(1L)).thenReturn(Optional.of(ref(launch)));
    when(launchRepository.findById(1L)).thenReturn(Optional.of(launch));
    when(testItemRepository.findByUuid("1")).thenReturn(Optional.of(item));

    IssueType productBug = new IssueType();
    productBug.setLocator("pb001");
    productBug.setIssueGroup(new IssueGroup());
    when(issueTypeHandler.defineIssueType(any(), eq("pb001"))).thenReturn(productBug);
    when(statusChangingStrategyMapping.get(StatusEnum.FAILED)).thenReturn(statusChangingStrategy);

    AtomicReference<IssueEntity> issueSeenByAddStatistics = new AtomicReference<>();
    doAnswer(invocation -> {
      TestItem it = invocation.getArgument(0);
      issueSeenByAddStatistics.set(it.getItemResults().getIssue());
      return null;
    }).when(statisticsService).addStatistics(any(TestItem.class));

    FinishTestItemRQ finishExecutionRQ = new FinishTestItemRQ();
    finishExecutionRQ.setStatus("FAILED");
    finishExecutionRQ.setEndTime(Instant.now());
    Issue issue = new Issue();
    issue.setIssueType("pb001");
    finishExecutionRQ.setIssue(issue);

    handler.finishTestItem(rpUser, rpUserToMembership(rpUser), "1", finishExecutionRQ);

    // statistics computed by the status-changing strategy (for its TO_INVESTIGATE issue) are dropped
    // before the issue swap and recomputed afterwards with the final issue
    InOrder order = inOrder(statusChangingStrategy, statisticsService, issueEntityRepository);
    order.verify(statusChangingStrategy).changeStatus(any(), eq(StatusEnum.FAILED), any(), eq(false));
    order.verify(statisticsService).deleteItemStatistics(any(TestItemPathContext.class));
    order.verify(issueEntityRepository).save(any(IssueEntity.class));
    order.verify(statisticsService).addStatistics(any(TestItem.class));
    assertEquals(productBug, issueSeenByAddStatistics.get().getIssueType());
  }
}
