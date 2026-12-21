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

package com.epam.reportportal.base.core.tms.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.openapitools.jackson.nullable.JsonNullable;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import tools.jackson.databind.json.JsonMapper;

class TmsMilestonePatchRQJsonTest {

  private final JsonMapper mapper = JsonMapper.builder()
      .addModule(new JsonNullableJackson3Module())
      .build();

  @Test
  void absentDates_areUndefined() {
    var rq = mapper.readValue("{\"name\":\"m\"}", TmsMilestonePatchRQ.class);

    assertFalse(rq.getStartDate().isPresent());
    assertFalse(rq.getEndDate().isPresent());
  }

  @Test
  void explicitNullDates_arePresentAndNull() {
    var rq = mapper.readValue("{\"startDate\":null,\"endDate\":null}", TmsMilestonePatchRQ.class);

    assertTrue(rq.getStartDate().isPresent());
    assertTrue(rq.getEndDate().isPresent());
    assertNull(rq.getStartDate().get());
    assertNull(rq.getEndDate().get());
  }

  @Test
  void onlyOneDateNull_fieldsAreIndependent() {
    var rq = mapper.readValue("{\"startDate\":null}", TmsMilestonePatchRQ.class);

    assertTrue(rq.getStartDate().isPresent());
    assertNull(rq.getStartDate().get());
    assertFalse(rq.getEndDate().isPresent());
  }

  @Test
  void dateValues_areParsedAndPresent() {
    var rq = mapper.readValue(
        "{\"startDate\":\"2025-04-01T00:00:00Z\",\"endDate\":1751241599000}", TmsMilestonePatchRQ.class);

    assertTrue(rq.getStartDate().isPresent());
    assertTrue(rq.getEndDate().isPresent());
    assertEquals(Instant.parse("2025-04-01T00:00:00Z"), rq.getStartDate().get());
    assertEquals(Instant.ofEpochMilli(1751241599000L), rq.getEndDate().get());
  }

  @Test
  void builder_defaultsOmittedDatesToUndefined() {
    var now = Instant.now();
    var rq = TmsMilestonePatchRQ.builder().name("m").startDate(JsonNullable.of(now)).build();

    assertTrue(rq.getStartDate().isPresent());
    assertEquals(now, rq.getStartDate().get());
    assertFalse(rq.getEndDate().isPresent());
  }

  @Test
  void undefinedDates_areNotSerialized() {
    var json = mapper.writeValueAsString(new TmsMilestonePatchRQ());

    assertFalse(json.contains("startDate"));
    assertFalse(json.contains("endDate"));
  }
}
