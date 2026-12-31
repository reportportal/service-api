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

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.query.JoinEntity;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jooq.Field;

/**
 * Fluent builder for {@link CriteriaHolder} entries used in dynamic filters.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */

public class CriteriaHolderBuilder implements Supplier<CriteriaHolder> {

  private CriteriaHolder criteriaHolder;

  public CriteriaHolderBuilder newBuilder(String filterCriteria, String queryCriteria,
      Class<?> dataType) {
    this.criteriaHolder = new CriteriaHolder(filterCriteria, queryCriteria, dataType);
    return this;
  }

  public CriteriaHolderBuilder newBuilder(String filterCriteria, String queryCriteria,
      Class<?> dataType, List<JoinEntity> joinChain) {
    this.criteriaHolder = new CriteriaHolder(filterCriteria, queryCriteria, dataType, joinChain);
    return this;
  }

  public CriteriaHolderBuilder newBuilder(String filterCriteria, Field queryCriteria,
      Class<?> dataType) {
    this.criteriaHolder = new CriteriaHolder(filterCriteria, queryCriteria, dataType);
    return this;
  }

  public CriteriaHolderBuilder newBuilder(String filterCriteria, Field queryCriteria,
      Class<?> dataType, List<JoinEntity> joinChain) {
    this.criteriaHolder = new CriteriaHolder(filterCriteria, queryCriteria, dataType, joinChain);
    return this;
  }

  public CriteriaHolderBuilder withAggregateCriteria(String aggregateCriteria) {
    this.criteriaHolder.setAggregateCriteria(aggregateCriteria);
    return this;
  }

  /**
   * Sets an aggregate function that only unwraps the one value that a row of the target has. Such an aggregate is
   * needed for the select and the sort of the grouped query, filters are applied before the grouping.
   *
   * @param aggregateCriteria aggregate function
   * @return {@link CriteriaHolderBuilder}
   */
  public CriteriaHolderBuilder withSingleValueAggregate(String aggregateCriteria) {
    this.criteriaHolder.setAggregateCriteria(aggregateCriteria);
    this.criteriaHolder.setSingleValued(true);
    return this;
  }

  /**
   * Lets the conditions by the aggregated array work without the joined rows. The aggregate stays for the sort and for
   * the conditions that need the whole array.
   *
   * @param toManyCriteria values of the criteria
   * @return {@link CriteriaHolderBuilder}
   */
  public CriteriaHolderBuilder withToManyCriteria(ToManyCriteria toManyCriteria) {
    this.criteriaHolder.setToManyCriteria(toManyCriteria);
    return this;
  }

  public CriteriaHolderBuilder withValueConverter(Function<String, Object> valueConverter) {
    this.criteriaHolder.setValueConverter(valueConverter);
    return this;
  }

  public CriteriaHolderBuilder withAllowedConditions(Condition... conditions) {
    this.criteriaHolder.setAllowedConditions(EnumSet.copyOf(Arrays.asList(conditions)));
    return this;
  }

  /**
   * Marks the criteria as filter-only: a sort by it is rejected with
   * {@link com.epam.reportportal.base.infrastructure.rules.exception.ErrorType#INCORRECT_SORTING_PARAMETERS}.
   *
   * @return this builder
   */
  public CriteriaHolderBuilder withSortingDisabled() {
    this.criteriaHolder.setSortingDisabled(true);
    return this;
  }

  @Override
  public CriteriaHolder get() {
    return criteriaHolder;
  }
}
