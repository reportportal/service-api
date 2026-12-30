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

package com.epam.reportportal.base.infrastructure.persistence.commons.querygen.query;

import com.google.common.collect.Lists;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.GroupField;
import org.jooq.JoinType;
import org.jooq.Record;
import org.jooq.SelectQuery;
import org.jooq.SortField;
import org.jooq.TableLike;

/**
 * Supplies a jOOQ select with optional join graph applied before execution.
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
public class QuerySupplier implements Supplier<SelectQuery<? extends Record>> {

  private final SelectQuery<? extends Record> selectQuery;
  private final List<JoinEntity> joinEntities;

  /**
   * Field of the implicit grouping that keeps one row for each entity, {@code null} if there is none or it is already
   * added to the query.
   */
  private GroupField entityGrouping;

  /**
   * Accepts the joined tables that have at most one row for an entity, {@code null} if the grouping has to stay.
   */
  private Predicate<TableLike<?>> toOneTables;

  /**
   * {@code true} if the query uses aggregate functions.
   */
  private boolean aggregated;

  public QuerySupplier(SelectQuery<? extends Record> selectQuery, List<JoinEntity> joinEntities) {
    this.selectQuery = selectQuery;
    this.joinEntities = joinEntities;
  }

  public QuerySupplier(SelectQuery<? extends Record> selectQuery) {
    this.selectQuery = selectQuery;
    this.joinEntities = Lists.newArrayList();
  }

  /**
   * Creates a query with one row for each entity.
   *
   * @param selectQuery    query
   * @param entityGrouping id of the entity, the query is grouped by it
   * @return {@link QuerySupplier}
   */
  public static QuerySupplier groupedBy(SelectQuery<? extends Record> selectQuery, GroupField entityGrouping) {
    QuerySupplier querySupplier = new QuerySupplier(selectQuery);
    querySupplier.entityGrouping = entityGrouping;
    return querySupplier;
  }

  @Override
  public SelectQuery<? extends Record> get() {
    if (toOneTables == null || aggregated
        || !joinEntities.stream().map(JoinEntity::getTable).allMatch(toOneTables)) {
      addEntityGrouping();
    }
    joinEntities.forEach(
        join -> selectQuery.addJoin(join.getTable(), join.getJoinType(), join.getJoinCondition()));
    return selectQuery;
  }

  /**
   * Lets the query go without the implicit grouping when it has no effect: no aggregate function is used and no join
   * multiplies the rows.
   *
   * @param toOneTables accepts the joined tables that have at most one row for an entity
   * @return {@link QuerySupplier}
   */
  public QuerySupplier skipRedundantGrouping(Predicate<TableLike<?>> toOneTables) {
    this.toOneTables = toOneTables;
    return this;
  }

  /**
   * Marks that the query uses aggregate functions in the select or the sort.
   *
   * @return {@link QuerySupplier}
   */
  public QuerySupplier withAggregates() {
    this.aggregated = true;
    return this;
  }

  private void addEntityGrouping() {
    if (entityGrouping != null) {
      selectQuery.addGroupBy(entityGrouping);
      entityGrouping = null;
    }
  }

  public QuerySupplier addJoin(TableLike<?> table, JoinType joinType, Condition condition) {
    addJoinToEnd(JoinEntity.of(table, joinType, condition));
    return this;
  }

  /**
   * Adds the join if its table is not joined yet.
   *
   * @param joinEntity join
   * @return {@link QuerySupplier}
   */
  public QuerySupplier addJoinIfAbsent(JoinEntity joinEntity) {
    if (joinEntities.stream().noneMatch(join -> join.getTable().equals(joinEntity.getTable()))) {
      joinEntities.add(joinEntity);
    }
    return this;
  }

  public QuerySupplier addJoinToStart(JoinEntity joinEntity) {
    joinEntities.add(0, joinEntity);
    return this;
  }

  public QuerySupplier addJoinToEnd(JoinEntity joinEntity) {
    joinEntities.add(joinEntity);
    return this;
  }

  /**
   * Replaces the join of the same table, the position of the join does not change.
   *
   * @param joinEntity new join
   * @return {@link QuerySupplier}
   */
  public QuerySupplier replaceJoin(JoinEntity joinEntity) {
    joinEntities.replaceAll(join -> join.getTable().equals(joinEntity.getTable()) ? joinEntity : join);
    return this;
  }

  public boolean addJoin(int index, JoinEntity joinEntity) {
    if (index >= 0 && index <= joinEntities.size()) {
      joinEntities.add(index, joinEntity);
      return true;
    } else {
      return false;
    }

  }

  public QuerySupplier addSelect(Field<?> as) {
    selectQuery.addSelect(as);
    return this;
  }

  public QuerySupplier addOrderBy(SortField<?> sortField) {
    selectQuery.addOrderBy(sortField);
    return this;
  }

  public QuerySupplier addLimit(int limit) {
    selectQuery.addLimit(limit);
    return this;
  }

  public QuerySupplier addOffset(int offset) {
    selectQuery.addOffset(offset);
    return this;
  }

  public QuerySupplier addCondition(Condition condition) {
    selectQuery.addConditions(condition);
    return this;
  }

  public QuerySupplier addHaving(Condition condition) {
    selectQuery.addHaving(condition);
    aggregated = true;
    return this;
  }

  public QuerySupplier addGroupBy(GroupField fields) {
    addEntityGrouping();
    selectQuery.addGroupBy(fields);
    return this;
  }

  public QuerySupplier addGroupBy(Collection<? extends GroupField> fields) {
    addEntityGrouping();
    selectQuery.addGroupBy(fields);
    return this;
  }
}
