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

package com.epam.reportportal.base.core.item.impl;

import static com.epam.reportportal.base.core.hierarchy.AbstractFinishHierarchyHandler.ATTRIBUTE_KEY_STATUS;
import static com.epam.reportportal.base.core.hierarchy.AbstractFinishHierarchyHandler.ATTRIBUTE_VALUE_INTERRUPTED;
import static com.epam.reportportal.base.infrastructure.persistence.commons.Predicates.equalTo;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.FAILED;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.INFO;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.INTERRUPTED;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.IN_PROGRESS;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.PASSED;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.SKIPPED;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.WARN;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.fromValue;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemIssueGroup.NOT_ISSUE_FLAG;
import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemIssueGroup.TO_INVESTIGATE;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers.formattedSupplier;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.ACCESS_DENIED;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.AMBIGUOUS_TEST_ITEM_STATUS;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.FINISH_ITEM_NOT_ALLOWED;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.LAUNCH_NOT_FOUND;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.TEST_ITEM_NOT_FOUND;
import static com.epam.reportportal.base.util.Predicates.ITEM_CAN_BE_INDEXED;
import static com.epam.reportportal.base.ws.converter.converters.TestItemConverter.TO_ACTIVITY_RESOURCE;
import static java.util.Optional.ofNullable;

import com.epam.reportportal.base.core.analyzer.auto.impl.ItemIndexAfterCommit;
import com.epam.reportportal.base.core.events.domain.item.IssueResolvedEvent;
import com.epam.reportportal.base.core.events.domain.item.TestItemFinishedEvent;
import com.epam.reportportal.base.core.events.domain.item.TestItemStatusChangedEvent;
import com.epam.reportportal.base.core.hierarchy.FinishHierarchyHandler;
import com.epam.reportportal.base.core.item.ExternalTicketHandler;
import com.epam.reportportal.base.core.item.FinishTestItemHandler;
import com.epam.reportportal.base.core.item.attribute.TestItemAttributeHandlerService;
import com.epam.reportportal.base.core.item.impl.retry.RetryHandler;
import com.epam.reportportal.base.core.item.impl.status.ChangeStatusHandler;
import com.epam.reportportal.base.core.item.impl.status.ItemFinishLock;
import com.epam.reportportal.base.core.item.impl.status.StatusChangingStrategy;
import com.epam.reportportal.base.core.item.repository.TestItemPathContext;
import com.epam.reportportal.base.core.statistics.TestItemStatisticsService;
import com.epam.reportportal.base.infrastructure.persistence.commons.Preconditions;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.IssueEntityRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRef;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRefRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries.FinishedLeafState;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemTypeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItemResults;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueEntity;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.persistence.jooq.enums.JStatusEnum;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.activity.TestItemActivityResource;
import com.epam.reportportal.base.reporting.FinishTestItemRQ;
import com.epam.reportportal.base.reporting.Issue;
import com.epam.reportportal.base.reporting.OperationCompletionRS;
import com.epam.reportportal.base.ws.converter.builders.TestItemBuilder;
import com.epam.reportportal.base.ws.converter.converters.IssueConverter;
import com.google.common.collect.Lists;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Default implementation of {@link FinishTestItemHandler}
 *
 * @author Pavel Bortnik
 */
@Service
@Primary
@Transactional
class FinishTestItemHandlerImpl implements FinishTestItemHandler {

  private final TestItemRepository testItemRepository;

  private final IssueTypeHandler issueTypeHandler;

  private final FinishHierarchyHandler<TestItem> finishHierarchyHandler;

  private final ItemIndexAfterCommit itemIndex;

  private final Map<StatusEnum, StatusChangingStrategy> statusChangingStrategyMapping;

  private final IssueEntityRepository issueEntityRepository;

  private final LaunchRepository launchRepository;

  private final LaunchRefRepository launchRefRepository;

  private final ChangeStatusHandler changeStatusHandler;

  private final RetryHandler retryHandler;

  private final ApplicationEventPublisher eventPublisher;

  private final ExternalTicketHandler externalTicketHandler;

  private final TestItemAttributeHandlerService testItemAttributeHandlerService;

