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

package com.epam.reportportal.base.infrastructure.persistence.dao.tms.util;

import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_MANUAL_SCENARIO;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_MANUAL_SCENARIO_REQUIREMENT;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_CASE;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.Tables.TMS_TEST_CASE_VERSION;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.CompositeFilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConditionType;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterTarget;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jooq.Field;
import org.jooq.Operator;
import org.jooq.impl.DSL;

/**
 * Filtering of test cases by the Requirements field of their default version.
 *
 * <p>A value matches a test case when at least one requirement of the default version contains
 * it, ignoring case. Several values are combined with OR. A negated value ({@code !cnt}) keeps a
 * test case when no requirement of the default version contains it.
 */
public final class TmsRequirementFilterSupport {

  /**
   * Requirement values of the default version of the test case of the outer query
   * ({@code tms_test_case}), one value per line. It is the query criteria of the "requirement"
   * filter of test cases and of the "test_case_requirement" filter of folders, so that the filter
   * resolver accepts the criteria and the folder query joins {@code tms_test_case}.
   *
   * <p>The list endpoints do not match on this joined text: {@link #withAnyRequirement} replaces
   * the conditions, positive and negated, with {@link AnyRequirementCondition}, which tests each
   * requirement separately.
   */
  public static final String DEFAULT_VERSION_REQUIREMENTS =
      "(SELECT string_agg(tms_req_value.value, chr(10))"
          + " FROM tms_test_case_version tms_req_version"
          + " JOIN tms_manual_scenario tms_req_scenario"
          + " ON tms_req_scenario.test_case_version_id = tms_req_version.id"
          + " JOIN tms_manual_scenario_requirement tms_req_value"
          + " ON tms_req_value.manual_scenario_id = tms_req_scenario.id"
          + " WHERE tms_req_version.test_case_id = tms_test_case.id"
          + " AND tms_req_version.is_default = true)";

  private TmsRequirementFilterSupport() {
  }

  /**
   * Trims the values, drops blank ones and drops duplicates that differ only in case. The order
   * of the first occurrences is kept.
   *
   * @param rawValues values from the request, may be {@code null}
   * @return normalized values, never {@code null}
   */
  public static List<String> normalize(String[] rawValues) {
    if (rawValues == null) {
      return List.of();
    }
    var unique = new LinkedHashMap<String, String>();
    for (var raw : rawValues) {
      if (raw == null) {
        continue;
      }
      var value = raw.trim();
      if (!value.isEmpty()) {
        unique.putIfAbsent(value.toLowerCase(Locale.ROOT), value);
      }
    }
    return List.copyOf(unique.values());
  }

  /**
   * Same as {@link #withAnyRequirement(Filter, String, String[], String[])} without negated
   * values from the request.
   *
   * @param filter    filter built from the request
   * @param criteria  filter criteria name, for example "requirement"
   * @param rawValues all values of the request parameter {@code filter.cnt.<criteria>}
   * @return the filter to use
   */
  public static Filter withAnyRequirement(Filter filter, String criteria, String[] rawValues) {
    return withAnyRequirement(filter, criteria, rawValues, null);
  }

  /**
   * Replaces the "contains" conditions of a requirement criterion with
   * {@link AnyRequirementCondition}s: one for the positive values, one for the negated values.
   *
   * <p>The filter resolver keeps only the first value of a repeated request parameter, so the
   * values come from the request. The conditions test each requirement of the default version
   * separately, so a value never matches across two requirements.
   * <ul>
   *   <li>Positive values are combined with OR: at least one requirement contains a value.</li>
   *   <li>Negated values: no requirement contains any of the values. A test case without
   *   requirements is kept.</li>
   * </ul>
   * The conditions join the other filter conditions with AND. Without a value the filter does not
   * change.
   *
   * @param filter           filter built from the request
   * @param criteria         filter criteria name, for example "requirement"
   * @param rawValues        all values of the request parameter {@code filter.cnt.<criteria>}
   * @param rawNegatedValues all values of the request parameter {@code filter.!cnt.<criteria>}
   * @return the filter to use
   */
  public static Filter withAnyRequirement(Filter filter, String criteria, String[] rawValues,
      String[] rawNegatedValues) {
    if (filter == null) {
      return null;
    }
    var values = merge(filter, criteria, false, rawValues);
    var negatedValues = merge(filter, criteria, true, rawNegatedValues);
    if (values.isEmpty() && negatedValues.isEmpty()) {
      return filter;
    }
    List<ConvertibleCondition> conditions = new ArrayList<>();
    for (var condition : filter.getFilterConditions()) {
      if (!isContains(condition, criteria) && !(condition instanceof AnyRequirementCondition)) {
        conditions.add(condition);
      }
    }
    if (!values.isEmpty()) {
      conditions.add(new AnyRequirementCondition(criteria, values, false));
    }
    if (!negatedValues.isEmpty()) {
      conditions.add(new AnyRequirementCondition(criteria, negatedValues, true));
    }
    return filter.getId() == null
        ? new Filter(filter.getTarget().getClazz(), conditions)
        : new Filter(filter.getId(), filter.getTarget().getClazz(), conditions);
  }

