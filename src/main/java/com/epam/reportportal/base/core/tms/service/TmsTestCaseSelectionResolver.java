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

import com.epam.reportportal.base.core.tms.dto.batch.TmsBatchSelectionRQ;
import com.epam.reportportal.base.core.tms.dto.batch.TmsTestCaseIdsOrSelection;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsTestCaseFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsTestCaseListFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.ws.resolver.FilterCriteriaResolver;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Resolves the "select all" selection of a batch request on test cases to test case IDs. The
 * selection carries the filter parameters of the Test Case Library list; they go through the
 * same filter code as the list endpoint, so the IDs are the test cases the list shows, without
 * the excluded ones.
 *
 * <p>Call it inside the transaction of the batch action. Each action has a limit on the number
 * of test cases; an empty selection or a selection over the limit fails with 400 before any
 * change.
 */
@Service
public class TmsTestCaseSelectionResolver {

  static final String TOO_MANY_TEST_CASES =
      "The selection contains more than %d test cases, the maximum for one request";
  static final String NO_TEST_CASES = "The selection contains no test cases";
  static final String NOT_A_FILTER_PARAMETER =
      "Selection filter parameter '%s' must start with '" + DEFAULT_FILTER_PREFIX + "'";
  static final String NO_FILTER_VALUE = "Selection filter parameter '%s' has no value";

  private final TmsTestCaseFilterableRepository tmsTestCaseFilterableRepository;
  private final TmsAddTestCasesLimits addLimits;
  private final int editMaxTestCases;
  private final int duplicateMaxTestCases;

  /**
   * Creates the resolver. The limits of a selection that changes or duplicates test cases come
   * from {@code rp.tms.select-all.max-test-cases.edit} and {@code .duplicate}; adding to a test
   * plan or a launch keeps the add-by-folder limits.
   *
   * @param tmsTestCaseFilterableRepository test case lookup by filter
   * @param addLimits                       limits of adding to a test plan or a launch
   * @param editMaxTestCases                maximum test cases deleted, moved or edited at once
   * @param duplicateMaxTestCases           maximum test cases duplicated at once
   */
  public TmsTestCaseSelectionResolver(
      TmsTestCaseFilterableRepository tmsTestCaseFilterableRepository,
      TmsAddTestCasesLimits addLimits,
      @Value("${rp.tms.select-all.max-test-cases.edit:20000}") int editMaxTestCases,
      @Value("${rp.tms.select-all.max-test-cases.duplicate:5000}") int duplicateMaxTestCases) {
    this.tmsTestCaseFilterableRepository = tmsTestCaseFilterableRepository;
    this.addLimits = addLimits;
    this.editMaxTestCases = editMaxTestCases;
    this.duplicateMaxTestCases = duplicateMaxTestCases;
  }

  /**
   * Test cases to delete, move or edit: the IDs of the request, or its selection.
   *
   * @param projectId project of the test cases
   * @param request   batch request
   * @return test case IDs
   */
  public List<Long> resolveForEdit(long projectId, TmsTestCaseIdsOrSelection request) {
    return request.getSelection() == null
        ? request.getTestCaseIds()
        : resolve(projectId, request.getSelection(), editMaxTestCases);
  }

  /**
   * Test cases to duplicate: the IDs of the request, or its selection.
   *
   * @param projectId project of the test cases
   * @param request   batch request
   * @return test case IDs
   */
  public List<Long> resolveForDuplicate(long projectId, TmsTestCaseIdsOrSelection request) {
    return request.getSelection() == null
        ? request.getTestCaseIds()
        : resolve(projectId, request.getSelection(), duplicateMaxTestCases);
  }

  /**
   * Test cases of a selection to add to a test plan.
   *
   * @param projectId project of the test cases
   * @param selection selection, may be {@code null}
   * @return test case IDs; empty without a selection
   */
  public List<Long> resolveForTestPlan(long projectId, TmsBatchSelectionRQ selection) {
    return selection == null
        ? List.of()
        : resolve(projectId, selection, addLimits.getTestPlanMaxTestCases());
  }

  /**
   * Test cases of a selection to add to a manual launch.
   *
   * @param projectId project of the test cases
   * @param selection selection, may be {@code null}
   * @return test case IDs; empty without a selection
   */
  public List<Long> resolveForLaunch(long projectId, TmsBatchSelectionRQ selection) {
    return selection == null
        ? List.of()
        : resolve(projectId, selection, addLimits.getLaunchMaxTestCases());
  }

  private List<Long> resolve(long projectId, TmsBatchSelectionRQ selection, int maxTestCases) {
    var parameters = toParameters(selection.getFilter());
    var filter = TmsTestCaseListFilterSupport.withListConditions(
        FilterCriteriaResolver.buildFilter(TmsTestCase.class, parameters), projectId,
        parameters::get);
    var excludedIds = new HashSet<>(CollectionUtils.emptyIfNull(selection.getExcludedIds()));

    // One more than the limit plus the exclusions: a longer result is over the limit anyway
    var testCaseIds = tmsTestCaseFilterableRepository
        .findIdsByProjectIdAndFilter(projectId, filter, maxTestCases + excludedIds.size() + 1)
        .stream()
        .filter(id -> !excludedIds.contains(id))
        .sorted()
        .toList();
    if (testCaseIds.isEmpty()) {
      throw new ReportPortalException(BAD_REQUEST_ERROR, NO_TEST_CASES);
    }
    if (testCaseIds.size() > maxTestCases) {
      throw new ReportPortalException(BAD_REQUEST_ERROR,
          TOO_MANY_TEST_CASES.formatted(maxTestCases));
    }
    return testCaseIds;
  }

  /**
   * Only filter parameters with a value are accepted: a parameter the list would not apply fails
   * instead of being ignored, so that a mistyped filter never widens the selection to the whole
   * library.
   */
  private static Map<String, String[]> toParameters(Map<String, List<String>> filter) {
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
}