  private final TestItemStatisticsService testItemStatisticsService;

  private final ItemFinishLock itemFinishLock;

  @Autowired
  FinishTestItemHandlerImpl(TestItemRepository testItemRepository,
      IssueTypeHandler issueTypeHandler, @Qualifier("finishTestItemHierarchyHandler")
      FinishHierarchyHandler<TestItem> finishHierarchyHandler, ItemIndexAfterCommit itemIndex,
      Map<StatusEnum, StatusChangingStrategy> statusChangingStrategyMapping,
      IssueEntityRepository issueEntityRepository, ChangeStatusHandler changeStatusHandler,
      ApplicationEventPublisher eventPublisher, LaunchRepository launchRepository,
      LaunchRefRepository launchRefRepository, RetryHandler retryHandler,
      ExternalTicketHandler externalTicketHandler, TestItemAttributeHandlerService testItemAttributeHandlerService,
      TestItemStatisticsService testItemStatisticsService, ItemFinishLock itemFinishLock) {
    this.testItemRepository = testItemRepository;
    this.issueTypeHandler = issueTypeHandler;
    this.finishHierarchyHandler = finishHierarchyHandler;
    this.itemIndex = itemIndex;
    this.statusChangingStrategyMapping = statusChangingStrategyMapping;
    this.issueEntityRepository = issueEntityRepository;
    this.launchRepository = launchRepository;
    this.launchRefRepository = launchRefRepository;
    this.changeStatusHandler = changeStatusHandler;
    this.eventPublisher = eventPublisher;
    this.retryHandler = retryHandler;
    this.externalTicketHandler = externalTicketHandler;
    this.testItemAttributeHandlerService = testItemAttributeHandlerService;
    this.testItemStatisticsService = testItemStatisticsService;
    this.itemFinishLock = itemFinishLock;
  }

