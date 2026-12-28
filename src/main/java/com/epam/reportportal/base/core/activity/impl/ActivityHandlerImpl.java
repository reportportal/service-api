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

package com.epam.reportportal.base.core.activity.impl;

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ActivityCriteriaConstant.CRITERIA_ACTION;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ActivityCriteriaConstant.CRITERIA_CREATED_AT;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ActivityCriteriaConstant.CRITERIA_DETAILS;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ActivityCriteriaConstant.CRITERIA_OBJECT_ID;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ActivityCriteriaConstant.CRITERIA_OBJECT_TYPE;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ActivityCriteriaConstant.CRITERIA_SUBJECT_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.GeneralCriteriaConstant.CRITERIA_PROJECT_ID;
import static com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule.expect;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.ACCESS_DENIED;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.ACTIVITY_NOT_FOUND;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.LAUNCH_NOT_FOUND;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.TEST_ITEM_NOT_FOUND;

import com.epam.reportportal.base.core.activity.ActivityHandler;
import com.epam.reportportal.base.infrastructure.model.ActivityResource;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.CompositeFilter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.CompositeFilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterTarget;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Queryable;
import com.epam.reportportal.base.infrastructure.persistence.dao.ActivityRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ProjectRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.Activity;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.EventAction;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.EventObject;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.organization.MembershipDetails;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.model.ActivityEventResource;
import com.epam.reportportal.base.ws.converter.PagedResourcesAssembler;
import com.epam.reportportal.base.ws.converter.converters.ActivityConverter;
import com.epam.reportportal.base.ws.converter.converters.ActivityEventConverter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.apache.commons.lang3.BooleanUtils;
import org.jooq.Operator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

/**
 * Default implementation of {@link com.epam.reportportal.base.core.activity.ActivityHandler} that queries the activity
 * store.
 *
 * @author Ihar Kahadouski
 */
@Service
public class ActivityHandlerImpl implements ActivityHandler {

  private final ActivityRepository activityRepository;
  private final TestItemRepository testItemRepository;
  private final LaunchRepository launchRepository;
  private final ProjectRepository projectRepository;

  @Autowired
  public ActivityHandlerImpl(ActivityRepository activityRepository, TestItemRepository testItemRepository,
      LaunchRepository launchRepository, ProjectRepository projectRepository) {
    this.activityRepository = activityRepository;
    this.testItemRepository = testItemRepository;
    this.launchRepository = launchRepository;
    this.projectRepository = projectRepository;
  }

  @Override
  public Iterable<ActivityResource> getActivitiesHistory(MembershipDetails membershipDetails, Filter filter,
      Queryable predefinedFilter, Pageable pageable) {

    expect(projectRepository.existsById(membershipDetails.getProjectId()), BooleanUtils::isTrue)
        .verify(NOT_FOUND, "Project " + membershipDetails.getProjectId());

    FilterCondition projectCondition = FilterCondition.builder()
        .eq(CRITERIA_PROJECT_ID, String.valueOf(membershipDetails.getProjectId()))
        .build();
    Page<Activity> page = activityRepository.findByFilter(new CompositeFilter(Operator.AND,
        filter.withCondition(projectCondition),
        predefinedFilter
    ), pageable);
    return PagedResourcesAssembler.pageConverter(ActivityConverter.TO_RESOURCE).apply(page);
  }

  @Override
  public ActivityResource getActivity(MembershipDetails membershipDetails, Long activityId) {
    Activity activity = activityRepository.findById(activityId)
        .orElseThrow(() -> new ReportPortalException(ACTIVITY_NOT_FOUND, activityId));
    expect(membershipDetails.getProjectId(), Predicate.isEqual(activity.getProjectId())).verify(ACCESS_DENIED,
        Suppliers.formattedSupplier("Activity with id '{}' is not under project with id '{}'",
            activityId,
            membershipDetails.getProjectId()
        )
    );
    return ActivityConverter.TO_RESOURCE.apply(activity);
  }

