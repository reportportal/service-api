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

package com.epam.reportportal.base.auth.userdetails;

import static org.assertj.core.api.Assertions.assertThat;

import com.epam.reportportal.base.core.auth.TokenBlacklistService;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;

/**
 * The lookups of every JWT request start no transaction.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AuthLookupTransactionTest extends BaseMvcTest {

  private static final String LOGIN = "default@reportportal.internal";

  private final AtomicInteger transactions = new AtomicInteger();

  @Autowired
  private PlatformTransactionManager transactionManager;

  @Autowired
  private TokenBlacklistService tokenBlacklistService;

  @Autowired
  private DefaultUserDetailsService userDetailsService;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  private List<TransactionExecutionListener> originalListeners;

  @BeforeEach
  void countTransactions() {
    transactions.set(0);
    var manager = (AbstractPlatformTransactionManager) transactionManager;
    originalListeners = List.copyOf(manager.getTransactionExecutionListeners());
    manager.setTransactionExecutionListeners(List.of(new TransactionExecutionListener() {
      @Override
      public void beforeBegin(TransactionExecution transaction) {
        transactions.incrementAndGet();
      }
    }));
  }

  @AfterEach
  void restoreListeners() {
    ((AbstractPlatformTransactionManager) transactionManager).setTransactionExecutionListeners(originalListeners);
  }

  @Test
  void revocationIsReadFromTheDatabaseOnEveryCallWithoutTransaction() {
    var subject = "revoked-by-transaction-test";
    var issuedAt = Instant.now().minusSeconds(60);
    assertThat(tokenBlacklistService.isRevoked("jti", subject, issuedAt)).isFalse();
    assertThat(transactions).hasValue(0);

    tokenBlacklistService.revokeSubject(subject);
    transactions.set(0);

    try {
      assertThat(tokenBlacklistService.isRevoked("jti", subject, issuedAt)).isTrue();
      assertThat(transactions).hasValue(0);
    } finally {
      jdbcTemplate.update("DELETE FROM revoked_token WHERE subject = ?", subject);
    }
  }

  @Test
  void userLookupStartsNoTransaction() {
    assertThat(userDetailsService.loadUserByUsername(LOGIN).getUsername()).isEqualTo(LOGIN);
    assertThat(userDetailsService.loadUserByUsername(LOGIN).isEnabled()).isTrue();
    assertThat(transactions).hasValue(0);
  }
}