  @Override
  public OperationCompletionRS finishTestItem(ReportPortalUser user,
      MembershipDetails membershipDetails, String testItemId,
      FinishTestItemRQ finishExecutionRQ) {
    final TestItem testItem = testItemRepository.findByUuid(testItemId)
        .orElseThrow(() -> new ReportPortalException(TEST_ITEM_NOT_FOUND, testItemId));

    // The launch and, later, the parent are read with jOOQ, which does not see entity changes that are not flushed
    // yet. A request of its own has none here; a caller that runs in a wider transaction gets its changes written
    // at this point, where the lock statement flushed them before.
    testItemRepository.flush();

    LaunchRef launchRef = retrieveLaunch(testItem);

    // Checks and reads that write nothing go before the lock, so that it is held for a shorter time. Everything
    // after it may write: the lock must be taken before the first write to a row other transactions can see.
    validateRoles(user, membershipDetails, launchRef);
    verifyTestItem(testItem, fromValue(finishExecutionRQ.getStatus()));
    final boolean retry = BooleanUtils.toBoolean(finishExecutionRQ.getRetry()) || StringUtils.isNotBlank(
        finishExecutionRQ.getRetryOf());

    // A nested step changes no counter, and while the launch is in progress and the parent keeps its status it
    // changes no other item either. Then the lock of its own results row is enough, see ItemFinishLock.
    boolean launchLockNeeded = true;
    boolean resultsLocked = false;
    FinishedLeafState leafState = null;
    if (isFinishedWithoutLaunchLock(testItem, launchRef, retry)) {
      if (itemFinishLock.lockLeafInProgress(testItem.getItemId(), testItem.getParentId(), launchRef.id())) {
        launchLockNeeded = false;
        resultsLocked = true;
      } else {
        // Another transaction has finished the item, the parent or the launch meanwhile. This finish comes after
        // it: under the lock of the launch, on the state that transaction has committed.
        testItemStatisticsService.acquireAdvisoryLock(launchRef.id());
        lockResultsAndReadChanged(testItem);
        resultsLocked = true;
        launchRef = retrieveLaunch(testItem);
      }
    }

    IssueType issueType = isFinishedAsParent(testItem) ? null
        : resolveIssueType(testItem, finishExecutionRQ, membershipDetails.getProjectId());
    // The entity, with its attributes and statistics, is loaded only when the finish may write the launch: its
    // status is recalculated when it is not in progress, a retry marks it. Otherwise it stays null.
    final Long launchId = launchRef.id();
    final Launch launch = retry || launchRef.status() != IN_PROGRESS ? launchRepository.findById(launchId)
        .orElseThrow(() -> new ReportPortalException(LAUNCH_NOT_FOUND, launchId)) : null;

    if (launchLockNeeded) {
      testItemStatisticsService.acquireAdvisoryLock(launchId);
      if (!resultsLocked && isNestedLeaf(testItem)) {
        // the same order of row locks as in a finish of this item that does not take the lock of the launch
        lockResultsAndReadChanged(testItem);
      } else if (isCountedLeaf(testItem)) {
        // The item was read before the lock was waited for. The parent, the launch, a stop, a retry or another
        // finish of the item may have changed it meanwhile: then this finish comes after them, as if the request
        // had arrived later. Before the first change of the item, so that nothing is written from what was read.
        boolean changed;
        if (testItem.getItemResults().getStatus() == IN_PROGRESS) {
          leafState = itemFinishLock.committedStateUnderLaunchLock(testItem.getItemId(), testItem.getParentId())
              .orElse(null);
          changed = leafState != null && isChangedSinceRead(testItem, leafState);
        } else {
          // Read as finished already, so this is a late or repeated finish. Another one may have gone first and
          // kept the status while it changed the issue or removed the "interrupted" attribute: the item is always
          // read again.
          changed = true;
        }
        if (changed) {
          // An issue that was read stays in the persistence context and would be found there in place of the
          // row, which may be gone or of another type by now.
          ofNullable(testItem.getItemResults().getIssue()).ifPresent(issueEntityRepository::detach);
          testItemRepository.refresh(testItem);
          // the issue type depends on what has just been read again: a retry gets no issue
          issueType = isFinishedAsParent(testItem) ? null
              : resolveIssueType(testItem, finishExecutionRQ, membershipDetails.getProjectId());
        }
      }
    }

    final TestItemResults testItemResults =
        processItemResults(user, membershipDetails, launch, testItem, finishExecutionRQ, issueType,
            launchLockNeeded, leafState);

    final TestItem itemForUpdate =
        new TestItemBuilder(testItem).addDescription(finishExecutionRQ.getDescription())
            .addTestCaseId(finishExecutionRQ.getTestCaseId())
            .addAttributes(finishExecutionRQ.getAttributes())
            .addTestItemResults(testItemResults).get();

    testItemRepository.save(itemForUpdate);

    testItemAttributeHandlerService.handleTestItemFinish(itemForUpdate);

    if (retry) {
      processRetryOnFinish(launch, itemForUpdate, finishExecutionRQ);
    }

    testItemStatisticsService.addStatistics(itemForUpdate);

    eventPublisher.publishEvent(
        new TestItemFinishedEvent(itemForUpdate, membershipDetails.getProjectId()));

    return new OperationCompletionRS(
        "TestItem with ID = '" + testItemId + "' successfully finished.");
  }

  /**
   * If test item has descendants, it's status is resolved from statistics When status provided, no matter test item has
   * or not descendants, test item status is resolved to provided
   *
   * @param launch           launch entity, {@code null} if the launch is in progress and is not written
   * @param testItem         {@link TestItem}
   * @param finishTestItemRQ {@link FinishTestItemRQ}
   * @param issueType        issue type resolved by {@link #resolveIssueType}, {@code null} if the item gets no issue
   * @param leafState        committed state of the item and its parent if it was read under the lock of the launch
   * @return TestItemResults {@link TestItemResults}
   */
  private TestItemResults processItemResults(ReportPortalUser user,
      MembershipDetails membershipDetails, @Nullable Launch launch, TestItem testItem,
      FinishTestItemRQ finishTestItemRQ, @Nullable IssueType issueType, boolean launchLocked,
      @Nullable FinishedLeafState leafState) {

    TestItemResults testItemResults;
    if (isFinishedAsParent(testItem)) {
      testItemResults =
          processParentItemResult(testItem, finishTestItemRQ, launch, user, membershipDetails);
    } else {
      testItemResults =
          processChildItemResult(testItem, finishTestItemRQ, user, membershipDetails, launch, issueType,
              launchLocked, leafState);
    }
    testItemResults.setEndTime(finishTestItemRQ.getEndTime());
    return testItemResults;
  }

