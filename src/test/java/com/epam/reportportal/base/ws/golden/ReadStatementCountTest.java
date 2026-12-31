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

package com.epam.reportportal.base.ws.golden;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.epam.reportportal.base.infrastructure.persistence.entity.user.UserRole;
import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
import java.util.concurrent.atomic.AtomicLong;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.jooq.DSLContext;
import org.jooq.ExecuteContext;
import org.jooq.ExecuteListener;
import org.jooq.ExecuteListenerProvider;
import org.jooq.impl.DefaultExecuteListenerProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.jdbc.Sql;

/**
 * Checks that the number of SQL statements of the read endpoints does not grow with the size of the page.
 */
@Sql("/db/golden/golden-read-fill.sql")
class ReadStatementCountTest extends BaseMvcTest {

  @Autowired
  private DSLContext dsl;

  @Autowired
  private EntityManagerFactory entityManagerFactory;

  @PersistenceContext
  private EntityManager entityManager;

  private final AtomicLong jooqStatements = new AtomicLong();
  private ExecuteListenerProvider[] listenerProviders;
  private boolean statisticsEnabled;

  @BeforeEach
  void startCounting() {
    listenerProviders = dsl.configuration().executeListenerProviders();
    ExecuteListenerProvider[] withCounter = new ExecuteListenerProvider[listenerProviders.length + 1];
    System.arraycopy(listenerProviders, 0, withCounter, 0, listenerProviders.length);
    withCounter[listenerProviders.length] = new DefaultExecuteListenerProvider(new ExecuteListener() {
      @Override
      public void executeStart(ExecuteContext ctx) {
        jooqStatements.incrementAndGet();
      }
    });
    dsl.configuration().set(withCounter);
    statisticsEnabled = statistics().isStatisticsEnabled();
    statistics().setStatisticsEnabled(true);
  }

  @AfterEach
  void stopCounting() {
    dsl.configuration().set(listenerProviders);
    statistics().setStatisticsEnabled(statisticsEnabled);
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "/v1/golden/launch?page.size=25&page.sort=startTime,DESC                                              | 6",
      "/v1/golden/launch/latest?page.size=25&page.sort=startTime,DESC                                       | 6",
      "/v1/golden/item/v2?providerType=launch&launchId=9001&page.size=50&page.sort=startTime,ASC            | 9",
      "/v1/golden/item/history?filter.eq.launchId=9025&historyDepth=10&page.size=20                         | 12",
      "/v1/project/golden                                                                                   | 10",
      "/v1/project/golden/users?page.size=20&page.sort=fullName,ASC                                         | 8",
      "/v1/golden/log/nested/1001011?page.size=50&page.sort=logTime,ASC                                     | 10",
      "/v1/golden/log/locations/1001011?page.size=50&page.sort=logTime,ASC                                  | 11"
  })
  void statementsDoNotDependOnThePageSize(String url, long limit) throws Exception {
    String token = oAuthHelper.createAccessToken("golden2@example.com", "erebus", UserRole.USER);
    // fills the caches of the authentication
    mockMvc.perform(get(url).with(token(token))).andExpect(status().isOk());

    entityManager.clear();
    statistics().clear();
    jooqStatements.set(0);
    mockMvc.perform(get(url).with(token(token))).andExpect(status().isOk());

    long statements = statistics().getPrepareStatementCount() + jooqStatements.get();
    assertTrue(statements <= limit, () -> statements + " statements for " + url);
  }

  private Statistics statistics() {
    return entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
  }
}
