/*
 * Copyright 2019 EPAM Systems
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

package com.epam.reportportal.base.core.log.impl;

import com.epam.reportportal.base.core.log.impl.GetLogHandlerImpl.LogLocationParams;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Queryable;
import com.epam.reportportal.base.infrastructure.persistence.dao.LogRepository;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

/**
 * Collects logs recursively with page locations for search functionality.
 */
@Component
@RequiredArgsConstructor
public class LogSearchCollector {

  private static final int MATCHING_LOGS_PAGE_SIZE = 300;

  private final LogRepository logRepository;
  private final NestedLogLocator nestedLogLocator;

  /**
   * Collects all matching logs with their page locations.
   *
   * @param parentId          parent item ID
   * @param params            log location parameters
   * @param filterWithMessage filter including message search criteria
   * @param filterNoMessage   filter without message criteria (for correct page numbering)
   * @param pageable          pagination settings (used for sorting and page size calculation)
   * @return list of all matching logs with page locations
   */
  public List<PagedLogResource> collect(Long parentId, LogLocationParams params,
      Queryable filterWithMessage, Queryable filterNoMessage, Pageable pageable) {

    Pageable matchingLogsPage = PageRequest.of(0, MATCHING_LOGS_PAGE_SIZE, pageable.getSort());
    return nestedLogLocator.locate(parentId, params.excludePassedLogs(), pageable,
        (parentIds, levelPageable) -> {
          Set<Long> matchingLogIds = logRepository.findFirstPageLogIds(parentIds, params.excludeEmptySteps(),
              filterWithMessage, matchingLogsPage);
          return logRepository.findNestedItemsWithLogs(parentIds, params.excludeEmptySteps(), filterNoMessage,
              levelPageable, matchingLogIds);
        });
  }
}
