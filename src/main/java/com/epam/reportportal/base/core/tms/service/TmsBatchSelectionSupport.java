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

package com.epam.reportportal.base.core.tms.service;

import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.BAD_REQUEST_ERROR;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.INCORRECT_FILTER_PARAMETERS;
import static com.epam.reportportal.base.ws.resolver.FilterCriteriaResolver.DEFAULT_FILTER_PREFIX;

import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import org.apache.commons.collections4.CollectionUtils;

/**
 * The parts of resolving a "select all" selection that do not depend on the list: the filter
 * parameters and the limit of the action.
 */
final class TmsBatchSelectionSupport {

  static final String TOO_MANY_ITEMS =
      "The selection contains more than %d %s, the maximum for one request";
  static final String NO_ITEMS = "The selection contains no %s";
  static final String NOT_A_FILTER_PARAMETER =
      "Selection filter parameter '%s' must start with '" + DEFAULT_FILTER_PREFIX + "'";
  static final String NO_FILTER_VALUE = "Selection filter parameter '%s' has no value";

  private TmsBatchSelectionSupport() {
  }

  /**
   * Only filter parameters with a value are accepted: a parameter the list would not apply fails
   * instead of being ignored, so that a mistyped filter never widens the selection to the whole
   * list.
   *
   * @param filter filter parameters of the selection, may be {@code null}
   * @return the parameters as for a request
   */
  static Map<String, String[]> toParameters(Map<String, List<String>> filter) {
    var parameters = new HashMap<String, String[]>();
    if (filter == null) {
      return parameters;
    }
    filter.forEach((name, values) -> {
      if (name == null || !name.startsWith(DEFAULT_FILTER_PREFIX)) {
        throw new ReportPortalException(INCORRECT_FILTER_PARAMETERS,
            NOT_A_FILTER_PARAMETER.formatted(name));
      }
      if (CollectionUtils.isEmpty(values)) {
        throw new ReportPortalException(INCORRECT_FILTER_PARAMETERS,
            NO_FILTER_VALUE.formatted(name));
      }
      parameters.put(name, values.toArray(String[]::new));
    });
    return parameters;
  }

  /**
   * Loads the IDs of the list without the dropped ones and checks the limit of the action.
   *
   * @param findAtMost loads at most the given number of IDs of the list
   * @param droppedIds IDs that are not selected (excluded by the user, or filtered out)
   * @param maxItems   limit of the action
   * @param itemsName  name of the items in the messages, for example "test cases"
   * @return the selected IDs, sorted
   */
  static List<Long> select(IntFunction<List<Long>> findAtMost, Collection<Long> droppedIds,
      int maxItems, String itemsName) {
    // One more than the limit plus the dropped IDs: a longer result is over the limit anyway
    var ids = findAtMost.apply(maxItems + droppedIds.size() + 1)
        .stream()
        .filter(id -> !droppedIds.contains(id))
        .sorted()
        .toList();
    if (ids.isEmpty()) {
      throw new ReportPortalException(BAD_REQUEST_ERROR, NO_ITEMS.formatted(itemsName));
    }
    if (ids.size() > maxItems) {
      throw new ReportPortalException(BAD_REQUEST_ERROR,
          TOO_MANY_ITEMS.formatted(maxItems, itemsName));
    }
    return ids;
  }
}
