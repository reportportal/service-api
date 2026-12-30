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

package com.epam.reportportal.base.core.launch.rerun;

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.GeneralCriteriaConstant.CRITERIA_LAUNCH_ID;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.GeneralCriteriaConstant.CRITERIA_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.TestItemCriteriaConstant.CRITERIA_PARENT_ID;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.TestItemCriteriaConstant.CRITERIA_TEST_CASE_HASH;
import static java.util.Optional.ofNullable;

import com.epam.reportportal.base.core.analyzer.auto.LogIndexer;
import com.epam.reportportal.base.core.item.identity.IdentityUtil;
import com.epam.reportportal.base.core.item.identity.TestCaseHashGenerator;
import com.epam.reportportal.base.core.item.identity.UniqueIdGenerator;
import com.epam.reportportal.base.core.item.impl.rerun.RerunSearcher;
import com.epam.reportportal.base.core.item.impl.retry.RetryHandler;
import com.epam.reportportal.base.core.item.repository.TestItemPathContext;
import com.epam.reportportal.base.core.item.validator.parent.ParentItemValidator;
import com.epam.reportportal.base.core.statistics.TestItemStatisticsService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.dao.IssueEntityRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.reporting.ItemCreatedRS;
import com.epam.reportportal.base.reporting.StartLaunchRQ;
import com.epam.reportportal.base.reporting.StartTestItemRQ;
import com.epam.reportportal.base.util.DbText;
import com.epam.reportportal.base.ws.converter.builders.LaunchBuilder;
import com.epam.reportportal.base.ws.converter.builders.TestCaseIdEntry;
import com.epam.reportportal.base.ws.converter.builders.TestItemBuilder;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.util.Pair;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Reruns a launch or a subset of failed tests.
 *
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
@Component
public class RerunHandlerImpl implements RerunHandler {

  private final TestItemRepository testItemRepository;
  private final LaunchRepository launchRepository;
  private final UniqueIdGenerator uniqueIdGenerator;
  private final TestCaseHashGenerator testCaseHashGenerator;
  private final ApplicationEventPublisher eventPublisher;
  private final RerunSearcher rerunSearcher;
  private final List<ParentItemValidator> parentItemValidators;
  private final RetryHandler retryHandler;
  private final TestItemStatisticsService testItemStatisticsService;
  private final IssueEntityRepository issueEntityRepository;
  private final LogIndexer logIndexer;

  @Autowired
  public RerunHandlerImpl(TestItemRepository testItemRepository, LaunchRepository launchRepository,
      UniqueIdGenerator uniqueIdGenerator, TestCaseHashGenerator testCaseHashGenerator,
      ApplicationEventPublisher eventPublisher, RerunSearcher rerunSearcher,
      List<ParentItemValidator> parentItemValidators, RetryHandler retryHandler,
      TestItemStatisticsService testItemStatisticsService,
      IssueEntityRepository issueEntityRepository, LogIndexer logIndexer) {
    this.testItemRepository = testItemRepository;
    this.launchRepository = launchRepository;
    this.uniqueIdGenerator = uniqueIdGenerator;
    this.testCaseHashGenerator = testCaseHashGenerator;
    this.eventPublisher = eventPublisher;
    this.rerunSearcher = rerunSearcher;
    this.parentItemValidators = parentItemValidators;
    this.retryHandler = retryHandler;
    this.testItemStatisticsService = testItemStatisticsService;
    this.issueEntityRepository = issueEntityRepository;
    this.logIndexer = logIndexer;
  }

