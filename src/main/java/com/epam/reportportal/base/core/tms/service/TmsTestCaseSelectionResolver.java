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

import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_PLAN_ID;
import static com.epam.reportportal.base.infrastructure.persistence.commons.querygen.constant.tms.TmsTestCaseCriteriaConstant.CRITERIA_TMS_TEST_CASE_PROJECT_ID;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.BAD_REQUEST_ERROR;
import static com.epam.reportportal.base.infrastructure.rules.exception.ErrorType.NOT_FOUND;

import com.epam.reportportal.base.core.tms.dto.batch.TmsBatchSelectionRQ;
import com.epam.reportportal.base.core.tms.dto.batch.TmsTestCaseIdsOrSelection;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.ConvertibleCondition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestCaseExecutionRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.TmsTestPlanRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsTestCaseFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsFolderSubtreeFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsTestCaseListFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCase;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.ws.resolver.FilterCriteriaResolver;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Resolves the "select all" selection of a batch request on test cases to test case IDs. The
 * selection carries the filter parameters of the list; they go through the same filter code as
 * the list endpoint, so the IDs are the test cases the list shows, without the excluded ones:
 * <ul>
 *   <li>without {@code testPlanId}: the Test Case Library list;</li>
 *   <li>with {@code testPlanId}: the list of the Test Plan page. {@code uncoveredOnly} then drops
 *   the test cases whose last execution in the plan passed or failed, like the "uncovered tests
 *   only" option of Add to Launch.</li>
 * </ul>
 *
 * <p>Call it inside the transaction of the batch action. Each action has a limit on the number
 * of test cases; an empty selection or a selection over the limit fails with 400 before any
 * change.
 */
@Service
public class TmsTestCaseSelectionResolver {

  static final String TEST_CASES = "test cases";
  static final String TEST_PLAN_NOT_FOUND = "TMS Test Plan with id: %d for project: %d";
  static final String OTHER_TEST_PLAN =
      "The selection is of test plan %d, the request is for test plan %d";
  static final String UNCOVERED_WITHOUT_TEST_PLAN =
      "uncoveredOnly needs the testPlanId of the selection";

  private final TmsTestCaseFilterableRepository tmsTestCaseFilterableRepository;
  private final TmsTestPlanRepository tmsTestPlanRepository;
  private final TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository;
  private final TmsAddTestCasesLimits addLimits;
  private final int editMaxTestCases;
  private final int duplicateMaxTestCases;

  /**
   * Creates the resolver. The limits of a selection that changes or duplicates test cases come
   * from {@code rp.tms.select-all.max-test-cases.edit} and {@code .duplicate}; adding to a test
   * plan or a launch keeps the add-by-folder limits.
   *
   * @param tmsTestCaseFilterableRepository test case lookup by filter
   * @param tmsTestPlanRepository           test plan lookup
   * @param tmsTestCaseExecutionRepository  execution lookup, for the coverage in a test plan
   * @param addLimits                       limits of adding to a test plan or a launch
   * @param editMaxTestCases                maximum test cases deleted, moved or edited at once
   * @param duplicateMaxTestCases           maximum test cases duplicated at once
   */
  public TmsTestCaseSelectionResolver(
      TmsTestCaseFilterableRepository tmsTestCaseFilterableRepository,
      TmsTestPlanRepository tmsTestPlanRepository,
      TmsTestCaseExecutionRepository tmsTestCaseExecutionRepository,
      TmsAddTestCasesLimits addLimits,
      @Value("${rp.tms.select-all.max-test-cases.edit:20000}") int editMaxTestCases,
      @Value("${rp.tms.select-all.max-test-cases.duplicate:5000}") int duplicateMaxTestCases) {
    this.tmsTestCaseFilterableRepository = tmsTestCaseFilterableRepository;
    this.tmsTestPlanRepository = tmsTestPlanRepository;
    this.tmsTestCaseExecutionRepository = tmsTestCaseExecutionRepository;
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
        : resolve(projectId, request.getSelection(), null, editMaxTestCases);
  }

