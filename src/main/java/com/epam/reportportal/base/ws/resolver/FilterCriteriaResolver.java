/*
 * Copyright 2025 EPAM Systems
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

package com.epam.reportportal.base.ws.resolver;

import com.epam.reportportal.base.infrastructure.persistence.commons.Predicates;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.Suppliers;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Resolves filter parameters in GET requests. All Parameters should start with
 * <b>'filter.'</b> prefix. For example, if you would like to filter some
 * parameter with name 'age' you have to put in request the following: '?filter.age=20'. Resolves parameter only in case
 * argument marked with annotation {@link FilterFor}. <br> By FilterFor value resolves criterias/parameters to the given
 * domain class and resolves them if possible. If there are no criteria/parameter defined for specified class than will
 * throw exception
 *
 * @author Andrei Varabyeu
 */
public class FilterCriteriaResolver implements HandlerMethodArgumentResolver {

  /**
   * Default prefix for filter conditions. Since Request contains a lot of parameters (some of them may not be related
   * to filtering), we have to introduce this
   */
  public static final String DEFAULT_FILTER_PREFIX = "filter.";

  /**
   * Prefix before condition type. 'NOT' filter condition may be marked with this prefix
   */
  public static final String NOT_FILTER_MARKER = "!";

  /**
   * Returns TRUE only for {@link java.util.List} marked with {@link FilterFor} annotations
   */
  @Override
  public boolean supportsParameter(MethodParameter methodParameter) {
    return methodParameter.getParameterType().equals(Filter.class)
        && null != methodParameter.getParameterAnnotation(FilterFor.class);
  }

  @Override
  public Filter resolveArgument(MethodParameter methodParameter,
      ModelAndViewContainer paramModelAndViewContainer,
      NativeWebRequest webRequest, WebDataBinderFactory paramWebDataBinderFactory) {
    return resolveAsList(methodParameter, webRequest);
  }

  private Filter resolveAsList(MethodParameter methodParameter, NativeWebRequest webRequest) {
    return buildFilter(methodParameter.getParameterAnnotation(FilterFor.class).value(),
        webRequest.getParameterMap());
  }

  /**
   * Builds a filter from request-like parameters, as for a request to an endpoint with a
   * {@link FilterFor} argument. Parameters without the {@link #DEFAULT_FILTER_PREFIX} are
   * ignored; only the first value of a parameter is used.
   *
   * @param domainModelType the filtered domain class
   * @param parameters      parameter values by parameter name
   * @return the filter
   */
  public static Filter buildFilter(Class<?> domainModelType, Map<String, String[]> parameters) {
    List<ConvertibleCondition> filterConditions = parameters
        .entrySet()
        .stream()
        .filter(parameter -> parameter.getKey().startsWith(DEFAULT_FILTER_PREFIX)
            && parameter.getValue().length > 0)
        .map(parameter -> {
          final String[] tokens = parameter.getKey().split("\\.");
          checkTokens(tokens);
          String stringCondition = tokens[1];
          boolean isNegative = stringCondition.startsWith(NOT_FILTER_MARKER);

          Condition condition = getCondition(isNegative ?
              StringUtils.substringAfter(stringCondition, NOT_FILTER_MARKER) :
              stringCondition);
          String criteria = tokens[2];
          BusinessRule.expect(parameter.getValue()[0], StringUtils::isNotBlank)
              .verify(ErrorType.BAD_REQUEST_ERROR,
                  Suppliers.formattedSupplier("Filter criteria - '{}' value should be not empty",
                          parameter.getKey())
                      .get()
              );
          return new FilterCondition(condition, isNegative, parameter.getValue()[0], criteria);

        })
        .collect(Collectors.toList());
    return new Filter(domainModelType, filterConditions);
  }

  private static void checkTokens(String[] tokens) {
    BusinessRule.expect(tokens.length, Predicates.equalTo(3))
        .verify(ErrorType.INCORRECT_FILTER_PARAMETERS, "Incorrect format of filtering parameters");
  }

  private static Condition getCondition(String marker) {
    return Condition.findByMarker(marker)
        .orElseThrow(() -> new ReportPortalException(ErrorType.INCORRECT_FILTER_PARAMETERS,
            "Unable to find condition with marker '" + marker + "'"
        ));
  }
}
