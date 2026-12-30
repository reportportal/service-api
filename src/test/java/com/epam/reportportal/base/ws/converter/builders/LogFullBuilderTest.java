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

package com.epam.reportportal.base.ws.converter.builders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.epam.reportportal.base.infrastructure.persistence.entity.item.TestItem;
import com.epam.reportportal.base.infrastructure.persistence.entity.log.LogFull;
import com.epam.reportportal.base.reporting.SaveLogRQ;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;

/**
 * @author <a href="mailto:ihar_kahadouski@epam.com">Ihar Kahadouski</a>
 */
class LogFullBuilderTest {

  @Test
  void logBuilder() {
    final SaveLogRQ createLogRQ = new SaveLogRQ();
    final String message = "message";
    createLogRQ.setMessage(message);
    createLogRQ.setLevel("ERROR");
    final Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    createLogRQ.setLogTime(Instant.now());
    TestItem item = new TestItem();
    item.setItemId(1L);
    item.setUniqueId("uuid");

    final LogFull logFull = new LogFullBuilder()
        .addSaveLogRq(createLogRQ)
        .addTestItem(item)
        .addLevel(40000)
        .get();

    assertEquals(message, logFull.getLogMessage());
    assertEquals(40000, (int) logFull.getLogLevel());
    assertEquals(now.truncatedTo(ChronoUnit.SECONDS),
        logFull.getLogTime().truncatedTo(ChronoUnit.SECONDS));
    assertThat(logFull.getTestItem()).isEqualToComparingFieldByField(item);
  }

  @Test
  void onlyNulCharactersOfTheMessageAreReplaced() {
    assertEquals(" a\uFFFDb\uFFFD", message(" a\0b\0"));
    assertEquals("NULL", message(null));
    final String colored = "\u001B[31mred\u001B[0m\u0001\r\n";
    assertSame(colored, message(colored));
  }

  private static String message(String message) {
    final SaveLogRQ request = new SaveLogRQ();
    request.setMessage(message);
    return new LogFullBuilder().addSaveLogRq(request).get().getLogMessage();
  }
}
