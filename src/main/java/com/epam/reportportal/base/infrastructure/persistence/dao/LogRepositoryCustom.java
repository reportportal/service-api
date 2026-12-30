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

package com.epam.reportportal.base.infrastructure.persistence.dao;

import com.epam.reportportal.base.infrastructure.model.analyzer.IndexLog;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Queryable;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.NestedItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.NestedItemPage;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.Log;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Paged and nested log search, statistics, and streams.
 *
 * @author Pavel Bortnik
 */
public interface LogRepositoryCustom extends FilterableRepository<Log> {

  /**
   * Load specified number of last logs for specified test item. binaryData field will be loaded if it specified in
   * appropriate input parameter, all other fields will be fully loaded.
   *
   * @param limit  Max count of logs to be loaded
   * @param itemId Test Item log belongs to
   * @return Found logs
   */
  List<Log> findByTestItemId(Long itemId, int limit);

  /**
   * Load specified number of last logs for specified test item. binaryData field will be loaded if it specified in
   * appropriate input parameter, all other fields will be fully loaded.
   *
   * @param itemId Test Item log belongs to
   * @return Found logs
   */
  List<Log> findByTestItemId(Long itemId);

  /**
   * @param launchId {@link} ID of the {@link Launch} to search {@link Log} under
   * @param itemIds  {@link List} of the {@link Log#getTestItem()} IDs
   * @param logLevel {@link Log#getLogLevel()}
   * @return {@link List} of {@link Log}
   */
  List<Log> findAllUnderTestItemByLaunchIdAndTestItemIdsAndLogLevelGte(Long launchId,
      List<Long> itemIds, int logLevel);

  /**
   * Find logs as {@link IndexLog} under {@link TestItem} and group by {@link Log#getTestItem()} ID
   *
   * @param launchId {@link} ID of the {@link Launch} to search {@link Log} under
   * @param itemIds  {@link List} of the {@link Log#getTestItem()} IDs
   * @param logLevel {@link Log#getLogLevel()}
   * @return {@link List} of {@link Log}
   */
  Map<Long, List<IndexLog>> findAllIndexUnderTestItemByLaunchIdAndTestItemIdsAndLogLevelGte(
      Long launchId, List<Long> itemIds,
      int logLevel);

  /**
   * Find n latest logs for item
   *
   * @param launchId {@link} ID of the {@link Launch} to search {@link Log} under
   * @param itemId   {@link List} of the {@link Log#getTestItem()} IDs
   * @param logLevel {@link Log#getLogLevel()}
   * @param limit    Number of logs to be fetch
   * @return {@link List} of {@link Log}
   */
  List<Log> findLatestUnderTestItemByLaunchIdAndTestItemIdsAndLogLevelGte(Long launchId,
      Long itemId, int logLevel, int limit);

  /**
   * @param launchId {@link} ID of the {@link Launch} to search {@link Log} under
   * @param itemIds  {@link List} of the {@link Log#getTestItem()} IDs
   * @param limit    Max count of {@link Log} to be loaded
   * @return {@link List} of {@link Log}
   */
  List<Log> findAllUnderTestItemByLaunchIdAndTestItemIdsWithLimit(Long launchId, List<Long> itemIds,
      int limit);

  List<Long> findIdsByFilter(Queryable filter);

  /**
   * Loads logs together with their attachments with one query. The logs are not managed entities, the test item and the
   * launch have only their ids.
   *
   * @param ids ids of the logs
   * @return existing logs, the order is not defined
   */
  List<Log> findAllWithAttachmentsByIds(Collection<Long> ids);

  /**
   * True if the {@link TestItem} with matching 'status' and 'launchId' has {@link Log}'s with {@link Log#lastModified}
   * up to the current point of time minus provided 'period'
   *
   * @param period   {@link Duration}
   * @param launchId {@link Launch#id}
   * @param statuses {@link StatusEnum}
   * @return true if logs(the log) exist(exists)
   */
  boolean hasLogsAddedLately(Duration period, Long launchId, StatusEnum... statuses);

  /**
   * Retrieve {@link Log} and {@link TestItem} entities' ids, differentiated by entity type
   * <p>
   * {@link Log} and {@link TestItem} entities filtered and sorted on the DB level and returned as UNION parsed into the
   * {@link NestedItem} entity
   *
   * @param parentId          {@link TestItem#itemId} of the parent item
   * @param filter            {@link Queryable}
   * @param excludeEmptySteps Exclude steps without content (logs and child items)
   * @param excludeLogs       Exclude logs selection
   * @param pageable          {@link Pageable}
   * @return {@link Page} with {@link NestedItem} as content
   */
  Page<NestedItem> findNestedItems(Long parentId, boolean excludeEmptySteps, boolean excludeLogs,
      Queryable filter, Pageable pageable);

  /**
   * Retrieve the nested steps of many parent items and their error logs, with the page where each of them is located.
   * The pages are counted for all logs that match the filter, not only for the error ones.
   *
   * @param parentIds         {@link TestItem#itemId} of the parent items
   * @param excludeEmptySteps Exclude steps without content (logs and child items)
   * @param filter            {@link Queryable}
   * @param pageable          sort and page size
   * @return sorted {@link NestedItemPage}s by the id of the parent item
   */
  Map<Long, List<NestedItemPage>> findNestedItemsWithErrorLogs(Collection<Long> parentIds,
      boolean excludeEmptySteps, Queryable filter, Pageable pageable);

  /**
   * The same as {@link #findNestedItemsWithErrorLogs}, but with the given logs instead of the error ones.
   *
   * @param parentIds         {@link TestItem#itemId} of the parent items
   * @param excludeEmptySteps Exclude steps without content (logs and child items)
   * @param filter            {@link Queryable}
   * @param pageable          sort and page size
   * @param logIds            ids of the logs to return
   * @return sorted {@link NestedItemPage}s by the id of the parent item
   */
  Map<Long, List<NestedItemPage>> findNestedItemsWithLogs(Collection<Long> parentIds,
      boolean excludeEmptySteps, Queryable filter, Pageable pageable, Collection<Long> logIds);

  /**
   * Retrieve ids of the logs that are on the first page of nested steps and logs of each parent item.
   *
   * @param parentIds         {@link TestItem#itemId} of the parent items
   * @param excludeEmptySteps Exclude steps without content (logs and child items)
   * @param filter            {@link Queryable}
   * @param pageable          sort and page size
   * @return log ids
   */
  Set<Long> findFirstPageLogIds(Collection<Long> parentIds, boolean excludeEmptySteps, Queryable filter,
      Pageable pageable);

  /**
   * Retrieves log message of specified test item with log level greater or equals than {@code level}
   *
   * @param launchId @link TestItem#getLaunchId()}
   * @param itemId   ID of {@link Log#getTestItem()}
   * @param path     {@link TestItem#getPath()}
   * @param level    log level
   * @return {@link List} of {@link String} of log messages
   */
  List<String> findMessagesByLaunchIdAndItemIdAndPathAndLevelGte(Long launchId, Long itemId,
      String path, Integer level);


  /**
   * Returns log ids with page numbers calculated in DB using provided pageable (sort + size).
   *
   * @param filter   log filter
   * @param pageable page + sort used for page number calculation
   * @return list of entries (logId, pageNumber, logLevel)
   */
  List<LogPageEntry> findLogIdsWithPage(Queryable filter, Pageable pageable);

  int deleteByProjectId(Long projectId);

  record LogPageEntry(Long id, Integer pageNumber, Integer logLevel) {

  }
}