  private boolean isFinishedAsParent(TestItem testItem) {
    return testItem.isHasChildren() || testItem.getType().higherThan(TestItemTypeEnum.STEP);
  }

  /**
   * An item that is counted in no statistics and is finished as an item without children. Neither property changes
   * after the item is created: a child with statistics cannot be added to it.
   */
  private boolean isNestedLeaf(TestItem testItem) {
    return !testItem.isHasStats() && !isFinishedAsParent(testItem);
  }

  /**
   * An item that is counted in the statistics and is finished as an item without children, in progress or finished
   * already. It has no row lock of its own: the lock of the launch is what every other writer of its status holds.
   */
  private boolean isCountedLeaf(TestItem testItem) {
    return testItem.isHasStats() && !isFinishedAsParent(testItem) && testItem.getRetryOf() == null;
  }

  /**
   * Whether another transaction has finished an item that was read in progress, made it a retry or given it
   * retries. A retry keeps the status of the item: it sets {@code retry_of} and takes the item out of the launch; the
   * item that stays the main one gets {@code has_retries}.
   */
  private boolean isChangedSinceRead(TestItem testItem, FinishedLeafState committed) {
    return committed.status() != testItem.getItemResults().getStatus()
        || !Objects.equals(committed.retryOf(), testItem.getRetryOf())
        || !Objects.equals(committed.launchId(), testItem.getLaunchId())
        || committed.hasRetries() != testItem.isHasRetries();
  }

  /**
   * Locks the results row of a nested step that is finished under the lock of the launch. The item was read before
   * the locks: if another transaction has finished it since, it is read again, so that this finish works on what
   * that transaction has committed (its status, the "interrupted" attribute) and not over it.
   */
  private void lockResultsAndReadChanged(TestItem testItem) {
    StatusEnum committed = itemFinishLock.lockResults(testItem.getItemId());
    if (committed != null && committed != testItem.getItemResults().getStatus()) {
      testItemRepository.refresh(testItem);
    }
  }

  /**
   * Whether the finish may try to go without the lock of the launch: a nested step in progress, no retries
   * involved, the launch in progress, the feature switched on and a transaction of its own. In every other case the
   * finish takes the lock of the launch as before. The parent and,
   * once more, the launch and the status of the item are checked by {@link ItemFinishLock#lockLeafInProgress} under
   * the row lock.
   */
  private boolean isFinishedWithoutLaunchLock(TestItem testItem, LaunchRef launchRef, boolean retry) {
    return isNestedLeaf(testItem) && !retry && testItem.getRetryOf() == null && !testItem.isHasRetries()
        && testItem.getLaunchId() != null && testItem.getPath() != null
        && testItem.getItemResults().getStatus() == IN_PROGRESS && launchRef.status() == IN_PROGRESS
        && itemFinishLock.isAllowedWithoutLaunchLock();
  }

  private LaunchRef retrieveLaunch(TestItem testItem) {

    return ofNullable(testItem.getRetryOf()).map(retryParentId -> {
          TestItem retryParent = testItemRepository.findById(retryParentId)
              .orElseThrow(() -> new ReportPortalException(TEST_ITEM_NOT_FOUND, testItem.getRetryOf()));
          return getLaunch(retryParent);
        }).orElseGet(() -> getLaunch(testItem))
        .orElseThrow(() -> new ReportPortalException(LAUNCH_NOT_FOUND));
  }

  private Optional<LaunchRef> getLaunch(TestItem testItem) {
    return ofNullable(testItem.getLaunchId()).map(launchRefRepository::findRefById).orElseGet(
        () -> ofNullable(testItem.getParentId()).flatMap(testItemRepository::findById)
            .map(TestItem::getLaunchId).map(launchRefRepository::findRefById)
            .orElseThrow(() -> new ReportPortalException(LAUNCH_NOT_FOUND)));
  }

