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

package com.epam.reportportal.base.infrastructure.persistence.dao.util;

import static com.epam.reportportal.base.infrastructure.persistence.dao.constant.WidgetContentRepositoryConstants.ID;
import static com.epam.reportportal.base.infrastructure.persistence.dao.constant.WidgetContentRepositoryConstants.LAUNCHES;
import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JLaunch.LAUNCH;
import static java.util.stream.Collectors.toSet;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConditionType;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.QueryBuilder;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Queryable;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import org.jooq.SortOrder;
import org.jooq.impl.DSL;
import org.springframework.data.domain.Sort;

/**
 * jOOQ query building helpers (latest launches, filter wiring).
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
public final class QueryUtils {

  private QueryUtils() {
    //static only
  }

  /**
   * Creates a query of launches.
   *
   * @param filter   filter of the launches
   * @param sort     sort that will be applied to the query
   * @param isLatest {@code true} to get only the launch with the highest number for each name
   * @return {@link QueryBuilder}
   */
  public static QueryBuilder createQueryBuilderWithLatestLaunchesOption(Queryable filter, Sort sort,
      boolean isLatest) {

    Set<String> joinFields = collectJoinFields(filter, sort);
    if (!isLatest) {
      return QueryBuilder.newBuilder(filter, joinFields);
    }

    // The latest launches already satisfy the filter, so its expensive parts are not repeated for them: only the WHERE
    // part is, it is redundant too and is here only to let the planner start from the launches of the project.
    joinFields = new HashSet<>(filter.getJoinedCriteria(true));
    joinFields.addAll(collectJoinFields(sort));
    return QueryBuilder.newBuilder(filter.getTarget(), joinFields)
        .addCondition(filter.toCondition().get(ConditionType.WHERE))
        .with(LAUNCH.NUMBER, SortOrder.DESC)
        .addCondition(LAUNCH.ID.in(DSL.with(LAUNCHES)
            .as(QueryBuilder.newBuilder(filter, collectJoinFields(filter)).withoutRedundantGrouping().build())
            .selectDistinct(LAUNCH.ID)
            .on(LAUNCH.NAME)
            .from(LAUNCH)
            .join(LAUNCHES)
            .on(field(name(LAUNCHES, ID), Long.class).eq(LAUNCH.ID))
            .orderBy(LAUNCH.NAME, LAUNCH.NUMBER.desc())));
  }

  public static Set<String> collectJoinFields(Queryable filter) {
    return filter.getFilterConditions()
        .stream()
        .map(ConvertibleCondition::getAllConditions)
        .flatMap(Collection::stream)
        .map(FilterCondition::getSearchCriteria)
        .collect(toSet());
  }

  public static Set<String> collectJoinFields(Sort sort) {
    return sort.get().map(Sort.Order::getProperty).collect(toSet());
  }

  public static Set<String> collectJoinFields(Queryable filter, Sort sort) {
    Set<String> joinFields = collectJoinFields(filter);
    joinFields.addAll(collectJoinFields(sort));
    return joinFields;
  }

}
