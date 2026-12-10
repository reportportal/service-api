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

import com.epam.reportportal.base.core.tms.dto.batch.BatchDeleteTestCaseExecutionsRQ;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.filterable.TmsTestCaseExecutionFilterableRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.tms.util.TmsFolderSubtreeFilterSupport;
import com.epam.reportportal.base.infrastructure.persistence.entity.tms.TmsTestCaseExecution;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.epam.reportportal.base.ws.resolver.FilterCriteriaResolver;
import java.util.HashSet;
import java.util.List;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Resolves the "select all" selection of a batch request on the executions of a manual launch to
 * execution IDs. The selection carries the filter parameters of the execution list of the launch;
 * they go through the same filter code as the list endpoint, so the IDs are the executions the
 * list shows, without the excluded ones.
 *
 * <p>Call it inside the transaction of the batch action. An empty selection or a selection over
 * {@code rp.tms.select-all.max-executions} fails with 400 before any change.
 */
@Service
public class TmsTestCaseExecutionSelectionResolver {

  static final String EXECUTIONS = "executions";
  static final String NOT_FOR_EXECUTIONS =
      "testPlanId and uncoveredOnly do not apply to a selection of executions";

  private final TmsTestCaseExecutionFilterableRepository tmsTestCaseExecutionFilterableRepository;
  private final int maxExecutions;

  /**
   * Creates the resolver.
   *
   * @param tmsTestCaseExecutionFilterableRepository execution lookup by filter
   * @param maxExecutions                            maximum executions deleted at once
   */
  public TmsTestCaseExecutionSelectionResolver(
      TmsTestCaseExecutionFilterableRepository tmsTestCaseExecutionFilterableRepository,
      @Value("${rp.tms.select-all.max-executions:5000}") int maxExecutions) {
    this.tmsTestCaseExecutionFilterableRepository = tmsTestCaseExecutionFilterableRepository;
    this.maxExecutions = maxExecutions;
  }

  /**
   * Executions to delete: the IDs of the request, or its selection of the list of the launch.
   *
   * @param launchId launch of the executions
   * @param request  batch request
   * @return execution IDs
   */
  public List<Long> resolveForDelete(long launchId, BatchDeleteTestCaseExecutionsRQ request) {
    var selection = request.getSelection();
    if (selection == null) {
      return request.getExecutionIds();
    }
    if (selection.getTestPlanId() != null || selection.isUncoveredOnly()) {
      throw new ReportPortalException(BAD_REQUEST_ERROR, NOT_FOR_EXECUTIONS);
    }
    var parameters = TmsBatchSelectionSupport.toParameters(selection.getFilter());
    var filter = TmsFolderSubtreeFilterSupport.withLaunchFolderSubtree(
        FilterCriteriaResolver.buildFilter(TmsTestCaseExecution.class, parameters), launchId);
    return TmsBatchSelectionSupport.select(
        limit -> tmsTestCaseExecutionFilterableRepository.findIdsByLaunchIdAndFilter(launchId,
            filter, limit),
        new HashSet<>(CollectionUtils.emptyIfNull(selection.getExcludedIds())), maxExecutions,
        EXECUTIONS);
  }
}
