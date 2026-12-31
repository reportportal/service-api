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

import static com.epam.reportportal.base.infrastructure.persistence.commons.Predicates.equalTo;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.ACCESS_DENIED;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.BAD_REQUEST_ERROR;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.CHILD_START_TIME_EARLIER_THAN_PARENT;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.LAUNCH_NOT_FOUND;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.TEST_ITEM_NOT_FOUND;
import static org.apache.commons.lang3.BooleanUtils.isTrue;

import com.epam.reportportal.base.core.item.StartTestItemHandler;
import com.epam.reportportal.base.core.item.identity.IdentityUtil;
import com.epam.reportportal.base.core.item.identity.TestCaseHashGenerator;
import com.epam.reportportal.base.core.item.identity.UniqueIdGenerator;
import com.epam.reportportal.base.core.item.impl.retry.RetryHandler;
import com.epam.reportportal.base.core.item.validator.parent.ParentItemValidator;
import com.epam.reportportal.base.core.launch.rerun.RerunHandler;
import com.epam.reportportal.base.infrastructure.persistence.commons.Preconditions;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRef;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRefRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.ItemCreatedRS;
import com.epam.reportportal.base.reporting.StartTestItemRQ;
import com.epam.reportportal.base.ws.converter.builders.TestItemBuilder;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Start Test Item operation default implementation
 *
 * @author Andrei Varabyeu
 * @author Pavel Bortnik
 */
@Service
@Primary
@Transactional
@RequiredArgsConstructor
class StartTestItemHandlerImpl implements StartTestItemHandler {

  private static final Logger LOGGER = LoggerFactory.getLogger(StartTestItemHandlerImpl.class);

  private final TestItemRepository testItemRepository;

  private final ReportingItemQueries reportingItemQueries;

  private final LaunchRepository launchRepository;

  private final LaunchRefRepository launchRefRepository;

  private final UniqueIdGenerator uniqueIdGenerator;

  private final TestCaseHashGenerator testCaseHashGenerator;

  private final RerunHandler rerunHandler;

  private final List<ParentItemValidator> parentItemValidators;

  private final RetryHandler retryHandler;

  @Override
  public ItemCreatedRS startRootItem(ReportPortalUser user,
      MembershipDetails membershipDetails, StartTestItemRQ rq) {
    LaunchRef launch = findLaunch(rq.getLaunchUuid());
    validate(user, membershipDetails, rq, launch);

    if (launch.rerun()) {
      Optional<ItemCreatedRS> rerunCreatedRs = rerunHandler.handleRootItem(rq, getLaunchEntity(launch));
      if (rerunCreatedRs.isPresent()) {
        return rerunCreatedRs.get();
      }
    }

    TestItem item = new TestItemBuilder().addStartItemRequest(rq).addAttributes(rq.getAttributes())
        .addLaunchId(launch.id()).get();
    generateIdentity(launch, item, null);
    testItemRepository.save(item);
    item.setPath(String.valueOf(item.getItemId()));

    LOGGER.debug("Created new root TestItem {}", item.getUuid());
    return new ItemCreatedRS(item.getUuid(), item.getUniqueId());
  }

  @Override
  public ItemCreatedRS startChildItem(ReportPortalUser user,
      MembershipDetails membershipDetails, StartTestItemRQ rq,
      String parentId) {

    LaunchRef launch = findLaunch(rq.getLaunchUuid());
    validateLaunch(user, membershipDetails, rq, launch);

    if (launch.rerun()) {
      Optional<ItemCreatedRS> rerunCreatedRs =
          rerunHandler.handleChildItem(rq, getLaunchEntity(launch), parentId);
      if (rerunCreatedRs.isPresent()) {
        return rerunCreatedRs.get();
      }
    }

    TestItem treeParent = testItemRepository.findByUuid(parentId)
        .orElseThrow(() -> new ReportPortalException(TEST_ITEM_NOT_FOUND, parentId));
    validateParentLaunch(treeParent, launch);

    parentItemValidators.forEach(v -> v.validate(rq, treeParent));

    TestItem item = new TestItemBuilder().addStartItemRequest(rq).addAttributes(rq.getAttributes())
        .addLaunchId(launch.id()).get();

    boolean isRetry =
        BooleanUtils.toBoolean(rq.getRetry()) || StringUtils.isNotBlank(rq.getRetryOf());
    if (isRetry) {
      processRetry(rq, launch, item, treeParent);
    } else {
      saveChildItem(launch, item, treeParent);
    }

    if (rq.isHasStats() && !treeParent.isHasChildren()) {
      treeParent.setHasChildren(true);
    }
    return new ItemCreatedRS(item.getUuid(), item.getUniqueId());
  }

  private void processRetry(StartTestItemRQ rq, LaunchRef launch, TestItem retry,
      TestItem treeParent) {
    TestItem lastTry = saveChildItem(launch, retry, treeParent);
    retryHandler.handleRetry(getLaunchEntity(launch), lastTry, rq.getRetryOf());
  }

  /**
   * Finds the launch of the request as a projection: the start of an item reads a few columns of the launch and
   * never writes it. The rerun and retry branches, which do, load the entity with {@link #getLaunchEntity}.
   */
  private LaunchRef findLaunch(String launchUuid) {
    // jOOQ does not see entity changes that are not flushed yet. A request of its own has none here; a caller that
    // runs in a wider transaction gets its changes written first, as the launch query did for the launch before.
    testItemRepository.flush();
    return launchRefRepository.findRefByUuid(launchUuid)
        .orElseThrow(() -> new ReportPortalException(LAUNCH_NOT_FOUND, launchUuid));
  }

