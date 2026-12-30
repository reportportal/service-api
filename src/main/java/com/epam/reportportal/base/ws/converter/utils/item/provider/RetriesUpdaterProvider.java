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

package com.epam.reportportal.base.ws.converter.utils.item.provider;

import static java.util.stream.Collectors.groupingBy;

import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.reporting.TestItemResource;
import com.epam.reportportal.base.ws.converter.utils.ResourceUpdater;
import com.epam.reportportal.base.ws.converter.utils.ResourceUpdaterProvider;
import com.epam.reportportal.base.ws.converter.utils.item.content.TestItemUpdaterContent;
import com.epam.reportportal.base.ws.converter.utils.item.updater.RetriesUpdater;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Supplies updaters that enrich test item resources with retry relationships.
 *
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
@Service
public class RetriesUpdaterProvider
    implements ResourceUpdaterProvider<TestItemUpdaterContent, TestItemResource> {

  private final TestItemRepository testItemRepository;

  @Autowired
  public RetriesUpdaterProvider(TestItemRepository testItemRepository) {
    this.testItemRepository = testItemRepository;
  }

  @Override
  public ResourceUpdater<TestItemResource> retrieve(TestItemUpdaterContent updaterContent) {
    List<Long> retryOfIds = updaterContent.getTestItems().stream().filter(TestItem::isHasRetries)
        .map(TestItem::getItemId).collect(Collectors.toList());
    if (retryOfIds.isEmpty()) {
      return RetriesUpdater.of(Map.of());
    }
    Map<Long, List<TestItem>> retriesMapping = testItemRepository.selectRetries(retryOfIds).stream()
        .collect(groupingBy(TestItem::getRetryOf));
    return RetriesUpdater.of(retriesMapping);
  }
}
