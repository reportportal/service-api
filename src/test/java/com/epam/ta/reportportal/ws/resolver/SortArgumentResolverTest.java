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

package com.epam.ta.reportportal.ws.resolver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.epam.reportportal.rules.exception.ErrorType;
import com.epam.reportportal.rules.exception.ReportPortalException;
import com.epam.ta.reportportal.entity.launch.Launch;
import java.lang.reflect.Method;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

class SortArgumentResolverTest {

  private final SortArgumentResolver resolver = new SortArgumentResolver();

  @BeforeEach
  void setUp() {
    resolver.setSortParameter("page.sort");
    resolver.setQualifierDelimiter("+");
  }

  @SuppressWarnings("unused")
  void sortedLaunches(@SortFor(Launch.class) Pageable pageable) {
  }

  @SuppressWarnings("unused")
  void plainSort(Pageable pageable) {
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "statistics$executions$total",
      "statistics$defects$product_bug$pb001",
      "statistics$defects$to_investigate$total",
      "statistics$defects$system_issue$si_1h2k3j4l5m6n7"
  })
  void validStatisticsSortIsAccepted(String property) {
    Sort sort = resolve("sortedLaunches", property + ",desc");

    List<Sort.Order> orders = sort.toList();
    assertEquals(2, orders.size());
    assertEquals(property, orders.get(0).getProperty());
    assertEquals(Sort.Direction.DESC, orders.get(0).getDirection());
    assertEquals("id", orders.get(1).getProperty());
  }

  @Test
  void regularSortIsAccepted() {
    Sort sort = resolve("sortedLaunches", "startTime,asc");

    List<Sort.Order> orders = sort.toList();
    assertEquals("startTime", orders.get(0).getProperty());
    assertEquals(Sort.Direction.ASC, orders.get(0).getDirection());
    assertEquals("id", orders.get(1).getProperty());
  }

  @Test
  void unknownSortIsRejected() {
    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> resolve("sortedLaunches", "unknownField"));
    assertEquals(ErrorType.INCORRECT_SORTING_PARAMETERS, exception.getErrorType());
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "statistics",
      "statisticsfoo",
      "statistics$",
      "statistics$executions$",
      "statistics$a b",
      "statistics$a-b",
      "statistics$a.b"
  })
  void malformedStatisticsSortIsRejected(String property) {
    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> resolve("sortedLaunches", property));
    assertEquals(ErrorType.INCORRECT_SORTING_PARAMETERS, exception.getErrorType());
  }

  @Test
  void malformedStatisticsSortIsRejectedWithoutSortFor() {
    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> resolve("plainSort", "statistics$a b"));
    assertEquals(ErrorType.INCORRECT_SORTING_PARAMETERS, exception.getErrorType());
  }

  @Test
  void regularSortWithoutSortForIsUnchanged() {
    Sort sort = resolve("plainSort", "anyField,desc");

    assertEquals(Sort.by(Sort.Direction.DESC, "anyField"), sort);
  }

  private Sort resolve(String methodName, String sortValue) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addParameter("page.sort", sortValue);
    return resolver.resolveArgument(parameter(methodName), null, new ServletWebRequest(request),
        null);
  }

  private static MethodParameter parameter(String methodName) {
    try {
      Method method = SortArgumentResolverTest.class.getDeclaredMethod(methodName, Pageable.class);
      return new MethodParameter(method, 0);
    } catch (NoSuchMethodException e) {
      throw new IllegalStateException(e);
    }
  }
}
