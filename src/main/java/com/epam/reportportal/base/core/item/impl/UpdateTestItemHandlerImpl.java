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
import static com.epam.reportportal.base.infrastructure.persistence.commons.Predicates.not;
import static com.epam.reportportal.base.infrastructure.persistence.commons.Predicates.notNull;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers.formattedSupplier;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.ACCESS_DENIED;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.FAILED_TEST_ITEM_ISSUE_TYPE_DEFINITION;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.INCORRECT_REQUEST;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.TEST_ITEM_NOT_FOUND;
import static com.epam.reportportal.base.util.ItemInfoUtils.extractAttribute;
import static com.epam.reportportal.base.util.ItemInfoUtils.extractAttributeResource;
import static com.epam.reportportal.base.util.Predicates.ITEM_CAN_BE_INDEXED;
import static com.epam.reportportal.base.ws.converter.converters.TestItemConverter.TO_ACTIVITY_RESOURCE;
import static java.lang.Boolean.FALSE;
import static java.lang.Boolean.TRUE;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

import com.epam.reportportal.base.core.analytics.DefectUpdateStatisticsService;
import com.epam.reportportal.base.core.analyzer.auto.impl.AnalyzerUtils;
import com.epam.reportportal.base.core.analyzer.auto.impl.LogIndexerService;
import com.epam.reportportal.base.core.events.domain.ItemIssueTypeDefinedEvent;
import com.epam.reportportal.base.core.events.domain.LinkTicketEvent;
import com.epam.reportportal.base.core.events.domain.item.TestItemStatusChangedEvent;
import com.epam.reportportal.base.core.events.listener.PluginEventRelay;
import com.epam.reportportal.base.core.item.ExternalTicketHandler;
import com.epam.reportportal.base.core.item.TestItemService;
import com.epam.reportportal.base.core.item.UpdateTestItemHandler;
import com.epam.reportportal.base.core.item.impl.status.StatusChangingStrategy;
import com.epam.reportportal.base.core.project.ProjectService;
import com.epam.reportportal.base.core.statistics.TestItemStatisticsService;
import com.epam.reportportal.base.infrastructure.persistence.commons.ReportPortalUser;
import com.epam.reportportal.base.infrastructure.persistence.dao.IssueEntityRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ItemLaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ItemLaunchRepository.ItemLaunch;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.ItemAttribute;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemIssueGroup;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemTypeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItemResults;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueEntity;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.issue.IssueType;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.OrganizationRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.Project;
import com.epam.reportportal.base.infrastructure.persistence.entity.project.ProjectRole;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRuleViolationException;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.activity.TestItemActivityResource;
import com.epam.reportportal.base.model.issue.DefineIssueRQ;
import com.epam.reportportal.base.model.issue.IssueDefinition;
import com.epam.reportportal.base.model.item.ExternalIssueRQ;
import com.epam.reportportal.base.model.item.LinkExternalIssueRQ;
import com.epam.reportportal.base.model.item.UnlinkExternalIssueRQ;
import com.epam.reportportal.base.model.item.UpdateTestItemRQ;
import com.epam.reportportal.base.reporting.BulkInfoUpdateRQ;
import com.epam.reportportal.base.reporting.Issue;
import com.epam.reportportal.base.reporting.OperationCompletionRS;
import com.epam.reportportal.base.util.ItemInfoUtils;
import com.epam.reportportal.base.ws.converter.builders.IssueEntityBuilder;
import com.epam.reportportal.base.ws.converter.builders.TestItemBuilder;
import com.epam.reportportal.base.ws.converter.converters.AttributeConverter;
import com.epam.reportportal.base.ws.converter.converters.IssueConverter;
import com.epam.reportportal.extension.event.TestItemTicketsChangedEvent;
import com.google.common.collect.Lists;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.Strings;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Default implementation of {@link UpdateTestItemHandler}
 *
 * @author Pavel Bortnik
 */
