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

package com.epam.reportportal.base.infrastructure.persistence.dao.util;

import static com.epam.reportportal.base.infrastructure.persistence.jooq.tables.JLaunch.LAUNCH;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Condition;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.Filter;
import com.epam.reportportal.base.infrastructure.persistence.commons.querygen.FilterCondition;
import com.epam.reportportal.base.infrastructure.persistence.dao.LaunchRepository;
import com.epam.reportportal.base.infrastructure.persistence.dao.TestItemRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.launch.Launch;
import com.epam.reportportal.base.ws.BaseMvcTest;
import java.util.ArrayList;
import java.util.List;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;

/**
 * Checks which statements the driver keeps prepared on the server. The test runs in one transaction, so all statements use
 * the same connection.
 */
@Sql({"/db/golden/golden-read-fill.sql", "/db/golden/golden-attributes-fill.sql"})
class CustomPlanListenerTest extends BaseMvcTest {

  /**
   * More than the default prepare threshold of the driver, which is 5.
   */
  private static final int EXECUTIONS = 8;

  private static final PageRequest PAGE = PageRequest.of(0, 1, Sort.by("startTime", "id"));

  @Autowired
  private DSLContext dsl;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Autowired
  private LaunchRepository launchRepository;

  @Autowired
  private TestItemRepository testItemRepository;

  @Test
  void ordinaryStatementIsKeptPrepared() {
    for (int i = 0; i < EXECUTIONS; i++) {
      dsl.select(LAUNCH.ID).from(LAUNCH).where(LAUNCH.UUID.eq("golden-launch-" + i)).fetch();
    }

    assertEquals(1, preparedStatements("%\"launch\".\"uuid\" = %"));
  }

  @ParameterizedTest
  @CsvSource({"compositeAttribute, env:qa", "attributeKey, env", "attributeValue, qa"})
  void launchPageAndCountAreNotKeptPrepared(String criteria, String value) {
    Filter filter = filter(Launch.class, criteria, value);
    for (int i = 0; i < EXECUTIONS; i++) {
      assertEquals(1, launchRepository.findByFilter(filter, PAGE).getContent().size());
      launchRepository.findAllLatestByFilter(filter, PAGE);
    }

    assertEquals(0, preparedStatements("%\"launch_attribute\".\"launch_id\" = \"public\".\"launch\".\"id\"%"));
  }

  @ParameterizedTest
  @CsvSource({"compositeAttribute, feature:f1", "compositeSystemAttribute, hidden:system", "levelAttribute, feature:f1",
      "attributeKey, feature", "attributeValue, f1", "patternName, golden pattern one", "ticketId, GOLD-1",
      "clusterId, 9011"})
  void itemPageAndCountAreNotKeptPrepared(String criteria, String value) {
    Filter filter = filter(TestItem.class, criteria, value);
    for (int i = 0; i < EXECUTIONS; i++) {
      assertEquals(1, testItemRepository.findByFilter(filter, PAGE).getContent().size());
    }

    assertEquals(0, preparedStatements("%exists (select 1%"));
  }

  private Integer preparedStatements(String pattern) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM pg_prepared_statements WHERE statement LIKE ? AND statement NOT LIKE '%pg_prepared%'",
        Integer.class, pattern);
  }

  private static Filter filter(Class<?> target, String criteria, String value) {
    return new Filter(target,
        new ArrayList<>(List.of(new FilterCondition(Condition.HAS, false, value, criteria))));
  }
}
