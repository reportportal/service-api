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

import static com.epam.reportportal.base.ReportPortalUserUtil.getRpUser;
import static com.epam.reportportal.base.infrastructure.persistence.util.MembershipUtils.rpUserToMembership;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.launch.changes.LaunchChangesHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.IssueEntityRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries.ItemState;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItemResults;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueEntity;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class ChangeStatusHandlerImplTest {

  private static final Long PARENT_ID = 10L;

  @Mock
  private TestItemRepository testItemRepository;

  @Mock
  private ReportingItemQueries reportingItemQueries;

  @Mock
  private IssueEntityRepository issueEntityRepository;

  @Mock
  private ApplicationEventPublisher eventPublisher;

  @Mock
  private LaunchRepository launchRepository;

  @Mock
  private Map<StatusEnum, StatusChangingStrategy> statusChangingStrategyMapping;

  @Mock
  private LaunchChangesHandler launchChangesHandler;

  @InjectMocks
  private ChangeStatusHandlerImpl handler;

  private final ReportPortalUser user = getRpUser("test", UserRole.USER, OrganizationRole.MEMBER,
      ProjectRole.EDITOR, 1L);

  @ParameterizedTest
  @EnumSource(value = StatusEnum.class, names = {"IN_PROGRESS", "PASSED", "FAILED", "SKIPPED"})
  void parentThatKeepsItsStatusIsNotLoaded(StatusEnum parentStatus) {
    when(reportingItemQueries.findItemState(PARENT_ID)).thenReturn(
        Optional.of(new ItemState(true, parentStatus, false)));

    handler.changeParentStatusOfFinishedLeaf(child(), rpUserToMembership(user), user);

    verifyNoInteractions(testItemRepository, issueEntityRepository, eventPublisher);
  }

  @Test
  void parentWithoutChildrenKeepsItsIssueAndIsNotLoaded() {
    when(reportingItemQueries.findItemState(PARENT_ID)).thenReturn(
        Optional.of(new ItemState(false, StatusEnum.FAILED, true)));

    handler.changeParentStatusOfFinishedLeaf(child(), rpUserToMembership(user), user);

    verifyNoInteractions(testItemRepository, issueEntityRepository, eventPublisher);
  }

  @Test
  void issueOfParentWithChildrenIsDeletedByTheEntityPath() {
    when(reportingItemQueries.findItemState(PARENT_ID)).thenReturn(
        Optional.of(new ItemState(true, StatusEnum.IN_PROGRESS, true)));
    TestItem parent = parent(StatusEnum.IN_PROGRESS);
    IssueEntity issue = new IssueEntity();
    issue.setIssueId(PARENT_ID);
    parent.getItemResults().setIssue(issue);
    when(testItemRepository.findById(PARENT_ID)).thenReturn(Optional.of(parent));

    handler.changeParentStatusOfFinishedLeaf(child(), rpUserToMembership(user), user);

    verify(issueEntityRepository).deleteById(PARENT_ID);
  }

  @ParameterizedTest
  @EnumSource(value = StatusEnum.class, names = {"IN_PROGRESS", "PASSED", "FAILED", "SKIPPED"},
      mode = EnumSource.Mode.EXCLUDE)
  void parentInAnotherStatusIsRecalculatedByTheEntityPath(StatusEnum parentStatus) {
    when(reportingItemQueries.findItemState(PARENT_ID)).thenReturn(
        Optional.of(new ItemState(true, parentStatus, false)));
    TestItem parent = parent(parentStatus);
    when(testItemRepository.findById(PARENT_ID)).thenReturn(Optional.of(parent));
    when(testItemRepository.hasItemsInStatusByParent(PARENT_ID, 1L, "10",
        StatusEnum.IN_PROGRESS.name())).thenReturn(true);

    handler.changeParentStatusOfFinishedLeaf(child(), rpUserToMembership(user), user);

    verify(testItemRepository).hasItemsInStatusByParent(PARENT_ID, 1L, "10", StatusEnum.IN_PROGRESS.name());
    // a descendant was seen in progress: its finish may be in flight, so it is waited for; here it is still in progress
    verify(reportingItemQueries).noneInProgressAfterWaiting(PARENT_ID, 1L, "10");
    assertEquals(parentStatus, parent.getItemResults().getStatus());
  }

  @Test
  void unknownStateFallsBackToTheEntityPath() {
    when(reportingItemQueries.findItemState(PARENT_ID)).thenReturn(Optional.empty());
    when(testItemRepository.findById(PARENT_ID)).thenReturn(Optional.empty());

    handler.changeParentStatusOfFinishedLeaf(child(), rpUserToMembership(user), user);

    verify(testItemRepository).findById(PARENT_ID);
  }

  @Test
  void parentWithoutResultsRowFallsBackToTheEntityPath() {
    when(reportingItemQueries.findItemState(PARENT_ID)).thenReturn(
        Optional.of(new ItemState(true, null, false)));
    when(testItemRepository.findById(PARENT_ID)).thenReturn(Optional.empty());

    handler.changeParentStatusOfFinishedLeaf(child(), rpUserToMembership(user), user);

    verify(testItemRepository).findById(PARENT_ID);
  }

  @Test
  void rootItemHasNoParentToChange() {
    TestItem root = child();
    root.setParentId(null);

    handler.changeParentStatusOfFinishedLeaf(root, rpUserToMembership(user), user);

    verifyNoInteractions(reportingItemQueries, testItemRepository);
  }

  @Test
  void regularMethodDoesNotUseTheProjection() {
    when(testItemRepository.findById(PARENT_ID)).thenReturn(Optional.of(parent(StatusEnum.IN_PROGRESS)));

    handler.changeParentStatus(child(), rpUserToMembership(user), user);

    verifyNoInteractions(reportingItemQueries);
    verify(testItemRepository, never()).hasItemsInStatusByParent(any(), any(), any(), any());
  }

  private static TestItem child() {
    TestItem child = new TestItem();
    child.setItemId(11L);
    child.setParentId(PARENT_ID);
    return child;
  }

  private static TestItem parent(StatusEnum status) {
    TestItem parent = new TestItem();
    parent.setItemId(PARENT_ID);
    parent.setLaunchId(1L);
    parent.setPath("10");
    parent.setHasChildren(true);
    TestItemResults results = new TestItemResults();
    results.setStatus(status);
    parent.setItemResults(results);
    return parent;
  }
}