@RequiredArgsConstructor
@Service
public class UpdateTestItemHandlerImpl implements UpdateTestItemHandler {

  public static final String INITIAL_STATUS_ATTRIBUTE_KEY = "initialStatus";
  private static final String MANUALLY_CHANGED_STATUS_ATTRIBUTE_KEY = "manually";
  private static final boolean IS_AUTO_ANALYZED = false;
  private static final int LOAD_BATCH_SIZE = 300;

  private final TestItemService testItemService;

  private final ProjectRepository projectRepository;

  private final TestItemRepository testItemRepository;

  private final ExternalTicketHandler externalTicketHandler;

  private final IssueTypeHandler issueTypeHandler;

  private final ApplicationEventPublisher eventPublisher;

  private final LogIndexerService logIndexerService;

  private final IssueEntityRepository issueEntityRepository;

  private final Map<StatusEnum, StatusChangingStrategy> statusChangingStrategyMapping;

  private final DefectUpdateStatisticsService defectUpdateStatisticsService;

  private final ProjectService projectService;

  private final TestItemStatisticsService testItemStatisticsService;

  private final ItemLaunchRepository itemLaunchRepository;

  @Override
  public List<Issue> defineTestItemsIssues(MembershipDetails membershipDetails,
      DefineIssueRQ defineIssue, ReportPortalUser user) {
    Project project = projectRepository.findById(membershipDetails.getProjectId()).orElseThrow(
        () -> new ReportPortalException(NOT_FOUND, "Project " + membershipDetails.getProjectId()));

    List<IssueDefinition> definitions = defineIssue.getIssues();
    expect(CollectionUtils.isEmpty(definitions), equalTo(false)).verify(
        FAILED_TEST_ITEM_ISSUE_TYPE_DEFINITION);
    List<Issue> updated = new ArrayList<>(defineIssue.getIssues().size());
    List<ItemIssueTypeDefinedEvent> events = new ArrayList<>();
    List<PluginEventRelay.AfterCommit> ticketEvents = new ArrayList<>();
    List<TestItem> itemsForIndexUpdate = new ArrayList<>();
    List<Long> itemsForIndexRemove = new ArrayList<>();
    Map<Long, TestItem> testItemsById = new HashMap<>();
    Map<String, IssueType> issueTypesByLocator = new HashMap<>();
    List<String> errors = new ArrayList<>();

    // save data for analytics; it asks the message broker over HTTP, so it must not run under the locks
    defectUpdateStatisticsService.saveUserAnalyzedDefectStatistics(definitions.size(),
        membershipDetails.getProjectId());

    List<Long> itemIds = definitions.stream().map(IssueDefinition::getId).toList();
    lockLaunches(itemIds, membershipDetails, user);
    // one query for all items, the loop below takes them from the session
    testItemRepository.findAllById(itemIds);

    definitions.forEach(issueDefinition -> {
      try {
        TestItem testItem = testItemRepository.findById(issueDefinition.getId())
            .orElseThrow(() -> new BusinessRuleViolationException(formattedSupplier(
                "Cannot update issue type for test item '{}', cause it is not found.",
                issueDefinition.getId()
            ).get()));

        validate(membershipDetails, user, testItem);
        verifyTestItem(testItem, issueDefinition.getId());
        testItemsById.put(testItem.getItemId(), testItem);
      } catch (BusinessRuleViolationException e) {
        errors.add(e.getMessage());
      }
    });
    expect(errors.isEmpty(), equalTo(TRUE)).verify(
        FAILED_TEST_ITEM_ISSUE_TYPE_DEFINITION, errors.toString());

    definitions.forEach(issueDefinition -> {
      TestItem testItem = testItemsById.get(issueDefinition.getId());
      TestItemActivityResource before =
          TO_ACTIVITY_RESOURCE.apply(testItem, membershipDetails.getProjectId());
      IssueType oldIssue = testItem.getItemResults().getIssue().getIssueType();
      List<Issue.ExternalSystemIssue> ticketsBefore = linkedTickets(testItem);

      Issue issue = issueDefinition.getIssue();
      IssueType issueType = issueTypesByLocator.computeIfAbsent(issue.getIssueType(),
          locator -> issueTypeHandler.defineIssueType(membershipDetails.getProjectId(), locator));

      IssueEntity issueEntity =
          new IssueEntityBuilder(testItem.getItemResults().getIssue()).addIssueType(issueType)
              .addDescription(issue.getComment()).addIgnoreFlag(issue.isIgnoreAnalyzer())
              .addAutoAnalyzedFlag(issue.isAutoAnalyzed()).get();

      externalTicketHandler.updateLinking(
          user.getUsername(), issueEntity, issueDefinition.getIssue().getExternalSystemIssues());

      testItem.getItemResults().setIssue(issueEntity);
      issueEntity.setTestItemResults(testItem.getItemResults());
      testItem.setAnalysisOwnerId(user.getUserId());

      testItemRepository.save(testItem);
      ticketsChangedEvent(testItem, ticketsBefore, membershipDetails, user).ifPresent(ticketEvents::add);

      if (ITEM_CAN_BE_INDEXED.test(testItem)) {
        itemsForIndexUpdate.add(testItem);
      } else {
        itemsForIndexRemove.add(testItem.getItemId());
      }

      updated.add(IssueConverter.TO_MODEL.apply(issueEntity));

      testItemStatisticsService.changeDefectStatistics(testItem, oldIssue, issueType);

      TestItemActivityResource after =
          TO_ACTIVITY_RESOURCE.apply(testItem, membershipDetails.getProjectId());

      events.add(
          new ItemIssueTypeDefinedEvent(before, after, user.getUserId(), user.getUsername(),
              membershipDetails.getOrgId()));
    });

    if (CollectionUtils.isNotEmpty(itemsForIndexUpdate)) {
      logIndexerService.indexDefectsUpdate(project.getId(), AnalyzerUtils.getAnalyzerConfig(project),
          itemsForIndexUpdate, IS_AUTO_ANALYZED);
    }
    if (CollectionUtils.isNotEmpty(itemsForIndexRemove)) {
      logIndexerService.indexItemsRemoveAsync(project.getId(), itemsForIndexRemove);
    }

    events.forEach(eventPublisher::publishEvent);
    ticketEvents.forEach(eventPublisher::publishEvent);
    return updated;
  }


