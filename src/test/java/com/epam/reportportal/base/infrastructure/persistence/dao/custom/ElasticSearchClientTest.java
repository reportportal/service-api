package com.epam.reportportal.base.infrastructure.persistence.dao.custom;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

class ElasticSearchClientTest {

  @ParameterizedTest
  @CsvSource({
      "2024-03-14T22:16:50.529754267, 2024-03-14T22:16:50.529754267Z",
      "2024-03-14T22:16:50.529754, 2024-03-14T22:16:50.529754Z",
      "2024-03-14T22:16:50.529, 2024-03-14T22:16:50.529Z",
      "2024-03-14T22:16:50, 2024-03-14T22:16:50Z",
      "2024-03-14T22:16:50.529754267Z, 2024-03-14T22:16:50.529754267Z",
      "2024-03-14T23:16:50.5+01:00, 2024-03-14T22:16:50.5Z"
  })
  void parsesStoredTimestamps(String stored, String expected) {
    assertEquals(Instant.parse(expected), ElasticSearchClient.parseTimestamp(stored));
  }

  @Test
  void parsesTimestampWrittenByJsonMapper() {
    Instant logTime = Instant.parse("2024-03-14T22:16:50.529754267Z");
    String stored = (String) JsonMapper.builder().build()
        .readValue(JsonMapper.builder().build().writeValueAsString(Map.of("t", logTime)), Map.class)
        .get("t");

    assertEquals(logTime, ElasticSearchClient.parseTimestamp(stored));
  }
}
