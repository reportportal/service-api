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

package com.epam.reportportal.base.infrastructure.persistence.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Runs storage side effects only after the database changes they belong to are committed, so a
 * rolled-back transaction never leaves rows that point to removed files.
 */
@Slf4j
public final class AfterCommit {

  private AfterCommit() {
  }

  /**
   * Runs the action after the current transaction commits. Without an active transaction the action
   * runs at once. A failing action is logged and does not affect the committed transaction.
   *
   * @param description what the action does, for the log
   * @param action      the action to run
   */
  public static void run(String description, Runnable action) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          runSafely(description, action);
        }
      });
    } else {
      runSafely(description, action);
    }
  }

  private static void runSafely(String description, Runnable action) {
    try {
      action.run();
    } catch (RuntimeException e) {
      log.error("Unable to {}", description, e);
    }
  }
}
