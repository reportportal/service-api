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

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.GeneralCriteriaConstant.CRITERIA_ID;
import static java.util.stream.Collectors.toList;

import com.epam.reportportal.base.infrastructure.persistence.commons.Preconditions;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.CriteriaHolder;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterTarget;
import com.epam.reportportal.base.infrastructure.rules.commons.validation.BusinessRule;
import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import java.util.Optional;
import java.util.stream.StreamSupport;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.SortHandlerMethodArgumentResolver;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Resolves and validates {@link org.springframework.data.domain.Sort} for repository queries against a
 * {@link com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterTarget}.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
public class SortArgumentResolver extends SortHandlerMethodArgumentResolver {

  @Override
  public Sort resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
      NativeWebRequest webRequest,
      WebDataBinderFactory binderFactory) {

    /*
     * Resolve sort argument in default way
     */
    Sort defaultSort = super.resolveArgument(parameter, mavContainer, webRequest, binderFactory);

    /*
     * Try to find parameter to be sorted in internal-external mapping
     */
    if (null != parameter.getParameterAnnotation(SortFor.class)) {

      Class<?> domainModelType = parameter.getParameterAnnotation(SortFor.class).value();
      FilterTarget filterTarget = FilterTarget.findByClass(domainModelType);

      /*
       * Hack. Adds sort by id to each query to avoid problems with
       * lost data while paging
       */
      defaultSort = defaultSort.and(Sort.by(CRITERIA_ID));

      /*
       * Build Sort with search criteria from internal domain model
       */
      return Sort.by(StreamSupport.stream(defaultSort.spliterator(), false).map(order -> {
        Optional<CriteriaHolder> criteriaHolder = filterTarget.getCriteriaByFilter(
            order.getProperty());
        BusinessRule.expect(criteriaHolder.filter(it -> !it.isSortingDisabled()),
            Preconditions.IS_PRESENT)
            .verify(ErrorType.INCORRECT_SORTING_PARAMETERS, order.getProperty());
        return new Sort.Order(order.getDirection(), order.getProperty());
      }).collect(toList()));
    } else {
      /*
       * Return default sort in case there are no SortFor annotation
       */
      return defaultSort;
    }

  }

}