  @Override
  public OperationCompletionRS updateTestItem(MembershipDetails membershipDetails,
      Long itemId, UpdateTestItemRQ rq, ReportPortalUser user) {
    TestItem testItem = testItemRepository.findById(itemId)
        .orElseThrow(() -> new ReportPortalException(ErrorType.TEST_ITEM_NOT_FOUND, itemId));

    validate(membershipDetails, user, testItem);

    Optional<StatusEnum> providedStatus = StatusEnum.fromValue(rq.getStatus());
    if (providedStatus.isPresent() && !providedStatus.get()
        .equals(testItem.getItemResults().getStatus())) {
      expect(testItem.isHasChildren() && !testItem.getType().sameLevel(TestItemTypeEnum.STEP),
          equalTo(FALSE)
      ).verify(INCORRECT_REQUEST, "Unable to change status on test item with children");
      checkInitialStatusAttribute(testItem, rq);
      StatusChangingStrategy strategy = statusChangingStrategyMapping.get(providedStatus.get());

      expect(strategy, notNull()).verify(INCORRECT_REQUEST,
          formattedSupplier("Actual status: '{}' cannot be changed to '{}'.",
              testItem.getItemResults().getStatus(), providedStatus.get()
          )
      );
      TestItemActivityResource before =
          TO_ACTIVITY_RESOURCE.apply(testItem, membershipDetails.getProjectId());
      strategy.changeStatus(testItem, providedStatus.get(), user, true);
      testItem.setAnalysisOwnerId(user.getUserId());

      eventPublisher.publishEvent(new TestItemStatusChangedEvent(before,
          TO_ACTIVITY_RESOURCE.apply(testItem, membershipDetails.getProjectId()), user.getUserId(),
          user.getUsername(), membershipDetails.getOrgId()
      ));
    }
    testItem = new TestItemBuilder(testItem).overwriteAttributes(rq.getAttributes())
        .addDescription(rq.getDescription()).get();
    testItemRepository.save(testItem);

    return COMPOSE_UPDATE_RESPONSE.apply(itemId);
  }

