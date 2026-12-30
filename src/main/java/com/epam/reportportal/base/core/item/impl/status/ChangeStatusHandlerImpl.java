/*
 * Copyright 2025 EPAM Systems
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

import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.FAILED;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.INFO;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.PASSED;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.SKIPPED;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.WARN;
import static com.epam.reportportal.base.ws.converter.converters.TestItemConverter.TO_ACTIVITY_RESOURCE;
import static java.util.Optional.ofNullable;

import com.epam.reportportal.base.core.events.domain.item.TestItemStatusChangedEvent;
import com.epam.reportportal.base.core.launch.changes.LaunchChangesHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.IssueEntityRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries.ItemState;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueEntity;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.jooq.enums.JStatusEnum;
import com.epam.reportportal.base.model.activity.TestItemActivityResource;
import com.google.common.collect.Lists;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Picks a status strategy and updates parent and child items.
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
@Service
@RequiredArgsConstructor
public class ChangeStatusHandlerImpl implements ChangeStatusHandler {

  /**
   * A parent in one of these statuses keeps it when a child finishes.
   */
  private static final Set<StatusEnum> STATUSES_NOT_RECALCULATED =
      Collections.unmodifiableSet(EnumSet.of(StatusEnum.IN_PROGRESS, PASSED, FAILED, SKIPPED));

  private final TestItemRepository testItemRepository;
  private final ReportingItemQueries reportingItemQueries;
  private final IssueEntityRepository issueEntityRepository;
  private final ApplicationEventPublisher eventPublisher;
  private final LaunchRepository launchRepository;
  private final Map<StatusEnum, StatusChangingStrategy> statusChangingStrategyMapping;
  private final LaunchChangesHandler launchChangesHandler;

  @Override
  public void changeParentStatusOfFinishedLeaf(TestItem childItem, MembershipDetails membershipDetails,
      ReportPortalUser user) {
    Long parentId = childItem.getParentId();
    if (parentId == null) {
      return;
    }
    // The projection may only end the method early. Every change is decided by changeParentStatus on the entity.
    if (reportingItemQueries.findItemState(parentId).filter(ChangeStatusHandlerImpl::isNothingToChange).isPresent()) {
      return;
    }
    changeParentStatus(childItem, membershipDetails, user);
  }

  @Override
  public void changeParentStatusOfFinishedLeaf(TestItem childItem, @Nullable ItemState parent,
      MembershipDetails membershipDetails, ReportPortalUser user) {
    if (childItem.getParentId() == null) {
      return;
    }
    // as above: the state may only end the method early
    if (parent != null && isNothingToChange(parent)) {
      return;
    }
    changeParentStatus(childItem, membershipDetails, user);
  }

  /**
   * The cases in which {@link #changeParentStatus(TestItem, MembershipDetails, ReportPortalUser)} does nothing
   * whatever the children are: no issue to delete and a status that is never recalculated.
   */
  static boolean isNothingToChange(ItemState parent) {
    boolean issueToDelete = parent.hasChildren() && parent.hasIssue();
    return !issueToDelete && STATUSES_NOT_RECALCULATED.contains(parent.status());
  }

  @Override
  public void changeParentStatus(TestItem childItem, MembershipDetails membershipDetails,
      ReportPortalUser user) {
    Long projectId = membershipDetails.getProjectId();
    ofNullable(childItem.getParentId()).flatMap(testItemRepository::findById).ifPresent(parent -> {
      if (parent.isHasChildren()) {
        ofNullable(parent.getItemResults().getIssue()).map(IssueEntity::getIssueId)
            .ifPresent(issueEntityRepository::deleteById);
      }
      if (isParentStatusUpdateRequired(parent)) {
        StatusEnum resolvedStatus = resolveStatus(parent.getItemId());
        if (parent.getItemResults().getStatus() != resolvedStatus) {
          TestItemActivityResource before = TO_ACTIVITY_RESOURCE.apply(parent, projectId);
          changeStatus(parent, resolvedStatus, user);
          eventPublisher.publishEvent(
              new TestItemStatusChangedEvent(before, TO_ACTIVITY_RESOURCE.apply(parent, projectId),
                  user.getUserId(), user.getUsername(), membershipDetails.getOrgId()
              ));
          changeParentStatus(parent, membershipDetails, user);
        }

      }
    });
  }

  private boolean isParentStatusUpdateRequired(TestItem parent) {
    return !STATUSES_NOT_RECALCULATED.contains(parent.getItemResults().getStatus())
        && hasNoDescendantsInProgress(parent);
  }

  /**
   * A descendant that is seen in progress may be a nested step whose finish, which does not take the lock of the
   * launch, is about to commit. That finish has left the parent alone, so the decision is taken only after it:
   * see {@link ItemFinishLock}.
   */
  private boolean hasNoDescendantsInProgress(TestItem parent) {
    return !testItemRepository.hasItemsInStatusByParent(parent.getItemId(), parent.getLaunchId(), parent.getPath(),
        StatusEnum.IN_PROGRESS.name())
        || reportingItemQueries.noneInProgressAfterWaiting(parent.getItemId(), parent.getLaunchId(),
        parent.getPath());
  }

  private StatusEnum resolveStatus(Long itemId) {
    return
        testItemRepository.hasDescendantsNotInStatus(itemId, StatusEnum.PASSED.name(), INFO.name(),
            WARN.name()
        ) ? FAILED : PASSED;
  }

  private void changeStatus(TestItem parent, StatusEnum resolvedStatus, ReportPortalUser user) {
    if (parent.isHasChildren() || !parent.isHasStats()) {
      parent.getItemResults().setStatus(resolvedStatus);
    } else {
      Optional<StatusChangingStrategy> statusChangingStrategy =
          ofNullable(statusChangingStrategyMapping.get(resolvedStatus));
      if (statusChangingStrategy.isPresent()) {
        statusChangingStrategy.get().changeStatus(parent, resolvedStatus, user, false);
      } else {
        parent.getItemResults().setStatus(resolvedStatus);
      }
    }

  }

  @Override
  public void changeLaunchStatus(Launch launch) {
    if (launch.getStatus() != StatusEnum.IN_PROGRESS) {
      // an item seen in progress may be a nested step that is being finished without the lock of the launch and
      // has left the launch alone: wait for it, see ItemFinishLock
      if (!launchRepository.hasItemsInStatuses(launch.getId(), Lists.newArrayList(JStatusEnum.IN_PROGRESS))
          || reportingItemQueries.noneInProgressAfterWaiting(launch.getId())) {
        StatusEnum launchStatus = launchRepository.hasRootItemsWithStatusNotEqual(launch.getId(),
            StatusEnum.PASSED.name(), INFO.name(), WARN.name()
        ) ? FAILED : PASSED;
        launch.setStatus(launchStatus);
      }
    }
  }
}