  @Override
  public Launch handleLaunch(StartLaunchRQ request, Long projectId, ReportPortalUser user) {
    Optional<Launch> launchOptional = !StringUtils.hasText(request.getRerunOf()) ?
        launchRepository.findLatestByNameAndProjectId(storedName(request.getName()), projectId) :
        launchRepository.findByUuidAndProjectId(request.getRerunOf(), projectId);
    Launch existingLaunch = launchOptional.orElseThrow(
        () -> new ReportPortalException(ErrorType.LAUNCH_NOT_FOUND,
            ofNullable(request.getRerunOf()).orElse(request.getName())
        ));

    LaunchBuilder launchBuilder =
        new LaunchBuilder(existingLaunch).addDescription(request.getDescription())
            .addMode(request.getMode()).addAttributes(request.getAttributes());

    Launch launch = launchBuilder.get();
    launch.setStatus(StatusEnum.IN_PROGRESS);
    launch.setRerun(true);
    ofNullable(request.getUuid()).ifPresent(launch::setUuid);

    return launch;
  }

  @Override
  public String getRerunLaunchUuid(String rerunOf, String launchName, Long projectId) {
    if (StringUtils.hasText(rerunOf)) {
      return launchRepository.findByUuidAndProjectId(rerunOf, projectId)
          .orElseThrow(() -> new ReportPortalException(ErrorType.LAUNCH_NOT_FOUND, rerunOf))
          .getUuid();
    }
    Launch rerunLaunch = launchRepository.findLatestByNameAndProjectId(storedName(launchName), projectId)
        .orElseThrow(() -> new ReportPortalException(
            ErrorType.LAUNCH_NOT_FOUND,
            ofNullable(rerunOf).orElse(rerunOf)));

    return rerunLaunch.getUuid();
  }

  @Override
  public Optional<ItemCreatedRS> handleRootItem(StartTestItemRQ request, Launch launch) {
    final Integer testCaseHash = getTestCaseHash(request, launch);
    final Filter parentItemFilter = getRootItemFilter(launch, testCaseHash, storedName(request.getName()));
    return rerunSearcher.findItem(parentItemFilter).flatMap(testItemRepository::findById)
        .map(it -> updateRootItem(request, launch, it));
  }

  private Integer getTestCaseHash(StartTestItemRQ request, Launch launch) {
    final TestCaseIdEntry testCaseIdEntry = TestItemBuilder.processTestCaseId(request);
    return ofNullable(testCaseIdEntry.getId()).map(id -> testCaseIdEntry.getHash())
        .orElseGet(() -> {
          TestItem newItem = new TestItemBuilder().addStartItemRequest(request).get();
          return testCaseHashGenerator.generate(newItem, Collections.emptyList(),
              launch.getProjectId()
          );
        });
  }

  @Override
  public Optional<ItemCreatedRS> handleChildItem(StartTestItemRQ request, Launch launch,
      String parentUuid) {
    if (!request.isHasStats()) {
      return Optional.empty();
    }

    final Pair<Long, String> pathName = testItemRepository.selectPath(parentUuid)
        .orElseThrow(() -> new ReportPortalException(ErrorType.TEST_ITEM_NOT_FOUND, parentUuid));

    TestItem newItem =
        new TestItemBuilder().addLaunchId(launch.getId()).addStartItemRequest(request)
            .addAttributes(request.getAttributes()).addParentId(pathName.getFirst()).get();

    if (Objects.isNull(newItem.getTestCaseId())) {
      newItem.setTestCaseHash(
          testCaseHashGenerator.generate(newItem, IdentityUtil.getItemTreeIds(pathName.getSecond()),
              launch.getProjectId()
          ));
    }

    final Filter childItemFilter =
        getChildItemFilter(launch, newItem.getTestCaseHash(), pathName.getFirst());

    return rerunSearcher.findItem(childItemFilter).flatMap(testItemRepository::findById)
        .flatMap(foundItem -> {
          if (!foundItem.isHasChildren()) {
            final TestItem parent = testItemRepository.findByUuid(parentUuid).orElseThrow(
                () -> new ReportPortalException(ErrorType.TEST_ITEM_NOT_FOUND, parentUuid));
            parentItemValidators.forEach(v -> v.validate(request, parent));
            return Optional.of(handleRetry(launch, newItem, foundItem, parent));
          }

          if (foundItem.getName().equals(newItem.getName())) {
            return Optional.of(updateRootItem(request, launch, foundItem));
          }

          childItemFilter.withCondition(
              new FilterCondition(Condition.EQUALS, false, newItem.getName(), CRITERIA_NAME));
          return rerunSearcher.findItem(childItemFilter).flatMap(testItemRepository::findById)
              .map(it -> updateRootItem(request, launch, it));
        });
  }