  @Override
  public TestItem updateTestItem(MembershipDetails membershipDetails, TestItem testItem,
      UpdateTestItemRQ rq, ReportPortalUser user) {
    validate(membershipDetails, user, testItem);

    var providedStatus = StatusEnum.fromValue(rq.getStatus());
    if (providedStatus.isPresent() && !providedStatus.get()
        .equals(testItem.getItemResults().getStatus())) {
      expect(testItem.isHasChildren()
          && !testItem.getType().sameLevel(TestItemTypeEnum.STEP), equalTo(FALSE)
      ).verify(INCORRECT_REQUEST, "Unable to change status on test item with children");

      checkInitialStatusAttribute(testItem, rq);

      var strategy = statusChangingStrategyMapping.get(providedStatus.get());

      expect(strategy, notNull()).verify(INCORRECT_REQUEST,
          formattedSupplier("Actual status: '{}' cannot be changed to '{}'.",
              testItem.getItemResults().getStatus(), providedStatus.get()
          )
      );
      var before = TO_ACTIVITY_RESOURCE.apply(testItem, membershipDetails.getProjectId());
      strategy.changeStatus(testItem, providedStatus.get(), user, true);
      testItem.setAnalysisOwnerId(user.getUserId());

      eventPublisher.publishEvent(new TestItemStatusChangedEvent(before,
          TO_ACTIVITY_RESOURCE.apply(testItem, membershipDetails.getProjectId()), user.getUserId(),
          user.getUsername(), membershipDetails.getOrgId()
      ));
    }
    testItem = new TestItemBuilder(testItem).overwriteAttributes(rq.getAttributes())
        .addDescription(rq.getDescription()).get();
    return testItemRepository.save(testItem);
  }

  @Override
  public List<OperationCompletionRS> processExternalIssues(ExternalIssueRQ request,
      MembershipDetails membershipDetails, ReportPortalUser user) {
    List<String> errors = new ArrayList<>();

    lockLaunches(request.getTestItemIds(), membershipDetails, user);
    List<TestItem> testItems = testItemRepository.findAllById(request.getTestItemIds());
    testItems.forEach(testItem -> validate(membershipDetails, user, testItem));

    testItems.forEach(testItem -> {
      try {
        verifyTestItem(testItem, testItem.getItemId());
      } catch (Exception e) {
        errors.add(e.getMessage());
      }
    });
    expect(errors.isEmpty(), equalTo(TRUE)).verify(
        FAILED_TEST_ITEM_ISSUE_TYPE_DEFINITION, errors.toString());

    List<TestItemActivityResource> before =
        testItems.stream()
            .map(it -> TO_ACTIVITY_RESOURCE.apply(it, membershipDetails.getProjectId()))
            .toList();

    Map<Long, List<Issue.ExternalSystemIssue>> ticketsBefore = testItems.stream()
        .collect(toMap(TestItem::getItemId, UpdateTestItemHandlerImpl::linkedTickets));

    if (LinkExternalIssueRQ.class.equals(request.getClass())) {
      LinkExternalIssueRQ linkRequest = (LinkExternalIssueRQ) request;
      externalTicketHandler.linkExternalTickets(user.getUsername(),
          testItems.stream().map(it -> it.getItemResults().getIssue()).collect(Collectors.toList()),
          linkRequest.getIssues()
      );
      testItems.forEach(testItem -> testItem.setAnalysisOwnerId(user.getUserId()));
    }

    if (UnlinkExternalIssueRQ.class.equals(request.getClass())) {
      externalTicketHandler.unlinkExternalTickets(testItems, (UnlinkExternalIssueRQ) request);
    }
    testItemRepository.saveAll(testItems);
    List<TestItemActivityResource> after =
        testItems.stream()
            .map(it -> TO_ACTIVITY_RESOURCE.apply(it, membershipDetails.getProjectId()))
            .toList();

    before.forEach(it -> eventPublisher.publishEvent(new LinkTicketEvent(it,
        after.stream().filter(t -> t.getId().equals(it.getId())).findFirst().get(),
        user.getUserId(), user.getUsername(), membershipDetails.getOrgId()
    )));
    testItems.forEach(it -> ticketsChangedEvent(it, ticketsBefore.get(it.getItemId()), membershipDetails, user)
        .ifPresent(eventPublisher::publishEvent));
    return testItems.stream().map(TestItem::getItemId).map(COMPOSE_UPDATE_RESPONSE)
        .collect(toList());
  }

