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

package com.epam.reportportal.base.infrastructure.persistence.commons.querygen;

import com.epam.reportportal.base.infrastructure.persistence.dao.util.CustomPlanListener;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import org.apache.commons.lang3.BooleanUtils;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;

/**
 * Values of an entity that are stored in other tables, e.g. its attributes. A condition by them is a subquery for each
 * entity, so the query needs neither the joined rows nor the grouping that collects them into an array.
 *
 * <p>The result is the same as the result of the condition by the array ({@link CriteriaHolder#getAggregateCriteria()}).
 * An array that is aggregated with a filter is {@code null} when the filter leaves no rows, then the entity satisfies
 * neither the condition nor its negation, see {@link Builder#withArrayPresence(Condition)}.
 */
public final class ToManyCriteria {

  private final Condition exists;
  private final List<Rows> rows;
  private final Condition arrayPresence;
  private final Predicate<Object> supportedValues;

  private ToManyCriteria(Builder builder) {
    this.exists = builder.exists;
    this.rows = List.copyOf(builder.rows);
    this.arrayPresence = builder.arrayPresence;
    this.supportedValues = builder.supportedValues;
  }

  /**
   * Criteria by the values of one field.
   *
   * @param table table with the values
   * @param link  condition that selects the rows of the entity
   * @param field field with the values
   * @param <T>   type of the values
   * @return {@link ToManyCriteria}
   */
  @SuppressWarnings("unchecked")
  public static <T> ToManyCriteria of(Table<? extends Record> table, Condition link, Field<T> field) {
    return builder(table, link, field).withRows(table, link, value -> field.eq((T) value)).build();
  }

  /**
   * @param table table with the values
   * @param link  condition that selects the rows of the entity
   * @param field field that has to have a value in at least one of these rows for the "exists" condition
   * @return {@link Builder}
   */
  public static Builder builder(Table<? extends Record> table, Condition link, Field<?> field) {
    return new Builder(DSL.exists(DSL.selectOne().from(table).where(link).and(field.isNotNull())));
  }

  /**
   * @param filter   filter condition
   * @param criteria criteria of the condition
   * @return condition with subqueries, empty if this condition can only be applied to the aggregated array
   */
  Optional<Condition> toCondition(FilterCondition filter, CriteriaHolder criteria) {
    // the best plan depends on how many entities have the value, from none to all of them
    return toSubqueries(filter, criteria).map(CustomPlanListener::planForValues);
  }

  private Optional<Condition> toSubqueries(FilterCondition filter, CriteriaHolder criteria) {
    return switch (filter.getCondition()) {
      case EXISTS -> Optional.of(
          BooleanUtils.toBoolean(filter.getValue()) == filter.isNegative() ? DSL.not(exists) : exists);
      case HAS -> getValues(filter, criteria).map(values -> toCondition(filter, values.stream().map(List::of).toList()));
      case ANY -> getValues(filter, criteria).map(values -> toCondition(filter, List.of(values)));
      default -> Optional.empty();
    };
  }

  private Optional<List<Object>> getValues(FilterCondition filter, CriteriaHolder criteria) {
    Object[] values = (Object[]) filter.getCondition()
        .castValue(criteria, filter.getValue(), ErrorType.INCORRECT_FILTER_PARAMETERS);
    return Arrays.stream(values).allMatch(supportedValues) ? Optional.of(Arrays.stream(values).distinct().toList())
        : Optional.empty();
  }

  /**
   * @param filter filter condition
   * @param groups the entity has to have a value of each group
   * @return condition with subqueries
   */
  private Condition toCondition(FilterCondition filter, List<List<Object>> groups) {
    if (!filter.isNegative()) {
      return DSL.and(groups.stream().map(group -> DSL.or(find(group))).toList());
    }
    // a separate NOT EXISTS for each table: the database can run it as an anti join
    return arrayPresence.and(DSL.or(
        groups.stream().map(group -> DSL.and(find(group).stream().map(DSL::not).toList())).toList()));
  }

  private List<Condition> find(List<Object> values) {
    return rows.stream()
        .map(source -> source.exist(DSL.or(values.stream().map(source.contains()).toList())))
        .toList();
  }

  /**
   * Rows of one table that belong to the entity.
   *
   * @param table    table
   * @param filter   selects the rows of the entity
   * @param contains condition by which a row gives the value
   */
  private record Rows(Table<? extends Record> table, Condition filter, Function<Object, Condition> contains) {

    private Condition exist(Condition condition) {
      return DSL.exists(DSL.selectOne().from(table).where(filter).and(condition));
    }
  }

  /**
   * Builder for {@link ToManyCriteria}
   */
  public static final class Builder {

    private final Condition exists;
    private final List<Rows> rows = new ArrayList<>();
    private Condition arrayPresence = DSL.noCondition();
    private Predicate<Object> supportedValues = value -> true;

    private Builder(Condition exists) {
      this.exists = exists;
    }

    /**
     * Adds a table with the values.
     *
     * @param table    table
     * @param filter   selects the rows of the entity that are used
     * @param contains condition by which a row gives the value
     * @return this builder
     */
    public Builder withRows(Table<? extends Record> table, Condition filter,
        Function<Object, Condition> contains) {
      rows.add(new Rows(table, filter, contains));
      return this;
    }

    /**
     * The aggregated array is {@code null} unless the condition is true: the entity satisfies neither "has" and "any" nor
     * their negations. Without this condition the array always exists.
     *
     * @param arrayPresence condition by which an entity has the array
     * @return this builder
     */
    public Builder withArrayPresence(Condition arrayPresence) {
      this.arrayPresence = arrayPresence;
      return this;
    }

    /**
     * Conditions with other values are applied to the aggregated array.
     *
     * @param supportedValues accepts the values that the rows answer correctly
     * @return this builder
     */
    public Builder withSupportedValues(Predicate<Object> supportedValues) {
      this.supportedValues = supportedValues;
      return this;
    }

    public ToManyCriteria build() {
      return new ToManyCriteria(this);
    }
  }
}
