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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class AfterCommitTest {

  @AfterEach
  void clear() {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }

  @Test
  void runsAtOnceWithoutTransaction() {
    AtomicInteger calls = new AtomicInteger();

    AfterCommit.run("count", calls::incrementAndGet);

    assertEquals(1, calls.get());
  }

  @Test
  void runsOnlyAfterCommit() {
    AtomicInteger calls = new AtomicInteger();
    TransactionSynchronizationManager.initSynchronization();

    AfterCommit.run("count", calls::incrementAndGet);
    assertEquals(0, calls.get());

    TransactionSynchronizationManager.getSynchronizations()
        .forEach(TransactionSynchronization::afterCommit);
    assertEquals(1, calls.get());
  }

  @Test
  void doesNotRunAfterRollback() {
    AtomicInteger calls = new AtomicInteger();
    TransactionSynchronizationManager.initSynchronization();

    AfterCommit.run("count", calls::incrementAndGet);
    TransactionSynchronizationManager.getSynchronizations()
        .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

    assertEquals(0, calls.get());
  }

  @Test
  void logsAFailingAction() {
    assertDoesNotThrow(() -> AfterCommit.run("fail", () -> {
      throw new IllegalStateException("storage down");
    }));
  }
}
