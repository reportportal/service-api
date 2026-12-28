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

package com.epam.reportportal.base.core.filter.predefined;

import static com.epam.reportportal.base.core.filter.predefined.PredefinedFilterType.ACTIVITIES;
import static com.epam.reportportal.base.core.filter.predefined.PredefinedFilterType.COLLAPSED;
import static com.epam.reportportal.base.core.filter.predefined.PredefinedFilterType.TEST_CASE_ACTIVITIES;
import static com.epam.reportportal.base.core.filter.predefined.PredefinedFilterType.USERS;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ActivityCriteriaConstant.CRITERIA_DETAILS;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ActivityCriteriaConstant.CRITERIA_EVENT_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ActivityCriteriaConstant.CRITERIA_OBJECT_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ActivityCriteriaConstant.CRITERIA_OBJECT_TYPE;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ActivityCriteriaConstant.CRITERIA_SUBJECT_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.ActivityCriteriaConstant.CRITERIA_SUBJECT_TYPE;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.TestItemCriteriaConstant.CRITERIA_ISSUE_TYPE;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.TestItemCriteriaConstant.CRITERIA_STATUS;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.TestItemCriteriaConstant.CRITERIA_TYPE;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.UserCriteriaConstant.CRITERIA_EMAIL;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.UserCriteriaConstant.CRITERIA_FULL_NAME;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.UserCriteriaConstant.CRITERIA_USER;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Queryable;
import com.epam.reportportal.base.infrastructure.persistence.entity.activity.Activity;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.TestItemTypeEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.user.User;
import com.google.common.collect.ImmutableMap;
import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;
import org.jooq.Operator;

/**
 * Holder for predefined quires
 *
 * @author Andrei Varabyeu
 */
public final class PredefinedFilters {

  private PredefinedFilters() {
    //no instance required
  }

  public static final Collection<TestItemTypeEnum> HAS_METHOD_OR_CLASS = Arrays.stream(
      TestItemTypeEnum.values()).filter(it -> {
    String name = it.name();
    return name.contains("METHOD") || name.contains("CLASS");
  }).collect(Collectors.toList());

  //@formatter:off
  private static final Map<PredefinedFilterType, PredefinedFilterBuilder> FILTERS = ImmutableMap.<PredefinedFilterType, PredefinedFilterBuilder>builder()
      .put(COLLAPSED, new PredefinedFilterBuilder() {
        @Override
        public Queryable build(String[] params) {
          return Filter.builder()
              .withTarget(TestItem.class)
              .withCondition(new FilterCondition(Operator.OR, Condition.EQUALS, false,
                  StatusEnum.FAILED.name(), CRITERIA_STATUS))
              .withCondition(new FilterCondition(Operator.OR, Condition.IN, true,
                  HAS_METHOD_OR_CLASS.stream().map(Enum::name).collect(Collectors.joining(",")),
                  CRITERIA_TYPE))
              .withCondition(new FilterCondition(Operator.OR, Condition.EXISTS, false, "true",
                  CRITERIA_ISSUE_TYPE))
              .build();
        }
      })
      .put(USERS, new PredefinedFilterBuilder() {
        @Override
        public Queryable build(String[] params) {
          return Filter.builder()
              .withTarget(User.class)
              .withCondition(new FilterCondition(Operator.OR, Condition.CONTAINS, false, params[0],
                  CRITERIA_USER))
              .withCondition(new FilterCondition(Operator.OR, Condition.CONTAINS, false, params[0],
                  CRITERIA_FULL_NAME))
              .withCondition(new FilterCondition(Operator.OR, Condition.CONTAINS, false, params[0],
                  CRITERIA_EMAIL))
              .build();
        }
      })
      .put(ACTIVITIES, new PredefinedFilterBuilder() {
        @Override
        public Queryable build(String[] params) {
          return Filter.builder().withTarget(Activity.class)
              .withCondition(new FilterCondition(Operator.OR, Condition.CONTAINS, false, normalizeSpaceSensitiveValue(params[0]),
                  CRITERIA_EVENT_NAME))
              .withCondition(new FilterCondition(Operator.OR, Condition.CONTAINS, false, params[0],
                  CRITERIA_SUBJECT_TYPE))
              .withCondition(new FilterCondition(Operator.OR, Condition.CONTAINS, false, params[0],
                  CRITERIA_SUBJECT_NAME))
              .withCondition(new FilterCondition(Operator.OR, Condition.CONTAINS, false, normalizeSpaceSensitiveValue(params[0]),
                  CRITERIA_OBJECT_TYPE))
              .withCondition(new FilterCondition(Operator.OR, Condition.CONTAINS, false, params[0],
                  CRITERIA_OBJECT_NAME))
              .build();

        }
      })
      .put(TEST_CASE_ACTIVITIES, new PredefinedFilterBuilder() {
        @Override
        public Queryable build(String[] params) {
          // The request value is split by comma, while a search term may contain commas itself
          String term = String.join(",", params);
          // Unlike other activities, test case event names are stored with spaces, e.g. 'Updated external ID'
          return Filter.builder().withTarget(Activity.class)
              .withCondition(new FilterCondition(Operator.OR, Condition.CONTAINS, false, term, CRITERIA_EVENT_NAME))
              .withCondition(new FilterCondition(Operator.OR, Condition.CONTAINS, false, term, CRITERIA_SUBJECT_NAME))
              .withCondition(new FilterCondition(Operator.OR, Condition.CONTAINS, false, term, CRITERIA_DETAILS))
              .build();
        }
      })
      .build();
  //@formatter:on

  public static boolean hasFilter(PredefinedFilterType type) {
    return FILTERS.containsKey(type);
  }

  public static Queryable buildFilter(PredefinedFilterType type, String[] params) {
    final PredefinedFilterBuilder builder = FILTERS.get(type);
    return builder.buildFilter(params);
  }

  /**
   * Removes spaces to avoid inconsistency between UI and DB value representation
   *
   * @param value Value
   * @return Value without spaces
   */
  private static String normalizeSpaceSensitiveValue(String value) {
    final String SPACES = "\\s";
    return value.replaceAll(SPACES, "");
  }

}
