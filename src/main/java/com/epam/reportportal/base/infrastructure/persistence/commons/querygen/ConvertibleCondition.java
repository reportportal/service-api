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

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jooq.Condition;
import org.jooq.Operator;

/**
 * A filter part that can be turned into jOOQ {@code Condition} maps and merged with an operator.
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
public interface ConvertibleCondition {

  Map<ConditionType, Condition> toCondition(FilterTarget filterTarget);

  /**
   * Converts the condition for a query of the target.
   *
   * @param filterTarget {@link FilterTarget}
   * @param scope        which conditions may leave HAVING
   * @return conditions by the clause they belong to
   */
  default Map<ConditionType, Condition> toCondition(FilterTarget filterTarget, ConditionScope scope) {
    return toCondition(filterTarget);
  }

  /**
   * Finds the criteria whose tables have to be joined to the query for this condition.
   *
   * @param filterTarget {@link FilterTarget}
   * @param scope        which conditions may leave HAVING
   * @return names of the criteria
   */
  default Set<String> getJoinedCriteria(FilterTarget filterTarget, ConditionScope scope) {
    return getAllConditions().stream().map(FilterCondition::getSearchCriteria).collect(Collectors.toSet());
  }

  Operator getOperator();

  List<FilterCondition> getAllConditions();

}