  /**
   * Recalculates the status of the launch. A launch in progress keeps its status, so the entity is not even loaded
   * for it.
   *
   * @param launch launch entity, {@code null} if the launch is in progress
   */
  private void changeLaunchStatus(@Nullable Launch launch) {
    if (launch != null) {
      changeStatusHandler.changeLaunchStatus(launch);
    }
  }

  /**
   * Validation procedure for specified test item
   *
   * @param testItem     Test item
   * @param actualStatus Actual status of item
   */
  private void verifyTestItem(TestItem testItem, Optional<StatusEnum> actualStatus) {
    expect(actualStatus.isEmpty() && !testItem.getType().higherThan(TestItemTypeEnum.STEP),
        equalTo(Boolean.FALSE)).verify(
        AMBIGUOUS_TEST_ITEM_STATUS, formattedSupplier(
            "There is no status provided from request and there are no descendants to check statistics for test item id '{}'",
            testItem.getItemId()
        ));
  }

  private void validateRoles(ReportPortalUser user, MembershipDetails membershipDetails,
      LaunchRef launch) {
    if (user.getUserRole() != UserRole.ADMINISTRATOR) {
      expect(launch.projectId(), equalTo(membershipDetails.getProjectId())).verify(
          ACCESS_DENIED);

      if (!launch.rerun()
          // TODO revert equals to avoid nullpointers
          && (membershipDetails.getOrgRole().lowerThan(OrganizationRole.MANAGER)
          && membershipDetails.getProjectRole()
          .equals(ProjectRole.VIEWER))) {
        expect(user.getUserId(), Predicate.isEqual(launch.userId())).verify(
            FINISH_ITEM_NOT_ALLOWED, "You are not a launch owner.");
      }
    }
  }

  private TestItemResults processParentItemResult(TestItem testItem,
      FinishTestItemRQ finishTestItemRQ, @Nullable Launch launch, ReportPortalUser user,
      MembershipDetails membershipDetails) {

    TestItemResults testItemResults = testItem.getItemResults();
    Optional<StatusEnum> actualStatus = fromValue(finishTestItemRQ.getStatus());

    if (testItemRepository.hasItemsInStatusByParent(testItem.getItemId(), testItem.getLaunchId(),
        testItem.getPath(),
        IN_PROGRESS.name()
    )) {
      finishHierarchyHandler.finishDescendants(testItem, actualStatus.orElse(INTERRUPTED),
          finishTestItemRQ.getEndTime(), user, membershipDetails
      );
    }

    testItemResults.setStatus(actualStatus.orElseGet(() -> resolveStatus(testItem.getItemId())));

    if (Objects.nonNull(testItemResults.getIssue()) && testItemResults.getStatus().equals(PASSED)) {
      removeItemIssue(testItemResults);
    }

    testItem.getAttributes().removeIf(
        attribute -> ATTRIBUTE_KEY_STATUS.equalsIgnoreCase(attribute.getKey())
            && ATTRIBUTE_VALUE_INTERRUPTED.equalsIgnoreCase(attribute.getValue()));

    changeStatusHandler.changeParentStatus(testItem, membershipDetails, user);
    changeLaunchStatus(launch);

    return testItemResults;
  }

