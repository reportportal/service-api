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

package com.epam.reportportal.base.core.log.impl;

import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.constant.LogRepositoryConstants;
import com.epam.reportportal.base.infrastructure.persistence.entity.enums.StatusEnum;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.NestedItemPage;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

/**
 * Finds the location of logs in a tree of nested steps: the page number of the log and of each step above it. The tree
 * is read level by level, so the number of queries depends on its depth and not on the number of the steps.
 */
@Component
@RequiredArgsConstructor
class NestedLogLocator {

  private static final int NESTED_STEP_MAX_PAGE_SIZE = 300;

  private static final List<StatusEnum> POSITIVE_STATUSES = Stream.of(StatusEnum.values())
      .filter(StatusEnum::isPositive).toList();

  private final TestItemRepository testItemRepository;

  /**
   * Locates the logs that the loader returns.
   *
   * @param rootId            id of the item where the search starts
   * @param excludePassedLogs {@code true} to skip the steps with a positive status with everything under them
   * @param pageable          sort and page size of the root item, the steps have their own page size
   * @param levelLoader       loads the nested steps and logs of one level of the tree
   * @return logs in the order of the tree
   */
  List<PagedLogResource> locate(Long rootId, boolean excludePassedLogs, Pageable pageable, LevelLoader levelLoader) {
    Map<Long, List<NestedItemPage>> itemsByParent = new HashMap<>();
    Pageable levelPageable = pageable;
    List<Long> parentIds = List.of(rootId);
    while (!parentIds.isEmpty()) {
      List<Long> levelIds = excludePassedLogs
          ? testItemRepository.selectIdsByStatusNotIn(parentIds, POSITIVE_STATUSES) : parentIds;
      if (levelIds.isEmpty()) {
        break;
      }
      Map<Long, List<NestedItemPage>> level = levelLoader.load(levelIds, levelPageable);
      itemsByParent.putAll(level);
      parentIds = level.values().stream().flatMap(Collection::stream).filter(NestedLogLocator::isStep)
          .map(NestedItemPage::getId).toList();
      levelPageable = PageRequest.of(0, NESTED_STEP_MAX_PAGE_SIZE, pageable.getSort());
    }

    List<PagedLogResource> logs = new ArrayList<>();
    collectLogs(rootId, List.of(), itemsByParent, logs);
    return logs;
  }

  private static void collectLogs(Long parentId, List<Map.Entry<Long, Integer>> parentLocation,
      Map<Long, List<NestedItemPage>> itemsByParent, List<PagedLogResource> logs) {
    for (NestedItemPage item : itemsByParent.getOrDefault(parentId, List.of())) {
      List<Map.Entry<Long, Integer>> location = new ArrayList<>(parentLocation);
      location.add(Map.entry(item.getId(), item.getPageNumber()));
      if (isStep(item)) {
        collectLogs(item.getId(), location, itemsByParent, logs);
      } else {
        PagedLogResource log = new PagedLogResource();
        log.setId(item.getId());
        log.setPagesLocation(location);
        logs.add(log);
      }
    }
  }

  private static boolean isStep(NestedItemPage item) {
    return LogRepositoryConstants.ITEM.equals(item.getType());
  }

  /**
   * Loads the nested steps and logs of many parent items with one query.
   */
  @FunctionalInterface
  interface LevelLoader {

    Map<Long, List<NestedItemPage>> load(Collection<Long> parentIds, Pageable pageable);
  }
}
