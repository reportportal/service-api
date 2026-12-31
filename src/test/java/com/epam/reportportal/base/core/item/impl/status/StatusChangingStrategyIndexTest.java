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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.ReportPortalUserUtil;
import com.epam.reportportal.base.core.analyzer.auto.impl.ItemIndexAfterCommit;
import com.epam.reportportal.base.core.item.TestItemService;
import com.epam.reportportal.base.core.item.impl.IssueTypeHandler;
import com.epam.reportportal.base.core.statistics.TestItemStatisticsService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.IssueEntityRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchAttributeRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItemResults;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueEntity;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.LaunchAttribute;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

/**
 * What the status strategies ask of the analyzer index: every item they took out of the index is indexed again after
 * the commit (the indexing skips an item that has no issue then), in one call per strategy run.
 */
class StatusChangingStrategyIndexTest {

  private static final long PROJECT = 1L;
  private static final long LAUNCH = 2L;
  private static final long ITEM = 3L;
  private static final long PARENT = 4L;

  private final TestItemService testItemService = mock(TestItemService.class);
  private final ProjectRepository projectRepository = mock(ProjectRepository.class);
  private final LaunchRepository launchRepository = mock(LaunchRepository.class);
  private final TestItemRepository testItemRepository = mock(TestItemRepository.class);
  private final IssueTypeHandler issueTypeHandler = mock(IssueTypeHandler.class);
  private final ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
  private final IssueEntityRepository issueEntityRepository = mock(IssueEntityRepository.class);
  private final LogRepository logRepository = mock(LogRepository.class);
  private final ItemIndexAfterCommit itemIndex = mock(ItemIndexAfterCommit.class);
  private final TestItemStatisticsService statisticsService = mock(TestItemStatisticsService.class);
  private final LaunchAttributeRepository launchAttributeRepository = mock(LaunchAttributeRepository.class);

  private final ReportPortalUser user = ReportPortalUserUtil.getRpUser("user", UserRole.USER,
      OrganizationRole.MEMBER, ProjectRole.EDITOR, PROJECT);

  @BeforeEach
  void launchAndProject() {
    Launch launch = new Launch();
    launch.setId(LAUNCH);
    launch.setProjectId(PROJECT);
    launch.setStatus(StatusEnum.IN_PROGRESS);
    Project project = new Project();
    project.setId(PROJECT);
    when(testItemService.getEffectiveLaunch(any())).thenReturn(launch);
    when(projectRepository.findById(PROJECT)).thenReturn(Optional.of(project));
    when(issueTypeHandler.defineIssueType(anyLong(), any())).thenReturn(new IssueType());
  }

  @Test
  void toFailedRemovesTheItemAndIndexesItAgain() {
    new ToFailedStatusChangingStrategy(testItemService, projectRepository, launchRepository, testItemRepository,
        issueTypeHandler, eventPublisher, issueEntityRepository, logRepository, itemIndex, statisticsService)
        .changeStatus(item(StatusEnum.PASSED, false), StatusEnum.FAILED, user, false);

    verify(itemIndex).reindex(PROJECT, LAUNCH, List.of(ITEM));
    verifyNoMoreInteractions(itemIndex);
  }

  @Test
  void toSkippedWithIssueRemovesTheItemAndIndexesItAgain() {
    LaunchAttribute skippedIssue = new LaunchAttribute();
    skippedIssue.setValue("true");
    when(launchAttributeRepository.findByLaunchIdAndKeyAndSystem(LAUNCH, "skippedIssue", true)).thenReturn(
        Optional.of(skippedIssue));

    toSkipped().changeStatus(item(StatusEnum.PASSED, false), StatusEnum.SKIPPED, user, false);

    verify(itemIndex).reindex(PROJECT, LAUNCH, List.of(ITEM));
    verifyNoMoreInteractions(itemIndex);
  }

  @Test
  void toSkippedWithoutIssueAsksForTheSameAsWithIt() {
    when(launchAttributeRepository.findByLaunchIdAndKeyAndSystem(LAUNCH, "skippedIssue", true)).thenReturn(
        Optional.empty());

    toSkipped().changeStatus(item(StatusEnum.FAILED, true), StatusEnum.SKIPPED, user, false);

    verify(itemIndex).reindex(PROJECT, LAUNCH, List.of(ITEM));
    verifyNoMoreInteractions(itemIndex);
  }

