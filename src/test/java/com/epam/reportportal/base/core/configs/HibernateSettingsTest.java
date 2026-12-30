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

package com.epam.reportportal.base.core.configs;

import static org.assertj.core.api.Assertions.assertThat;

import com.epam.reportportal.base.ws.BaseMvcTest;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.type.SqlTypes;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The entity manager factory is built by hand, so the settings are checked on the running factory.
 */
class HibernateSettingsTest extends BaseMvcTest {

  @Autowired
  private EntityManagerFactory entityManagerFactory;

  @Test
  void batchSettingsReachHibernate() {
    var options = entityManagerFactory.unwrap(SessionFactoryImplementor.class).getSessionFactoryOptions();

    assertThat(options.getJdbcBatchSize()).isEqualTo(25);
    assertThat(options.isOrderInsertsEnabled()).isTrue();
    assertThat(options.isOrderUpdatesEnabled()).isTrue();
  }

  @Test
  void lazyAssociationsAreLoadedInBatches() {
    var options = entityManagerFactory.unwrap(SessionFactoryImplementor.class).getSessionFactoryOptions();

    assertThat(options.getDefaultBatchFetchSize()).isEqualTo(100);
  }

  @Test
  void timestampHandlingKeepsTheHibernateDefaults() {
    var options = entityManagerFactory.unwrap(SessionFactoryImplementor.class).getSessionFactoryOptions();

    assertThat(options.getJdbcTimeZone()).isNull();
    assertThat(options.getPreferredSqlTypeCodeForInstant()).isEqualTo(SqlTypes.TIMESTAMP_UTC);
  }
}