  @Override
  public com.epam.reportportal.base.model.Page<ActivityEventResource> getItemActivities(
      MembershipDetails membershipDetails, Long itemId, Filter filter,
      Pageable pageable) {
    TestItem testItem = testItemRepository.findById(itemId)
        .orElseThrow(() -> new ReportPortalException(TEST_ITEM_NOT_FOUND, itemId));
    Launch launch = launchRepository.findById(testItem.getLaunchId())
        .orElseThrow(() -> new ReportPortalException(LAUNCH_NOT_FOUND, testItem.getLaunchId()));
    expect(membershipDetails.getProjectId(), Predicate.isEqual(launch.getProjectId())).verify(ACCESS_DENIED,
        Suppliers.formattedSupplier("Test item with id '{}' is not under project with id '{}'",
            itemId,
            membershipDetails.getProjectId()
        )
    );

    Sort sortByCreationDateDesc = Sort.by(Sort.Direction.DESC, CRITERIA_CREATED_AT);

    Filter patternActivityFilter = buildPatternMatchedActivityFilter(filter.getTarget(),
        itemId
    ).withConditions(filter.getFilterConditions());

    filter.withCondition(
            FilterCondition.builder().eq(CRITERIA_OBJECT_ID, String.valueOf(itemId)).build())
        .withCondition(FilterCondition.builder()
            .withSearchCriteria(CRITERIA_OBJECT_TYPE)
            .withCondition(Condition.IN)
            .withValue(EventObject.ITEM_ISSUE.toString())
            .build());

    Page<Activity> page = activityRepository.findByFilter(
        new CompositeFilter(Operator.OR, filter, patternActivityFilter),
        PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sortByCreationDateDesc)
    );
    return PagedResourcesAssembler.pageConverter(ActivityEventConverter.TO_RESOURCE).apply(page);
  }

  @Override
  public Iterable<ActivityResource> getItemActivities(
      MembershipDetails membershipDetails, Filter filter, Pageable pageable) {
    expect(projectRepository.existsById(membershipDetails.getProjectId()),
        BooleanUtils::isTrue)
        .verify(NOT_FOUND, "Project " + membershipDetails.getProjectId());
    filter.withCondition(FilterCondition.builder()
        .eq(CRITERIA_PROJECT_ID, String.valueOf(membershipDetails.getProjectId())).build());
    return PagedResourcesAssembler.pageConverter(ActivityConverter.TO_RESOURCE)
        .apply(activityRepository.findByFilter(filter, pageable));
  }

  @Override
  public com.epam.reportportal.base.model.Page<ActivityEventResource> getTestCaseActivities(
      MembershipDetails membershipDetails,
      Long testCaseId,
      Filter filter,
      Queryable predefinedFilter,
      Pageable pageable) {

    expect(projectRepository.existsById(membershipDetails.getProjectId()), BooleanUtils::isTrue)
        .verify(NOT_FOUND, "Project " + membershipDetails.getProjectId());

    var sortByCreationDateDesc = Sort.by(Sort.Direction.DESC, CRITERIA_CREATED_AT);
    Filter testCaseActivityFilter = expandTestCaseActivityDetailsSearch(filter);

    testCaseActivityFilter
        .withCondition(FilterCondition.builder()
            .eq(CRITERIA_OBJECT_ID, String.valueOf(testCaseId)).build())
        .withCondition(FilterCondition.builder()
            .withSearchCriteria(CRITERIA_OBJECT_TYPE)
            .withCondition(Condition.EQUALS)
            .withValue(EventObject.TMS_TEST_CASE.toString())
            .build())
        .withCondition(FilterCondition.builder()
            .eq(CRITERIA_PROJECT_ID, String.valueOf(membershipDetails.getProjectId()))
            .build());

    var page = activityRepository.findByFilter(
        new CompositeFilter(Operator.AND, testCaseActivityFilter, predefinedFilter),
        PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sortByCreationDateDesc)
    );

    return PagedResourcesAssembler.pageConverter(ActivityEventConverter.TO_RESOURCE).apply(page);
  }

  /**
   * Expands History of Actions {@code filter.cnt.details} filtering to {@code (details OR subjectName)}.
   * Outer filtering remains AND-bound.
   *
   * @param filter source filter
   * @return filter with expanded details search conditions
   */
  private Filter expandTestCaseActivityDetailsSearch(Filter filter) {
    List<ConvertibleCondition> conditions = new ArrayList<>();
    for (ConvertibleCondition condition : filter.getFilterConditions()) {
      if (condition instanceof FilterCondition filterCondition
          && CRITERIA_DETAILS.equals(filterCondition.getSearchCriteria())
          && Condition.CONTAINS.equals(filterCondition.getCondition())) {
        FilterCondition subjectNameCondition = FilterCondition.builder()
            .withSearchCriteria(CRITERIA_SUBJECT_NAME)
            .withCondition(Condition.CONTAINS)
            .withNegative(filterCondition.isNegative())
            .withValue(filterCondition.getValue())
            .withOperator(filterCondition.isNegative() ? Operator.AND : Operator.OR)
            .build();
        conditions.add(new CompositeFilterCondition(List.of(filterCondition, subjectNameCondition),
            filterCondition.getOperator()));
      } else {
        conditions.add(condition);
      }
    }
    return new Filter(filter.getTarget().getClazz(), conditions);
  }

  /**
   * Build {@link Filter} to search for {@link Activity} with {@link EventObject#PATTERN} entity and
   * {@link EventAction#MATCH}, {@link EventObject#PATTERN}  action conditions of the {@link TestItem} with provided
   * 'itemId'
   *
   * @param filterTarget {@link FilterTarget}
   * @param itemId       {@link TestItem} id to search for
   * @return {@link Filter} with {@link EventAction#MATCH}, {@link EventObject#PATTERN} search conditions
   */
  private Filter buildPatternMatchedActivityFilter(FilterTarget filterTarget, Long itemId) {
    return Filter.builder()
        .withTarget(filterTarget.getClazz())
        .withCondition(FilterCondition.builder()
            .eq(CRITERIA_OBJECT_ID, String.valueOf(itemId))
            .build())
        .withCondition(FilterCondition.builder()
            .eq(CRITERIA_OBJECT_TYPE, EventObject.PATTERN.toString())
            .build())
        .withCondition(FilterCondition.builder()
            .eq(CRITERIA_ACTION, EventAction.MATCH.toString())
            .build())
        .build();
  }
}
