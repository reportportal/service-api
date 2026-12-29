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

package com.epam.reportportal.base.core.hierarchy.impl;

import static com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum.FAILED;
import static java.util.Optional.ofNullable;

import com.epam.reportportal.base.core.hierarchy.AbstractFinishHierarchyHandler;
import com.epam.reportportal.base.core.item.impl.IssueTypeHandler;
import com.epam.reportportal.base.core.item.impl.retry.RetryHandler;
import com.epam.reportportal.base.core.item.impl.status.ChangeStatusHandler;
import com.epam.reportportal.base.core.statistics.TestItemStatisticsService;
import com.epam.reportportal.base.infrastructure.persistence.dao.IssueEntityRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchAttributeRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.ReportingItemQueries;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Handles finishing a hierarchy of test items by propagating finish requests up the hierarchy.
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
@Service("finishTestItemHierarchyHandler")
public class FinishTestItemHierarchyHandler extends AbstractFinishHierarchyHandler<TestItem> {

  public FinishTestItemHierarchyHandler(LaunchRepository launchRepository,
      TestItemRepository testItemRepository,
      IssueEntityRepository issueEntityRepository,
      LaunchAttributeRepository launchAttributeRepository,
      RetryHandler retryHandler,
      IssueTypeHandler issueTypeHandler, ChangeStatusHandler changeStatusHandler,
      TestItemStatisticsService statisticsService,
      ReportingItemQueries reportingItemQueries) {
    super(launchRepository,
        testItemRepository,
        issueEntityRepository,
        launchAttributeRepository,
        retryHandler,
        issueTypeHandler,
        changeStatusHandler,
        statisticsService,
        reportingItemQueries
    );
  }

  @Override
  protected boolean isIssueRequired(StatusEnum status, TestItem testItem) {
    return FAILED.equals(status) || ofNullable(testItem.getLaunchId()).map(
            launchId -> evaluateSkippedAttributeValue(status, launchId))
        .orElse(false);
  }

  @Override
  protected List<Long> getItemIds(boolean hasChildren, TestItem testItem) {
    return hasChildren ?
        testItemRepository.findIdsByHasChildrenAndLaunchIdAndParentPathAndStatusOrderedByPathLevel(
            testItem.getLaunchId(),
            testItem.getPath(),
            StatusEnum.IN_PROGRESS
        ) :
        testItemRepository.findIdsByNotHasChildrenAndLaunchIdAndParentPathAndStatus(
            testItem.getLaunchId(),
            testItem.getPath(),
            StatusEnum.IN_PROGRESS
        );
  }

  @Override
  protected Long getLaunchId(TestItem testItem) {
    return testItem.getLaunchId();
  }

}
