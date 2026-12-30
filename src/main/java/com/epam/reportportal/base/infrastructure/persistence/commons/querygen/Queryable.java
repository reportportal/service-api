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

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.query.QuerySupplier;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jooq.Condition;

/**
 * Can be used to generate SQL queries with help of JOOQ
 *
 * @author <a href="mailto:andrei_varabyeu@epam.com">Andrei Varabyeu</a>
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
public interface Queryable {

  /**
   * Builds a query with lazy joins
   *
   * @return {@link QuerySupplier}
   */
  QuerySupplier toQuery();

  /**
   * Build a map where key is {@link ConditionType} and value is a composite {@link Condition} that should be applied
   * either in {@link ConditionType#HAVING} or {@link ConditionType#WHERE} clause
   *
   * @return Resulted map
   */
  Map<ConditionType, Condition> toCondition();

  /**
   * The same as {@link #toCondition()} for a filter that is a part of another one.
   *
   * @param conjunction {@code true} if the outer filter joins its parts by AND
   * @return Resulted map
   */
  default Map<ConditionType, Condition> toCondition(boolean conjunction) {
    return toCondition();
  }

  /**
   * Finds the criteria whose tables have to be joined to the query of the filter.
   *
   * @param conjunction {@code true} if the filter is not a part of another one or the outer filter joins its parts by AND
   * @return names of the criteria
   */
  default Set<String> getJoinedCriteria(boolean conjunction) {
    return getFilterConditions().stream()
        .flatMap(condition -> condition.getJoinedCriteria(getTarget(), ConditionScope.GROUPED).stream())
        .collect(Collectors.toSet());
  }

  /**
   * @return {@link FilterTarget}
   */
  FilterTarget getTarget();

  /**
   * @return Set of {@link FilterCondition}
   */
  List<ConvertibleCondition> getFilterConditions();

  boolean replaceSearchCriteria(FilterCondition oldCondition, FilterCondition newCondition);
}