  /**
   * A name with U+0000 is searched as it was stored. Any other name is searched as it was sent.
   */
  private static String storedName(String name) {
    return name == null || name.indexOf('\0') < 0 ? name : DbText.clean(name.trim());
  }

  private Filter getCommonFilter(Long launchId, Integer testCaseHash) {
    return Filter.builder().withTarget(TestItem.class).withCondition(
            new FilterCondition(Condition.EQUALS, false, String.valueOf(launchId), CRITERIA_LAUNCH_ID))
        .withCondition(new FilterCondition(Condition.EQUALS, false, String.valueOf(testCaseHash),
            CRITERIA_TEST_CASE_HASH
        )).build();
  }

  private Filter getRootItemFilter(Launch launch, Integer testCaseHash, String name) {
    return getCommonFilter(launch.getId(), testCaseHash).withCondition(
            new FilterCondition(Condition.EQUALS, false, name, CRITERIA_NAME))
        .withCondition(new FilterCondition(Condition.EXISTS, true, "1", CRITERIA_PARENT_ID));
  }

  private Filter getChildItemFilter(Launch launch, Integer testCaseHash, Long parentId) {
    return getCommonFilter(launch.getId(), testCaseHash).withCondition(
        new FilterCondition(Condition.EQUALS, false, String.valueOf(parentId), CRITERIA_PARENT_ID));
  }

  private ItemCreatedRS handleRetry(Launch launch, TestItem lastTry, TestItem previousTry,
      TestItem treeParent) {
    testItemRepository.save(lastTry);
    lastTry.setPath(treeParent.getPath() + "." + lastTry.getItemId());
    generateUniqueId(launch, lastTry);
    retryHandler.handleRetry(launch, lastTry, previousTry.getUuid());
    return new ItemCreatedRS(lastTry.getUuid(), lastTry.getUniqueId());
  }

  private void generateUniqueId(Launch launch, TestItem item) {
    if (null == item.getUniqueId()) {
      item.setUniqueId(uniqueIdGenerator.generate(item, IdentityUtil.getParentIds(item), launch));
    }
  }

  private ItemCreatedRS updateRootItem(StartTestItemRQ request, Launch launch,
      TestItem foundItem) {
    if (request.getUuid() != null && request.getUuid().equals(foundItem.getUuid())) {
      // This START was already applied (e.g. redelivered message): do not reopen the item again
      return new ItemCreatedRS(foundItem.getUuid(), foundItem.getUniqueId());
    }
    if (StatusEnum.IN_PROGRESS != foundItem.getItemResults().getStatus()
        && !foundItem.isHasChildren()) {
      resetLeafResults(launch, foundItem);
    }
    foundItem = new TestItemBuilder(foundItem).addDescription(request.getDescription())
        .overwriteAttributes(request.getAttributes()).addStatus(StatusEnum.IN_PROGRESS).get();
    ofNullable(request.getUuid()).ifPresent(foundItem::setUuid);
    return new ItemCreatedRS(foundItem.getUuid(), foundItem.getUniqueId());
  }

  /**
   * Removes statistics and issue of a finished leaf item being reopened, so its next finish recomputes them.
   */
  private void resetLeafResults(Launch launch, TestItem foundItem) {
    testItemStatisticsService.deleteItemStatistics(
        new TestItemPathContext(foundItem.getItemId(), foundItem.getLaunchId(),
            foundItem.getPath()));
    ofNullable(foundItem.getItemResults().getIssue()).ifPresent(issue -> {
      issue.setTestItemResults(null);
      issueEntityRepository.delete(issue);
      foundItem.getItemResults().setIssue(null);
      logIndexer.indexItemsRemoveAsync(launch.getProjectId(),
          Collections.singletonList(foundItem.getItemId()));
    });
  }
}