  private TestItemResults processChildItemResult(TestItem testItem,
      FinishTestItemRQ finishTestItemRQ, ReportPortalUser user,
      MembershipDetails membershipDetails, @Nullable Launch launch, @Nullable IssueType issueType,
      boolean launchLocked, @Nullable FinishedLeafState leafState) {
    TestItemResults testItemResults = testItem.getItemResults();
    StatusEnum actualStatus = finishStatusOfLeaf(finishTestItemRQ);
    Optional<IssueEntity> resolvedIssue = resolveIssue(user, finishTestItemRQ.getIssue(), issueType);

    if (testItemResults.getStatus() == IN_PROGRESS) {
      testItemResults.setStatus(actualStatus);
      resolvedIssue.ifPresent(issue -> updateItemIssue(testItemResults, issue));
      // Without the lock of the launch the item has no retries, and it is already checked, under the row lock, that
      // the parent and the launch stay as they are: nothing below would write, and nothing may ask for the lock now.
      if (launchLocked && testItem.getRetryOf() == null) {
        if (leafState != null) {
          // the state of the parent was read together with the state of the item, under the lock
          changeStatusHandler.changeParentStatusOfFinishedLeaf(testItem, leafState.parent(), membershipDetails,
              user);
        } else {
          // nothing in this transaction has touched the parent yet, so its committed state may be read directly
          changeStatusHandler.changeParentStatusOfFinishedLeaf(testItem, membershipDetails, user);
        }
        changeLaunchStatus(launch);
        if (testItem.isHasRetries()) {
          retryHandler.finishRetries(testItem, JStatusEnum.valueOf(actualStatus.name()),
              finishTestItemRQ.getEndTime()
          );
        }
      }
    } else {
      updateFinishedItem(testItemResults, actualStatus, resolvedIssue, testItem, user,
          membershipDetails
      );
    }

    testItem.getAttributes().removeIf(
        attribute -> ATTRIBUTE_KEY_STATUS.equalsIgnoreCase(attribute.getKey())
            && ATTRIBUTE_VALUE_INTERRUPTED.equalsIgnoreCase(attribute.getValue()));

    return testItemResults;
  }

  private StatusEnum resolveStatus(Long itemId) {
    return testItemRepository.hasDescendantsNotInStatus(itemId, PASSED.name(), INFO.name(),
        WARN.name()
    ) ? FAILED : PASSED;
  }

  private boolean isIssueRequired(TestItem testItem, StatusEnum status) {
    return Preconditions.statusIn(FAILED, SKIPPED).test(status) && ofNullable(
        testItem.getRetryOf()).isEmpty() && testItem.isHasStats();
  }

  private StatusEnum finishStatusOfLeaf(FinishTestItemRQ finishTestItemRQ) {
    return fromValue(finishTestItemRQ.getStatus()).orElse(INTERRUPTED);
  }

  /**
   * The read-only part of the issue resolving, done before the launch lock is taken: finds the issue type a finished
   * item without children gets.
   *
   * @return the issue type from the request, "To Investigate" if the request has no issue, or {@code null} if the
   * item gets no issue (no issue is required, or the request says "not an issue")
   */
  @Nullable
  private IssueType resolveIssueType(TestItem testItem, FinishTestItemRQ finishTestItemRQ, Long projectId) {
    if (!isIssueRequired(testItem, finishStatusOfLeaf(finishTestItemRQ))) {
      return null;
    }
    Issue issue = finishTestItemRQ.getIssue();
    if (issue == null) {
      return issueTypeHandler.defineIssueType(projectId, TO_INVESTIGATE.getLocator());
    }
    //in provided issue should be locator id or NOT_ISSUE value
    String locator = issue.getIssueType();
    if (NOT_ISSUE_FLAG.getValue().equalsIgnoreCase(locator)) {
      return null;
    }
    return issueTypeHandler.defineIssueType(projectId, locator);
  }

  /**
   * Builds the issue of the finished item for the issue type found by {@link #resolveIssueType}. Links the external
   * tickets of the request, which may write, so it runs under the launch lock.
   */
  private Optional<IssueEntity> resolveIssue(ReportPortalUser user, @Nullable Issue issue,
      @Nullable IssueType issueType) {
    if (issueType == null) {
      return Optional.empty();
    }
    if (issue == null) {
      IssueEntity issueEntity = new IssueEntity();
      issueEntity.setIssueType(issueType);
      return Optional.of(issueEntity);
    }
    IssueEntity issueEntity = IssueConverter.TO_ISSUE.apply(issue);
    issueEntity.setIssueType(issueType);
    if (!CollectionUtils.isEmpty(issue.getExternalSystemIssues())) {
      externalTicketHandler.linkExternalTickets(user.getUsername(),
          Lists.newArrayList(issueEntity), new ArrayList<>(issue.getExternalSystemIssues())
      );
    }
    return Optional.of(issueEntity);
  }