  private static List<Issue.ExternalSystemIssue> linkedTickets(TestItem item) {
    return Optional.ofNullable(item.getItemResults()).map(TestItemResults::getIssue)
        .map(IssueEntity::getTickets).stream().flatMap(Collection::stream)
        .map(IssueConverter.TO_MODEL_EXTERNAL).toList();
  }

  /**
   * Builds the plugin event for the tickets a user linked to or unlinked from the item, if there are any.
   */
  private static Optional<PluginEventRelay.AfterCommit> ticketsChangedEvent(TestItem item,
      List<Issue.ExternalSystemIssue> ticketsBefore, MembershipDetails membershipDetails,
      ReportPortalUser user) {
    List<Issue.ExternalSystemIssue> ticketsAfter = linkedTickets(item);
    List<Issue.ExternalSystemIssue> linked = without(ticketsAfter, ticketsBefore);
    List<Issue.ExternalSystemIssue> unlinked = without(ticketsBefore, ticketsAfter);
    if (linked.isEmpty() && unlinked.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new PluginEventRelay.AfterCommit(
        new TestItemTicketsChangedEvent(user.getUserId(), user.getUsername(),
            membershipDetails.getOrgId(), membershipDetails.getProjectId(), item.getLaunchId(),
            item.getItemId(), item.getUuid(), linked, unlinked)));
  }

  private static List<Issue.ExternalSystemIssue> without(List<Issue.ExternalSystemIssue> tickets,
      List<Issue.ExternalSystemIssue> excluded) {
    Set<List<String>> excludedKeys = excluded.stream().map(UpdateTestItemHandlerImpl::ticketKey)
        .collect(toSet());
    return tickets.stream().filter(it -> !excludedKeys.contains(ticketKey(it))).toList();
  }

  private static List<String> ticketKey(Issue.ExternalSystemIssue ticket) {
    return Arrays.asList(ticket.getTicketId(), ticket.getBtsUrl(), ticket.getBtsProject());
  }

  private static final Function<Long, OperationCompletionRS> COMPOSE_UPDATE_RESPONSE = it -> {
    String message = formattedSupplier("TestItem with ID = '{}' successfully updated.", it).get();
    return new OperationCompletionRS(message);
  };