  @Test
  void toPassedReindexesAnItemThatHadAnIssue() {
    toPassed().changeStatus(item(StatusEnum.FAILED, true), StatusEnum.PASSED, user, false);

    verify(itemIndex).reindex(PROJECT, LAUNCH, List.of(ITEM));
    verifyNoMoreInteractions(itemIndex);
  }

  @Test
  void toPassedLeavesTheIndexAloneForAnItemWithoutIssue() {
    toPassed().changeStatus(item(StatusEnum.SKIPPED, false), StatusEnum.PASSED, user, false);

    verifyNoInteractions(itemIndex);
  }

  @Test
  void retryIsNotIndexed() {
    TestItem retry = item(StatusEnum.PASSED, false);
    retry.setRetryOf(5L);

    toSkipped().changeStatus(retry, StatusEnum.SKIPPED, user, false);

    verifyNoInteractions(itemIndex);
  }

  /**
   * The status edit of the UI updates the parents: a failed step makes its passed parent step failed, the parent
   * gets an issue and goes into the same call, before the item.
   */
  @Test
  void toFailedWithParentsReindexesTheParentAndTheItemInOneCall() {
    TestItem child = item(StatusEnum.PASSED, false);
    child.setParentId(PARENT);
    when(testItemRepository.findById(PARENT)).thenReturn(Optional.of(parent(StatusEnum.PASSED, false)));

    new ToFailedStatusChangingStrategy(testItemService, projectRepository, launchRepository, testItemRepository,
        issueTypeHandler, eventPublisher, issueEntityRepository, logRepository, itemIndex, statisticsService)
        .changeStatus(child, StatusEnum.FAILED, user, true);

    verify(itemIndex).reindex(PROJECT, LAUNCH, List.of(PARENT, ITEM));
    verifyNoMoreInteractions(itemIndex);
  }

  /**
   * A passed step makes its failed parent step passed: the issue of the parent is deleted and the parent leaves the
   * index, by a call of its own.
   */
  @Test
  void toPassedWithParentsReindexesAParentThatLostItsIssue() {
    TestItem child = item(StatusEnum.FAILED, true);
    child.setParentId(PARENT);
    when(testItemRepository.findById(PARENT)).thenReturn(Optional.of(parent(StatusEnum.FAILED, true)));

    toPassed().changeStatus(child, StatusEnum.PASSED, user, true);

    verify(itemIndex).reindex(PROJECT, LAUNCH, List.of(ITEM));
    verify(itemIndex).reindex(PROJECT, LAUNCH, List.of(PARENT));
    verifyNoMoreInteractions(itemIndex);
  }

  private static TestItem parent(StatusEnum status, boolean withIssue) {
    TestItem parent = item(status, withIssue);
    parent.setItemId(PARENT);
    parent.setPath("4");
    return parent;
  }

  private ToSkippedStatusChangingStrategy toSkipped() {
    return new ToSkippedStatusChangingStrategy(testItemService, projectRepository, launchRepository,
        testItemRepository, issueTypeHandler, eventPublisher, issueEntityRepository, logRepository, itemIndex,
        statisticsService, launchAttributeRepository);
  }

  private ToPassedStatusChangingStrategy toPassed() {
    return new ToPassedStatusChangingStrategy(testItemService, projectRepository, launchRepository, issueTypeHandler,
        eventPublisher, issueEntityRepository, logRepository, itemIndex, testItemRepository, statisticsService);
  }

  private static TestItem item(StatusEnum status, boolean withIssue) {
    TestItem item = new TestItem();
    item.setItemId(ITEM);
    item.setLaunchId(LAUNCH);
    item.setPath("3");
    item.setHasStats(true);
    TestItemResults results = new TestItemResults();
    results.setStatus(status);
    if (withIssue) {
      IssueEntity issue = new IssueEntity();
      issue.setIssueId(ITEM);
      issue.setIssueType(new IssueType());
      issue.setTestItemResults(results);
      results.setIssue(issue);
    }
    item.setItemResults(results);
    return item;
  }
}