  private void updateFinishedItem(TestItemResults testItemResults, StatusEnum actualStatus,
      Optional<IssueEntity> resolvedIssue, TestItem testItem, ReportPortalUser user,
      MembershipDetails membershipDetails) {

    Long projectId = membershipDetails.getProjectId();

    resolvedIssue.ifPresent(
        issue -> deleteOldIssueIndex(actualStatus, testItem, testItemResults, projectId));

    if (testItemResults.getStatus() != actualStatus) {
      TestItemActivityResource before = TO_ACTIVITY_RESOURCE.apply(testItem, projectId);
      Optional<StatusChangingStrategy> statusChangingStrategy =
          ofNullable(statusChangingStrategyMapping.get(actualStatus));
      if (statusChangingStrategy.isPresent()) {
        statusChangingStrategy.get().changeStatus(testItem, actualStatus, user, false);
      } else {
        testItemResults.setStatus(actualStatus);
      }
      publishUpdateActivity(before, TO_ACTIVITY_RESOURCE.apply(testItem, projectId), user,
          membershipDetails.getOrgId());
    }

    resolvedIssue.ifPresent(issue -> {
      // Statistics were counted for the previous issue: drop them so the final addStatistics counts the new one
      testItemStatisticsService.deleteItemStatistics(
          new TestItemPathContext(testItem.getItemId(), testItem.getLaunchId(), testItem.getPath()));
      updateItemIssue(testItemResults, issue);
      if (ITEM_CAN_BE_INDEXED.test(testItem)) {
        eventPublisher.publishEvent(
            new IssueResolvedEvent(testItem.getItemId(), testItem.getLaunchId(), projectId));
      }
    });
  }

  private void publishUpdateActivity(TestItemActivityResource before,
      TestItemActivityResource after, ReportPortalUser user, Long orgId) {
    eventPublisher.publishEvent(
        new TestItemStatusChangedEvent(before, after, user.getUserId(), user.getUsername(), orgId));
  }

  /**
   * The old issue leaves the analyzer index after the commit. A status change goes through a status strategy, which
   * removes the item itself, so this is for a finish that keeps the status. The removal is followed by the indexing
   * of what is committed: it runs beside the indexing of {@link IssueResolvedEvent} and must not undo it.
   */
  private void deleteOldIssueIndex(StatusEnum actualStatus, TestItem testItem,
      TestItemResults testItemResults, Long projectId) {
    if (testItemResults.getStatus() == actualStatus && testItemResults.getIssue() != null
        && (actualStatus == PASSED || ITEM_CAN_BE_INDEXED.test(testItem))) {
      itemIndex.reindex(projectId, testItem.getLaunchId(), Collections.singletonList(testItem.getItemId()));
    }
  }

  private void removeItemIssue(TestItemResults testItemResults) {
    issueEntityRepository.findById(testItemResults.getItemId()).ifPresent(issueEntity -> {
      issueEntity.setTestItemResults(null);
      issueEntityRepository.delete(issueEntity);
      testItemResults.setIssue(null);
    });
  }

  /**
   * Retry flow on item finish: 1. Guard — only leaf items that are not already part of a retry chain 2. Resolve
   * previousTryId — either from explicit {@code retryOf} UUID or by searching 3. Link previousTry ↔ newTry via
   * {@code handle_retry} (SQL decides who becomes main)
   *
   * <p>Unlike {@code processRetry} on start, this silently skips if no previous try is found.
   */
  private void processRetryOnFinish(Launch launch, TestItem newTry, FinishTestItemRQ rq) {
    if (newTry.isHasChildren() || newTry.isHasRetries() || newTry.getRetryOf() != null) {
      return;
    }
    retryHandler.handleRetry(launch, newTry, rq.getRetryOf());
  }

  private void updateItemIssue(TestItemResults testItemResults, IssueEntity resolvedIssue) {
    issueEntityRepository.findById(testItemResults.getItemId()).ifPresent(issueEntity -> {
      issueEntity.setTestItemResults(null);
      issueEntityRepository.delete(issueEntity);
      testItemResults.setIssue(null);
    });
    resolvedIssue.setTestItemResults(testItemResults);
    issueEntityRepository.save(resolvedIssue);
    testItemResults.setIssue(resolvedIssue);
  }
}