  private void checkInitialStatusAttribute(TestItem item, UpdateTestItemRQ request) {
    Runnable addInitialStatusAttribute = () -> {
      ItemAttribute initialStatusAttribute = new ItemAttribute(INITIAL_STATUS_ATTRIBUTE_KEY,
          item.getItemResults().getStatus().getExecutionCounterField(), true
      );
      initialStatusAttribute.setTestItem(item);
      item.getAttributes().add(initialStatusAttribute);
    };

    Consumer<ItemAttribute> removeManuallyStatusAttributeIfSameAsInitial =
        statusAttribute -> extractAttributeResource(request.getAttributes(),
            MANUALLY_CHANGED_STATUS_ATTRIBUTE_KEY
        ).filter(it -> it.getValue().equalsIgnoreCase(statusAttribute.getValue()))
            .ifPresent(it -> request.getAttributes().remove(it));

    extractAttribute(item.getAttributes(), INITIAL_STATUS_ATTRIBUTE_KEY).ifPresentOrElse(
        removeManuallyStatusAttributeIfSameAsInitial, addInitialStatusAttribute);
  }

  @Override
  public void resetItemsIssue(List<Long> itemIds, Long projectId, Long userId, String userLogin) {
    var project = projectService.findProjectById(projectId);
    // the locks go before the items are read, see lockLaunches
    testItemStatisticsService.acquireAdvisoryLocks(
        itemLaunchRepository.findLaunches(itemIds).stream().map(ItemLaunch::launchId).toList());
    // a launch may have more items than a statement can have parameters
    Lists.partition(itemIds, LOAD_BATCH_SIZE).forEach(testItemRepository::findAllById);
    itemIds.forEach(itemId -> {
      TestItem item = testItemRepository.findById(itemId)
          .orElseThrow(() -> new ReportPortalException(TEST_ITEM_NOT_FOUND, itemId));
      if (item.getItemResults().getIssue() == null) {
        // the item was selected before the lock and has become passed since then: nothing to reset
        return;
      }
      IssueType beforeIssue = item.getItemResults().getIssue().getIssueType();
      TestItemActivityResource before = TO_ACTIVITY_RESOURCE.apply(item, projectId);

      IssueType issueType = issueTypeHandler.defineIssueType(projectId,
          TestItemIssueGroup.TO_INVESTIGATE.getLocator()
      );
      IssueEntity issueEntity = new IssueEntityBuilder(issueEntityRepository.findById(itemId)
          .orElseThrow(() -> new ReportPortalException(ErrorType.ISSUE_TYPE_NOT_FOUND, itemId
          ))).addIssueType(issueType).addAutoAnalyzedFlag(false).get();
      issueEntityRepository.save(issueEntity);
      item.getItemResults().setIssue(issueEntity);
      testItemStatisticsService.changeDefectStatistics(item, beforeIssue, issueType);

      TestItemActivityResource after = TO_ACTIVITY_RESOURCE.apply(item, projectId);
      if (!Strings.CI.equals(before.getIssueTypeLongName(), after.getIssueTypeLongName())) {
        ItemIssueTypeDefinedEvent event = new ItemIssueTypeDefinedEvent(before, after, userId, userLogin,
            project.getOrganizationId());
        eventPublisher.publishEvent(event);
      }
    });
  }

  @Override
  public OperationCompletionRS bulkInfoUpdate(BulkInfoUpdateRQ bulkUpdateRq,
      MembershipDetails membershipDetails, ReportPortalUser user) {
    expect(projectRepository.existsById(membershipDetails.getProjectId()), equalTo(TRUE)).verify(
        NOT_FOUND, membershipDetails.getProjectId());

    List<TestItem> items = testItemRepository.findAllById(bulkUpdateRq.getIds());
    items.forEach(
        it -> {
          validate(membershipDetails, user, it);
          ItemInfoUtils.updateDescription(bulkUpdateRq.getDescription(), it.getDescription())
              .ifPresent(it::setDescription);
        });

    bulkUpdateRq.getAttributes().forEach(it -> {
      switch (it.getAction()) {
        case DELETE: {
          items.forEach(item -> {
            ItemAttribute toDelete =
                ItemInfoUtils.findAttributeByResource(item.getAttributes(), it.getFrom());
            item.getAttributes().remove(toDelete);
          });
          break;
        }
        case UPDATE: {
          items.forEach(item -> ItemInfoUtils.updateAttribute(item.getAttributes(), it));
          break;
        }
        case CREATE: {
          items.stream()
              .filter(item -> ItemInfoUtils.containsAttribute(item.getAttributes(), it.getTo()))
              .forEach(item -> {
                ItemAttribute itemAttribute =
                    AttributeConverter.FROM_RESOURCE.apply(it.getTo());
                itemAttribute.setTestItem(item);
                item.getAttributes().add(itemAttribute);
              });
          break;
        }
      }
    });

    return new OperationCompletionRS("Attributes successfully updated");
  }