  /**
   * Test cases to remove from a test plan: the IDs of the request, or its selection of the list
   * of this test plan.
   *
   * @param projectId  project of the test cases
   * @param testPlanId test plan of the request
   * @param request    batch request
   * @return test case IDs
   */
  public List<Long> resolveForTestPlanRemoval(long projectId, long testPlanId,
      TmsTestCaseIdsOrSelection request) {
    return request.getSelection() == null
        ? request.getTestCaseIds()
        : resolve(projectId, request.getSelection(), testPlanId, editMaxTestCases);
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
        : resolve(projectId, request.getSelection(), null, duplicateMaxTestCases);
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
        : resolve(projectId, selection, null, addLimits.getTestPlanMaxTestCases());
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
        : resolve(projectId, selection, null, addLimits.getLaunchMaxTestCases());
  }

  private List<Long> resolve(long projectId, TmsBatchSelectionRQ selection,
      Long requestTestPlanId, int maxTestCases) {
    var testPlanId = getTestPlanId(projectId, selection, requestTestPlanId);
    var parameters = TmsBatchSelectionSupport.toParameters(selection.getFilter());
    var filter = FilterCriteriaResolver.buildFilter(TmsTestCase.class, parameters);
    var listFilter = testPlanId == null
        ? TmsTestCaseListFilterSupport.withListConditions(filter, projectId, parameters::get)
        : withTestPlan(TmsFolderSubtreeFilterSupport.withTestFolderSubtree(filter, projectId),
            testPlanId);

    var droppedIds = new HashSet<>(CollectionUtils.emptyIfNull(selection.getExcludedIds()));
    if (selection.isUncoveredOnly()) {
      droppedIds.addAll(
          tmsTestCaseExecutionRepository.findCoveredTestCaseIdsByTestPlanId(testPlanId));
    }
    return TmsBatchSelectionSupport.select(
        limit -> tmsTestCaseFilterableRepository.findIdsByProjectIdAndFilter(projectId,
            listFilter, limit),
        droppedIds, maxTestCases, TEST_CASES);
  }

  /**
   * The test plan whose list the selection is of: the plan of the request, or the plan of the
   * selection; {@code null} for the Test Case Library list.
   */
  private Long getTestPlanId(long projectId, TmsBatchSelectionRQ selection,
      Long requestTestPlanId) {
    var selectionTestPlanId = selection.getTestPlanId();
    if (requestTestPlanId != null && selectionTestPlanId != null
        && !Objects.equals(requestTestPlanId, selectionTestPlanId)) {
      throw new ReportPortalException(BAD_REQUEST_ERROR,
          OTHER_TEST_PLAN.formatted(selectionTestPlanId, requestTestPlanId));
    }
    var testPlanId = requestTestPlanId != null ? requestTestPlanId : selectionTestPlanId;
    if (testPlanId == null) {
      if (selection.isUncoveredOnly()) {
        throw new ReportPortalException(BAD_REQUEST_ERROR, UNCOVERED_WITHOUT_TEST_PLAN);
      }
      return null;
    }
    if (!Boolean.TRUE.equals(tmsTestPlanRepository.existsByIdAndProject_Id(testPlanId,
        projectId))) {
      throw new ReportPortalException(NOT_FOUND,
          TEST_PLAN_NOT_FOUND.formatted(testPlanId, projectId));
    }
    return testPlanId;
  }

  /**
   * The list of a test plan: the filter of the request in the plan, as the list endpoint of the
   * plan builds it. Test plan and project criteria of the request are dropped, like the plan list
   * drops them: the plan comes from the request or the selection, the project from the path.
   */
  private static Filter withTestPlan(Filter filter, long testPlanId) {
    var conditions = new ArrayList<ConvertibleCondition>(filter.getFilterConditions().stream()
        .filter(condition -> !(condition instanceof FilterCondition filterCondition
            && (CRITERIA_TMS_TEST_CASE_PLAN_ID.equals(filterCondition.getSearchCriteria())
            || CRITERIA_TMS_TEST_CASE_PROJECT_ID.equals(filterCondition.getSearchCriteria()))))
        .toList());
    conditions.add(new FilterCondition(Condition.EQUALS, false, String.valueOf(testPlanId),
        CRITERIA_TMS_TEST_CASE_PLAN_ID));
    return new Filter(TmsTestCase.class, conditions);
  }
}
