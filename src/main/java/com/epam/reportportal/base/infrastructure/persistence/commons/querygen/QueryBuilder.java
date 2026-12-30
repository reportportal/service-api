/*
 * Copyright 2019 EPAM Systems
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

package com.epam.reportportal.base.infrastructure.persistence.commons.querygen;

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterTarget.FILTERED_QUERY;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.GeneralCriteriaConstant.CRITERIA_ID;
import static com.epam.reportportal.base.infrastructure.persistence.dao.util.JooqFieldNameTransformer.fieldName;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JLaunch.LAUNCH;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JLaunchStatistics.LAUNCH_STATISTICS;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JStatistics.STATISTICS;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JStatisticsField.STATISTICS_FIELD;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JTestItem.TEST_ITEM;
import static java.util.Optional.ofNullable;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.lower;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.query.JoinEntity;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.query.QuerySupplier;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Sets;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.GroupField;
import org.jooq.JoinType;
import org.jooq.Query;
import org.jooq.Record;
import org.jooq.SelectQuery;
import org.jooq.SortOrder;
import org.jooq.TableLike;
import org.jooq.impl.DSL;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * PostgreSQL query builder using JOOQ. Constructs PostgreSQL {@link Query} by provided filters.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
public class QueryBuilder {

  /**
   * Key word for statistics criteria. Query builder works a little bit in another way with statistics criteria. It
   * implements kind of pivot using PostgreSQL possibilities
   */
  public final static String STATISTICS_KEY = "statistics";

  /**
   * Allowed format of statistics criteria, e.g. {@code statistics$executions$total} or
   * {@code statistics$defects$to_investigate$ti_1h7inqu51mgys}. Statistics criteria are dynamic (custom defect types),
   * so they can't be checked against a predefined list and are validated against this strict allowlist instead.
   */
  private static final Pattern STATISTICS_CRITERIA_PATTERN = Pattern.compile(
      "^" + Pattern.quote(STATISTICS_KEY) + "(\\$[A-Za-z0-9_-]+)+$");
  private final static Map<FilterTarget, List<JoinEntity>> STATISTICS_TARGET_MAPPING = ImmutableMap.<FilterTarget, List<JoinEntity>>builder()
      .put(
          FilterTarget.LAUNCH_TARGET,
          List.of(
              JoinEntity.of(LAUNCH_STATISTICS, JoinType.LEFT_OUTER_JOIN,
                  LAUNCH.ID.eq(LAUNCH_STATISTICS.LAUNCH_ID)),
              JoinEntity.of(STATISTICS_FIELD, JoinType.LEFT_OUTER_JOIN,
                  LAUNCH_STATISTICS.STATISTICS_FIELD_ID.eq(STATISTICS_FIELD.SF_ID))
          )
      )
      .put(FilterTarget.TEST_ITEM_TARGET,
          List.of(
              JoinEntity.of(STATISTICS, JoinType.LEFT_OUTER_JOIN,
                  TEST_ITEM.ITEM_ID.eq(STATISTICS.ITEM_ID)),
              JoinEntity.of(STATISTICS_FIELD, JoinType.LEFT_OUTER_JOIN,
                  STATISTICS.STATISTICS_FIELD_ID.eq(STATISTICS_FIELD.SF_ID))
          )
      )
      .build();
  /**
   * Conditions that should be applied with HAVING
   */
  private static final List<com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition> HAVING_CONDITIONS = ImmutableList.<com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition>builder()
      .add(com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition.HAS)
      .add(com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition.ANY)
      .build();

  /**
   * Predicate that checks if filter condition should be applied with HAVING
   */
  public final static BiPredicate<FilterCondition, FilterTarget> HAVING_CONDITION = (filterCondition, target) -> {
    CriteriaHolder criteria = target.getCriteriaByFilter(filterCondition.getSearchCriteria())
        .orElseThrow(() -> new ReportPortalException(ErrorType.INCORRECT_FILTER_PARAMETERS,
            filterCondition.getSearchCriteria()));
    return HAVING_CONDITIONS.contains(filterCondition.getCondition())
        || filterCondition.getSearchCriteria().startsWith(STATISTICS_KEY)
        || !criteria.getQueryCriteria().equals(criteria.getAggregateCriteria());
  };

  /**
   * Checks whether provided criteria is a well-formed statistics criteria.
   *
   * @param criteria Criteria to check
   * @return {@code true} if criteria matches the statistics criteria format
   */
  public static boolean isValidStatisticsCriteria(String criteria) {
    return criteria != null && STATISTICS_CRITERIA_PATTERN.matcher(criteria).matches();
  }

  /**
   * JOOQ SQL query representation
   */
  private QuerySupplier query;

  private FilterTarget filterTarget;

  /**
   * Names of the statistics fields that are joined to the query
   */
  private final Set<String> joinedStatistics = new HashSet<>();

  /**
   * Criteria of the filter whose tables are not joined, because the filter does not need them
   */
  private final Set<String> notJoinedCriteria = new HashSet<>();

  private QueryBuilder(FilterTarget target) {
    filterTarget = target;
    query = target.getQuery();
  }

  private QueryBuilder(FilterTarget filterTarget, Set<String> fields) {
    this.filterTarget = filterTarget;
    this.query = this.filterTarget.getQuery();
    addJoinsToQuery(this.query, this.filterTarget, fields);
  }

  private QueryBuilder(Queryable query) {
    filterTarget = query.getTarget();
    this.query = query.toQuery();
  }

  private QueryBuilder(Queryable queryable, Set<String> fields) {
    filterTarget = queryable.getTarget();
    this.query = queryable.toQuery();
    queryable.getFilterConditions().stream().flatMap(condition -> condition.getAllConditions().stream())
        .map(FilterCondition::getSearchCriteria).forEach(notJoinedCriteria::add);
    notJoinedCriteria.removeAll(queryable.getJoinedCriteria(true));
    addJoinsToQuery(this.query, filterTarget, Sets.difference(fields, notJoinedCriteria));
  }

  public static QueryBuilder newBuilder(FilterTarget target) {
    return new QueryBuilder(target);
  }

  public static QueryBuilder newBuilder(FilterTarget target, Set<String> fields) {
    return new QueryBuilder(target, fields);
  }

  public static QueryBuilder newBuilder(Queryable queryable) {
    return new QueryBuilder(queryable);
  }

  public static QueryBuilder newBuilder(Queryable queryable, Set<String> fields) {
    return new QueryBuilder(queryable, fields);
  }

  public static int retrieveOffsetAndApplyBoundaries(Pageable pageable) {

    long offset = pageable.getOffset();

    if (offset < 0) {
      return 0;
    }

    if (offset > Integer.MAX_VALUE) {
      return Integer.MAX_VALUE;
    } else {
      return (int) offset;
    }

  }

  public QueryBuilder addJointToStart(TableLike<? extends Record> table, JoinType joinType,
      Condition condition) {
    if (table != null && joinType != null && condition != null) {
      query.addJoinToStart(JoinEntity.of(table, joinType, condition));
    }
    return this;
  }

  public QueryBuilder addJoinToEnd(TableLike<? extends Record> table, JoinType joinType,
      Condition condition) {
    if (table != null && joinType != null && condition != null) {
      query.addJoinToEnd(JoinEntity.of(table, joinType, condition));
    }
    return this;
  }

  /**
   * Adds condition to the query
   *
   * @param condition Condition
   * @return QueryBuilder
   */
  public QueryBuilder addCondition(Condition condition) {
    if (null != condition) {
      query.addCondition(condition);
    }
    return this;
  }

  /**
   * Adds statistics condition to the query
   *
   * @param condition Condition
   */
  public QueryBuilder addHavingCondition(Condition condition) {
    if (null != condition) {
      query.addHaving(condition);
    }
    return this;
  }

  /**
   * Adds {@link Pageable} conditions
   *
   * @param pageable Pageable
   * @return QueryBuilder
   */
  public QueryBuilder with(Pageable pageable) {
    if (pageable.isPaged()) {
      query.addLimit(pageable.getPageSize());
      int offset = retrieveOffsetAndApplyBoundaries(pageable);
      query.addOffset(offset);
    }
    return with(pageable.getSort());
  }

  /**
   * Leaves out the grouping by the entity id when it is redundant, see {@link FilterTarget#toOneTables()}. The rows are
   * the same, but the database may take them in the order of an index and stop at the limit. The rows with equal sort
   * values may come in another order, so a sorted query should also be sorted by the id.
   *
   * @return QueryBuilder
   */
  public QueryBuilder withoutRedundantGrouping() {
    query.skipRedundantGrouping(filterTarget.toOneTables()::contains);
    return this;
  }

  /**
   * Add limit
   *
   * @param limit Limit
   * @return QueryBuilder
   */
  public QueryBuilder with(int limit) {
    query.addLimit(limit);
    return this;
  }

  /**
   * Add offset
   *
   * @param offset offset
   * @return QueryBuilder
   */
  public QueryBuilder withOffset(int offset) {
    query.addOffset(offset);
    return this;
  }

  /**
   * Convert properties to query criteria and add sorting {@link Sort}
   *
   * @param sort Sort condition
   * @return QueryBuilder
   */
  public QueryBuilder with(Sort sort) {

    Set<Pair<String, Sort.Direction>> sortingSelect = Sets.newLinkedHashSet();

    ofNullable(sort).ifPresent(s -> s.get().forEach(order -> {
      CriteriaHolder criteria = filterTarget.getCriteriaByFilter(order.getProperty())
          .filter(it -> !it.isSortingDisabled())
          .orElseThrow(() -> new ReportPortalException(ErrorType.INCORRECT_SORTING_PARAMETERS,
              order.getProperty()));
      Pair<String, Sort.Direction> sorting = Pair.of(criteria.getFilterCriteria(),
          order.getDirection());
      if (!order.getProperty().equalsIgnoreCase(CRITERIA_ID) && !sortingSelect.contains(sorting)) {
        query.addSelect(field(criteria.getAggregateCriteria()).as(criteria.getFilterCriteria()));
        sortingSelect.add(sorting);
      }
      if (order.getProperty().startsWith(STATISTICS_KEY) && !joinedStatistics.isEmpty()
          && joinedStatistics.add(order.getProperty())) {
        query.replaceJoin(statisticsJoin(filterTarget, joinedStatistics));
      }
      if (order.getProperty().startsWith(STATISTICS_KEY)
          || !criteria.getAggregateCriteria().equals(criteria.getQueryCriteria())) {
        query.withAggregates();
      }
      if (notJoinedCriteria.remove(order.getProperty())) {
        criteria.getJoinChain().forEach(query::addJoinIfAbsent);
      }
      if (isColumnOfToOneTable(criteria)) {
        query.addGroupBy(field(criteria.getQueryCriteria()));
      }
      Field<?> sortField = field(criteria.getAggregateCriteria());

      if (String.class.equals(criteria.getDataType()) && !FilterRules.filterForArrayAggregation().test(criteria)) {
        sortField = lower(sortField.coerce(String.class));
      }

      query.addOrderBy(
          sortField.sort(order.getDirection().isDescending() ? SortOrder.DESC : SortOrder.ASC));
    }));
    return this;
  }

  /**
   * Checks if the sort uses a plain column of a joined table that has at most one row for an entity, see
   * {@link FilterTarget#toOneTables()}. Such a column has to be in the grouping, which still gives one row for each
   * entity.
   */
  private boolean isColumnOfToOneTable(CriteriaHolder criteria) {
    return criteria.getAggregateCriteria().equals(criteria.getQueryCriteria())
        && !criteria.getJoinChain().isEmpty()
        && criteria.getJoinChain().stream().map(JoinEntity::getTable).allMatch(filterTarget.toOneTables()::contains);
  }

  public QueryBuilder with(Field<?> field, SortOrder sort) {
    query.addOrderBy(field.sort(sort));
    return this;
  }

  public QuerySupplier getQuerySupplier() {
    return query;
  }

  /**
   * Builds query
   *
   * @return Query
   */
  public SelectQuery<Record> build() {
    return (SelectQuery<Record>) query.get();
  }

  /**
   * Joins inner query to load all columns after filtering
   *
   * @return Query builder
   */
  public QueryBuilder wrap() {
    query = filterTarget.wrapQuery(query.get());
    return this;
  }

  /**
   * Joins inner query to load columns excluding provided fields after filtering
   *
   * @return Query builder
   */
  public QueryBuilder wrapExcludingFields(String... excludingFields) {
    query = filterTarget.wrapQuery(query.get(), excludingFields);
    return this;
  }

  public QueryBuilder withWrapperSort(Sort sort) {
    Set<String> joinedCriteria = new HashSet<>();
    ofNullable(sort).ifPresent(s -> StreamSupport.stream(s.spliterator(), false).forEach(order -> {
      CriteriaHolder criteria = filterTarget.getCriteriaByFilter(order.getProperty())
          .filter(it -> !it.isSortingDisabled())
          .orElseThrow(() -> new ReportPortalException(ErrorType.INCORRECT_SORTING_PARAMETERS,
              order.getProperty()));
      if (criteria.getFilterCriteria().startsWith(STATISTICS_KEY)) {
        if (filterTarget.withGrouping()) {
          query.addGroupBy(fieldName(FILTERED_QUERY, criteria.getFilterCriteria()));
        }

        query.addOrderBy(fieldName(FILTERED_QUERY, criteria.getFilterCriteria()).sort(
            order.getDirection().isDescending() ?
                SortOrder.DESC :
                SortOrder.ASC));
      } else {
        if (joinedCriteria.add(criteria.getFilterCriteria())) {
          filterTarget.joinTablesForWrapperSort(query, criteria);
        }
        if (filterTarget.withGrouping()) {
          query.addGroupBy(field(criteria.getQueryCriteria()));
        }

        query.addOrderBy(
            field(criteria.getQueryCriteria()).sort(order.getDirection().isDescending() ?
                SortOrder.DESC :
                SortOrder.ASC));
      }
    }));
    return this;
  }

  /**
   * Joins only the statistics that the filter and the sort use, there is one row for each entity and name.
   */
  private static JoinEntity statisticsJoin(FilterTarget filterTarget, Set<String> names) {
    JoinEntity allStatistics = STATISTICS_TARGET_MAPPING.get(filterTarget).get(0);
    Field<Long> statisticsFieldId = filterTarget == FilterTarget.LAUNCH_TARGET
        ? LAUNCH_STATISTICS.STATISTICS_FIELD_ID : STATISTICS.STATISTICS_FIELD_ID;
    return JoinEntity.of(allStatistics.getTable(), allStatistics.getJoinType(),
        allStatistics.getJoinCondition().and(statisticsFieldId.eq(DSL.any(DSL.array(
            DSL.select(STATISTICS_FIELD.SF_ID).from(STATISTICS_FIELD).where(STATISTICS_FIELD.NAME.in(names)))))));
  }

  private void addJoinsToQuery(QuerySupplier query, FilterTarget filterTarget, Set<String> fields) {
    if (STATISTICS_TARGET_MAPPING.containsKey(filterTarget)) {
      fields.stream().filter(it -> it.startsWith(STATISTICS_KEY)).forEach(joinedStatistics::add);
    }
    Map<TableLike, JoinEntity> joinTables = new LinkedHashMap<>();
    fields.forEach(it -> {
      if (it.startsWith(STATISTICS_KEY)) {
        ofNullable(STATISTICS_TARGET_MAPPING.get(filterTarget)).ifPresent(
            joinEntities -> joinEntities.forEach(joinEntity -> {
              if (!joinTables.containsKey(joinEntity.getTable())) {
                joinTables.put(joinEntity.getTable(), joinEntity);
              }
            }));
      } else {
        filterTarget.getCriteriaByFilter(it)
            .ifPresent(criteriaHolder -> criteriaHolder.getJoinChain().forEach(joinEntity -> {
              if (!joinTables.containsKey(joinEntity.getTable())) {
                joinTables.put(joinEntity.getTable(), joinEntity);
              }
            }));

      }
    });
    joinTables.forEach((key, value) -> query.addJoin(value.getTable(), value.getJoinType(),
        value.getJoinCondition()));
    if (!joinedStatistics.isEmpty()) {
      query.replaceJoin(statisticsJoin(filterTarget, joinedStatistics));
    }
  }

  /**
   * Adds group by condition
   */
  public QueryBuilder addGroupByFields(Collection<? extends GroupField> fields) {
    if (CollectionUtils.isNotEmpty(fields)) {
      query.addGroupBy(fields);
    }

    return this;
  }
}
