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

package com.epam.ta.reportportal.core.item.utils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.epam.reportportal.rules.exception.ErrorType;
import com.epam.reportportal.rules.exception.ReportPortalException;
import com.epam.ta.reportportal.commons.ReportPortalUser;
import com.epam.ta.reportportal.commons.querygen.Queryable;
import com.epam.ta.reportportal.entity.filter.FilterSort;
import com.epam.ta.reportportal.entity.filter.ObjectType;
import com.epam.ta.reportportal.entity.filter.UserFilter;
import com.epam.ta.reportportal.entity.project.ProjectRole;
import java.util.HashSet;
import java.util.Set;
import org.apache.commons.lang3.tuple.Pair;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

class DefaultLaunchFilterProviderTest {

  private final ReportPortalUser.ProjectDetails projectDetails =
      new ReportPortalUser.ProjectDetails(1L, "test_project", ProjectRole.MEMBER);

  @Test
  void storedStatisticsSortIsUsed() {
    UserFilter userFilter = launchFilter("statistics$defects$product_bug$pb001");

    Pair<Queryable, Pageable> pair =
        DefaultLaunchFilterProvider.createDefaultLaunchQueryablePair(projectDetails, userFilter, 10);

    Sort.Order order = pair.getRight().getSort().iterator().next();
    assertEquals("statistics$defects$product_bug$pb001", order.getProperty());
    assertEquals(Sort.Direction.DESC, order.getDirection());
  }

  @Test
  void storedMalformedStatisticsSortIsRejected() {
    UserFilter userFilter = launchFilter("statistics$a b");

    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> DefaultLaunchFilterProvider.createDefaultLaunchQueryablePair(projectDetails,
            userFilter, 10));
    assertEquals(ErrorType.INCORRECT_SORTING_PARAMETERS, exception.getErrorType());
  }

  private static UserFilter launchFilter(String sortField) {
    UserFilter userFilter = new UserFilter();
    userFilter.setTargetClass(ObjectType.Launch);
    userFilter.setFilterCondition(new HashSet<>());
    FilterSort sort = new FilterSort();
    sort.setField(sortField);
    sort.setDirection(Sort.Direction.DESC);
    userFilter.setFilterSorts(Set.of(sort));
    return userFilter;
  }
}
