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
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class TmsMilestoneCreateRQJsonTest {

  private final JsonMapper mapper = JsonMapper.builder().build();

  @Test
  void allProperties_areBound() {
    var rq = mapper.readValue("{\"name\":\"Release\",\"type\":\"SPRINT\",\"status\":\"TESTING\","
        + "\"startDate\":\"2025-04-01T00:00:00Z\",\"endDate\":1751241599000}", TmsMilestoneCreateRQ.class);

    assertEquals("Release", rq.getName());
    assertEquals(TmsMilestoneType.SPRINT, rq.getType());
    assertEquals(TmsMilestoneStatus.TESTING, rq.getStatus());
    assertEquals(Instant.parse("2025-04-01T00:00:00Z"), rq.getStartDate());
    assertEquals(Instant.ofEpochMilli(1751241599000L), rq.getEndDate());
  }

  @Test
  void absentProperties_areNull() {
    var rq = mapper.readValue("{\"name\":\"Release\"}", TmsMilestoneCreateRQ.class);

    assertNull(rq.getType());
    assertNull(rq.getStatus());
    assertNull(rq.getStartDate());
    assertNull(rq.getEndDate());
  }
}