  /**
   * Takes the locks of the launches of the items. It must run before the items are loaded: an edit that waited for
   * another one then reads what the other one has stored, moves the counters from that type, and holds no item row
   * while it waits.
   * <p>
   * The access to the items is checked after they are loaded. Until then only launches of the current project are
   * locked, so that a request cannot stop the reporting into a launch of another project. An administrator may edit
   * items of any project.
   */
  private void lockLaunches(Collection<Long> itemIds, MembershipDetails membershipDetails, ReportPortalUser user) {
    testItemStatisticsService.acquireAdvisoryLocks(itemLaunchRepository.findLaunches(itemIds).stream()
        .filter(launch -> user.getUserRole() == UserRole.ADMINISTRATOR
            || launch.projectId().equals(membershipDetails.getProjectId()))
        .map(ItemLaunch::launchId)
        .toList());
  }

  /**
   * Validates test item access ability.
   *
   * @param membershipDetails Membership details
   * @param user              User
   * @param testItem          Test Item
   */
  private void validate(MembershipDetails membershipDetails, ReportPortalUser user,
      TestItem testItem) {
    Launch launch = testItemService.getEffectiveLaunch(testItem);
    if (user.getUserRole() != UserRole.ADMINISTRATOR) {
      expect(launch.getProjectId(), equalTo(membershipDetails.getProjectId())).verify(ACCESS_DENIED,
          "Launch is not under the specified project."
      );

      if (membershipDetails.getOrgRole().lowerThan(OrganizationRole.MANAGER)
          && membershipDetails.getProjectRole().equals(ProjectRole.VIEWER)) {
        expect(user.getUserId(), Predicate.isEqual(launch.getUserId())).verify(
            ACCESS_DENIED, "You are not a launch owner.");
      }
    }
  }

  /**
   * Complex of domain verification for test item. Verifies that test item domain object could be processed correctly.
   *
   * @param id - test item id
   * @throws BusinessRuleViolationException when business rule violation
   */
  private void verifyTestItem(TestItem item, Long id) throws BusinessRuleViolationException {
    expect(item.getItemResults(), notNull(),
        formattedSupplier("Test item results were not found for test item with id = '{}",
            item.getItemId()
        )
    ).verify();

    expect(item.getRetryOf(), equalTo(null),
        formattedSupplier("Test item = {} is a retry", item.getItemId())).verify();

    expect(item.getLaunchId(), notNull(),
        formattedSupplier("Test item = {} is a retry", item.getItemId())).verify();

    expect(item.getItemResults().getStatus(),
        not(status -> Stream.of(StatusEnum.values()).filter(StatusEnum::isPositive)
            .anyMatch(s -> s == status)), formattedSupplier(
            "Issue status update cannot be applied on {} test items, cause it is not allowed.",
            item.getItemResults().getStatus()
        )
    ).verify();

    expect(item.isHasChildren(), equalTo(FALSE), formattedSupplier(
        "It is not allowed to update issue type for items with descendants. Test item '{}' has descendants.",
        id
    )).verify();

    expect(item.getItemResults().getIssue(), notNull(), formattedSupplier(
        "Cannot update issue type for test item '{}', cause there is no info about actual issue type value.",
        id
    )).verify();

    expect(item.getItemResults().getIssue().getIssueType(), notNull(), formattedSupplier(
        "Cannot update issue type for test item {}, cause it's actual issue type value is not provided.",
        id
    )).verify();
  }
}
