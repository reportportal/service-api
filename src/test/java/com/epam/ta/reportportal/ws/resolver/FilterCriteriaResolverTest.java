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
import com.epam.ta.reportportal.commons.querygen.Filter;
import com.epam.ta.reportportal.commons.querygen.FilterCondition;
import com.epam.ta.reportportal.entity.launch.Launch;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.MethodParameter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;

class FilterCriteriaResolverTest {

  private final FilterCriteriaResolver resolver = new FilterCriteriaResolver();

  @SuppressWarnings("unused")
  void launches(@FilterFor(Launch.class) Filter filter) {
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "statistics$executions$total",
      "statistics$defects$product_bug$pb001",
      "statistics$defects$system_issue$si_1h2k3j4l5m6n7"
  })
  void validStatisticsFilterIsAccepted(String criteria) {
    Filter filter = resolve("filter.gte." + criteria, "1");

    FilterCondition condition = (FilterCondition) filter.getFilterConditions().get(0);
    assertEquals(criteria, condition.getSearchCriteria());
    assertEquals("1", condition.getValue());
  }

  @Test
  void regularFilterIsAccepted() {
    Filter filter = resolve("filter.cnt.name", "abc");

    FilterCondition condition = (FilterCondition) filter.getFilterConditions().get(0);
    assertEquals("name", condition.getSearchCriteria());
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "statistics",
      "statisticsfoo",
      "statistics$",
      "statistics$executions$",
      "statistics$a b",
      "statistics$a-b"
  })
  void malformedStatisticsFilterIsRejected(String criteria) {
    ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> resolve("filter.gte." + criteria, "1"));
    assertEquals(ErrorType.INCORRECT_FILTER_PARAMETERS, exception.getErrorType());
  }

  private Filter resolve(String name, String value) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addParameter(name, value);
    return resolver.resolveArgument(parameter(), null, new ServletWebRequest(request), null);
  }

  private static MethodParameter parameter() {
    try {
      Method method = FilterCriteriaResolverTest.class.getDeclaredMethod("launches", Filter.class);
      return new MethodParameter(method, 0);
    } catch (NoSuchMethodException e) {
      throw new IllegalStateException(e);
    }
  }
}