  /**
   * Collects the values of positive "contains" conditions of the criterion, also inside OR groups.
   *
   * @param filter   filter
   * @param criteria filter criteria name
   * @return normalized values, never {@code null}
   */
  public static List<String> extractValues(Filter filter, String criteria) {
    return merge(filter, criteria, false, null);
  }

  /**
   * Collects the values of negated "contains" conditions ({@code !cnt}) of the criterion.
   *
   * @param filter   filter
   * @param criteria filter criteria name
   * @return normalized values, never {@code null}
   */
  public static List<String> extractNegatedValues(Filter filter, String criteria) {
    return merge(filter, criteria, true, null);
  }

  private static List<String> merge(Filter filter, String criteria, boolean negative,
      String[] rawValues) {
    var values = new ArrayList<String>();
    collect(filter.getFilterConditions(), criteria, negative, values);
    if (rawValues != null) {
      values.addAll(Arrays.asList(rawValues));
    }
    return normalize(values.toArray(String[]::new));
  }

  /**
   * Condition for a query that selects from {@code tms_test_case}: at least one requirement of the
   * default version contains one of the values, ignoring case.
   *
   * @param testCaseId test case id field of the outer query
   * @param values     normalized values, not empty
   * @return jOOQ condition
   */
  public static org.jooq.Condition anyRequirementContains(Field<Long> testCaseId,
      Collection<String> values) {
    var valueMatches = values.stream()
        .map(TMS_MANUAL_SCENARIO_REQUIREMENT.VALUE::containsIgnoreCase)
        .toList();
    return DSL.exists(DSL.selectOne()
        .from(TMS_TEST_CASE_VERSION)
        .join(TMS_MANUAL_SCENARIO)
        .on(TMS_MANUAL_SCENARIO.TEST_CASE_VERSION_ID.eq(TMS_TEST_CASE_VERSION.ID))
        .join(TMS_MANUAL_SCENARIO_REQUIREMENT)
        .on(TMS_MANUAL_SCENARIO_REQUIREMENT.MANUAL_SCENARIO_ID.eq(TMS_MANUAL_SCENARIO.ID))
        .where(TMS_TEST_CASE_VERSION.TEST_CASE_ID.eq(testCaseId))
        .and(TMS_TEST_CASE_VERSION.IS_DEFAULT.isTrue())
        .and(DSL.or(valueMatches)));
  }

  private static void collect(List<ConvertibleCondition> conditions, String criteria,
      boolean negative, List<String> values) {
    for (var condition : conditions) {
      if (isContains(condition, criteria)
          && ((FilterCondition) condition).isNegative() == negative) {
        values.add(((FilterCondition) condition).getValue());
      } else if (condition instanceof AnyRequirementCondition any
          && Objects.equals(criteria, any.getCriteria()) && any.isNegative() == negative) {
        values.addAll(any.getValues());
      } else if (condition instanceof CompositeFilterCondition composite) {
        collect(composite.getConditions(), criteria, negative, values);
      }
    }
  }

  private static boolean isContains(ConvertibleCondition condition, String criteria) {
    return condition instanceof FilterCondition fc
        && Objects.equals(criteria, fc.getSearchCriteria())
        && fc.getCondition() == Condition.CONTAINS;
  }

  /**
   * At least one requirement of the default version of the test case contains one of the values,
   * ignoring case. Each requirement is tested separately. Negated: no requirement contains any of
   * the values ({@code NOT EXISTS}); a folder without test cases does not match.
   */
  public static final class AnyRequirementCondition implements ConvertibleCondition {

    private final String criteria;
    private final List<String> values;
    private final boolean negative;

    /**
     * @param criteria filter criteria name; it selects the joins of the query
     * @param values   normalized values, not empty
     */
    public AnyRequirementCondition(String criteria, List<String> values) {
      this(criteria, values, false);
    }

    /**
     * @param criteria filter criteria name; it selects the joins of the query
     * @param values   normalized values, not empty
     * @param negative {@code true}: no requirement contains any of the values
     */
    public AnyRequirementCondition(String criteria, List<String> values, boolean negative) {
      this.criteria = Objects.requireNonNull(criteria);
      this.negative = negative;
      this.values = List.copyOf(values);
      if (this.values.isEmpty()) {
        throw new IllegalArgumentException("Requirement values must not be empty");
      }
    }

    public String getCriteria() {
      return criteria;
    }

    public List<String> getValues() {
      return values;
    }

    public boolean isNegative() {
      return negative;
    }

    @Override
    public Map<ConditionType, org.jooq.Condition> toCondition(FilterTarget filterTarget) {
      var any = anyRequirementContains(TMS_TEST_CASE.ID, values);
      // Folders join tms_test_case with a LEFT JOIN: an empty folder has no test case and must
      // not pass the negated condition. Test cases without requirements still pass.
      return Map.of(ConditionType.WHERE,
          negative ? TMS_TEST_CASE.ID.isNotNull().andNot(any) : any);
    }

    @Override
    public Operator getOperator() {
      return Operator.AND;
    }

    /**
     * One "contains" condition of the criteria. The query builder uses it only to add the joins
     * of the criteria (for folders: {@code tms_test_case}).
     */
    @Override
    public List<FilterCondition> getAllConditions() {
      return List.of(
          new FilterCondition(Condition.CONTAINS, negative, values.getFirst(), criteria));
    }
  }
}
