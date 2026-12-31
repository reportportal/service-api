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

package com.epam.reportportal.base.core.analyzer.auto.impl;

import com.epam.reportportal.base.core.analyzer.auto.LogIndexer;
import com.epam.reportportal.base.core.project.config.ProjectConfigProvider;
import com.epam.reportportal.base.infrastructure.persistence.util.AfterCommit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Updates the analyzer index for items whose status or issue was changed, outside the transaction that changed them.
 * The calls to the analyzer (a request to RabbitMQ management, messages, a read of the launch, the items and their
 * logs) must not run under the lock of the launch that the transaction holds.
 * <p>
 * With a transaction: nothing is sent before the commit and nothing after a rollback; after the commit one task goes
 * to {@code itemIndexExecutor}. Without a transaction the task runs at once in the calling thread. The task removes
 * the items from the index and then indexes what is committed at that moment and can be indexed, always both and in
 * this order: tasks of one item run on several threads (this one, the listener of {@code IssueResolvedEvent}), and
 * a removal that came last would leave an item with an issue out of the index. A failure is logged and never
 * reaches the caller.
 */
@Slf4j
@Component
public class ItemIndexAfterCommit {

  private final LogIndexer logIndexer;
  private final ProjectConfigProvider projectConfigProvider;
  private final TaskExecutor executor;

  public ItemIndexAfterCommit(LogIndexer logIndexer, ProjectConfigProvider projectConfigProvider,
      @Qualifier("itemIndexExecutor") TaskExecutor executor) {
    this.logIndexer = logIndexer;
    this.projectConfigProvider = projectConfigProvider;
    this.executor = executor;
  }

  /**
   * Removes the items from the index, then indexes them again. The ids are copied, the caller may change its list.
   *
   * @param projectId project of the items
   * @param launchId  launch of the items
   * @param itemIds   ids of the items; those that cannot be indexed (no issue, no error logs) are only removed
   */
  public void reindex(Long projectId, Long launchId, Collection<Long> itemIds) {
    List<Long> ids = List.copyOf(itemIds);
    Runnable task = () -> {
      try {
        logIndexer.indexItemsRemoveAsync(projectId, ids);
        logIndexer.indexItemsLogs(projectId, launchId, new ArrayList<>(ids),
            AnalyzerUtils.getAnalyzerConfig(projectConfigProvider.provide(projectId)));
      } catch (RuntimeException e) {
        log.error("Unable to update the analyzer index of project {} for items {}", projectId, ids, e);
      }
    };
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      AfterCommit.run("hand over the analyzer index update of items " + ids, () -> executor.execute(task));
    } else {
      task.run();
    }
  }
}