  private Launch getLaunchEntity(LaunchRef launch) {
    return launchRepository.findById(launch.id())
        .orElseThrow(() -> new ReportPortalException(LAUNCH_NOT_FOUND, launch.uuid()));
  }

  private TestItem saveChildItem(LaunchRef launch, TestItem childItem, TestItem parentItem) {
    childItem.setParentId(parentItem.getItemId());
    generateIdentity(launch, childItem, parentItem);
    testItemRepository.save(childItem);
    childItem.setPath(parentItem.getPath() + "." + childItem.getItemId());
    return childItem;
  }

  /**
   * Generates and sets {@link TestItem#getUniqueId()} and {@link TestItem#getTestCaseHash()} if they are empty.
   * Neither depends on the id of the item itself, so they are set before the item is saved: the INSERT carries them
   * and only the path, which contains the new id, is written by an UPDATE afterwards.
   *
   * @param launch     launch of {@link TestItem}
   * @param item       {@link TestItem} that is not saved yet
   * @param parentItem parent of the item, {@code null} for a root item
   */
  private void generateIdentity(LaunchRef launch, TestItem item, @Nullable TestItem parentItem) {
    if (Objects.nonNull(item.getUniqueId()) && Objects.nonNull(item.getTestCaseId())) {
      return;
    }
    List<String> pathNames = parentItem == null ? Collections.emptyList() : getPathNames(parentItem);
    if (Objects.isNull(item.getUniqueId())) {
      item.setUniqueId(uniqueIdGenerator.generate(launch.projectId(), launch.name(), pathNames,
          item.getName(), item.getParameters()));
    }
    if (Objects.isNull(item.getTestCaseId())) {
      item.setTestCaseHash(
          testCaseHashGenerator.generateFromNames(item, launch.projectId(), pathNames));
    }
  }

  /**
   * Names of all ancestors of a new child of the item (the item itself and the items above it), ordered by item id:
   * what the generators get from the path of the new item. The name of the parent is taken from the loaded entity,
   * the names above it are read with one statement, without loading entities; a missing ancestor is skipped.
   */
  private List<String> getPathNames(TestItem parentItem) {
    // The path of the new item is parentPath + "." + id, so its parent ids are the ids of the parent path. A retry
    // parent has no path: the ids are then parsed from "null" and the request is rejected, as before.
    List<Long> ancestorIds = IdentityUtil.getItemTreeIds(String.valueOf(parentItem.getPath()));
    Long parentId = parentItem.getItemId();
    List<Long> aboveParent = ancestorIds.stream().filter(id -> !id.equals(parentId)).toList();
    Map<Long, String> namesAboveParent = aboveParent.isEmpty() ? Collections.emptyMap()
        : reportingItemQueries.findNamesByIds(aboveParent);
    return ancestorIds.stream()
        .distinct()
        .sorted()
        .filter(id -> id.equals(parentId) || namesAboveParent.containsKey(id))
        .map(id -> id.equals(parentId) ? parentItem.getName() : namesAboveParent.get(id))
        .collect(Collectors.toList());
  }

  /**
   * Validate {@link ReportPortalUser} credentials, {@link Launch#getStatus()} and {@link Launch} affiliation to the
   * {@link Project}
   *
   * @param user              {@link ReportPortalUser}
   * @param membershipDetails {@link MembershipDetails}
   * @param rq                {@link StartTestItemRQ}
   * @param launch            projection of {@link Launch}
   */
  private void validate(ReportPortalUser user, MembershipDetails membershipDetails,
      StartTestItemRQ rq, LaunchRef launch) {
    validateLaunch(user, membershipDetails, rq, launch);
    expect(isTrue(BooleanUtils.toBoolean(rq.getRetry())), equalTo(false)).verify(BAD_REQUEST_ERROR,
        "Root test item can't be a retry.");
    if (rq.acceptsEarlyStart() && rq.getStartTime().isBefore(launch.startTime())) {
      LOGGER.info("Root item '{}' starts {} ms before its launch '{}', it is stored with this time", rq.getUuid(),
          ChronoUnit.MILLIS.between(rq.getStartTime(), launch.startTime()), launch.uuid());
    }
  }

  /**
   * Validates {@link Launch} affiliation to the {@link Project} and the item start time against the launch start time,
   * unless the request accepts an early start. A child is then reported by the check of its parent
   */
  private void validateLaunch(ReportPortalUser user, MembershipDetails membershipDetails,
      StartTestItemRQ rq, LaunchRef launch) {
    if (!UserRole.ADMINISTRATOR.equals(user.getUserRole())) {
      expect(membershipDetails.getProjectId(), equalTo(launch.projectId())).verify(ACCESS_DENIED);
    }
    if (rq.acceptsEarlyStart()) {
      return;
    }
    expect(rq.getStartTime(), Preconditions.sameTimeOrLater(launch.startTime())).verify(
        CHILD_START_TIME_EARLIER_THAN_PARENT,
        rq.getStartTime(),
        launch.startTime(),
        launch.id()
    );
  }

  /**
   * Validates that the parent item belongs to the launch from the request. A retry parent has no launch of its own
   * (only nested steps may be started under it), so its main item's launch is used.
   */
  private void validateParentLaunch(TestItem treeParent, LaunchRef launch) {
    Long parentLaunchId = Optional.ofNullable(treeParent.getLaunchId())
        .orElseGet(() -> Optional.ofNullable(treeParent.getRetryOf())
            .flatMap(testItemRepository::findById).map(TestItem::getLaunchId).orElse(null));
    expect(launch.id(), equalTo(parentLaunchId)).verify(BAD_REQUEST_ERROR,
        "Parent item '" + treeParent.getUuid() + "' does not belong to launch '" + launch.uuid()
            + "'");
  }

}
