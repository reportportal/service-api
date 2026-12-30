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

package com.epam.reportportal.base.reporting.databind;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAccessor;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

/**
 * Compares {@link MultiFormatDateDeserializer} with its first version, which found the format by catching exceptions.
 */
class MultiFormatDateDeserializerEquivalenceTest {

  private final JsonMapper actual = mapper(new MultiFormatDateDeserializer());
  private final JsonMapper expected = mapper(new ExceptionDrivenDeserializer());

  @ParameterizedTest
  @ValueSource(strings = {
      "\"2024-03-01T20:24:09Z\"", "\"2024-03-01T20:24Z\"", "\"2024-03-01T20:24:09.930987Z\"",
      "\"2024-03-01T20:24:09.930987654Z\"", "\"2024-03-01t20:24:09z\"",
      "\"2024-03-01T20:24:09.930+00:00\"", "\"2024-03-01T19:24:09.930-01:00\"", "\"2024-03-01T19:24:09.930+05:30\"",
      "\"2024-03-01T19:24:09.930+01\"", "\"2024-03-01T19:24:09.930+0100\"", "\"2024-03-01T19:24:09.930987+0100\"",
      "\"2024-03-01T20:24:09+01:00[Europe/Paris]\"", "\"2024-07-01T20:24:09[Europe/Paris]\"",
      "\"2024-03-01T20:24:09\"", "\"2024-03-01T20:24\"", "\"2024-03-01T20:24:09.9\"",
      "\"2024-03-01T20:24:09.930987654\"", "\"2024-03-01 20:24:09\"", "\"2024-03-01 20:24:09.930\"",
      "\"2024-03-01 20:24\"", "\"2024-03-01\"", "\"2024-02-30T20:24:09Z\"", "\"2024-02-30 20:24:09\"",
      "\"2024-13-01T20:24:09Z\"", "\"2024-03-01T24:00:00Z\"", "\"2024-03-01T23:59:60Z\"",
      "\"Fri, 1 Mar 2024 20:24:09 GMT\"", "\"Fri, 01 Mar 2024 20:24:09 +0100\"", "\"1 Mar 2024 20:24:09 GMT\"",
      "\"Mon, 1 Mar 2024 20:24:09 GMT\"", "\"+12024-03-01T20:24:09Z\"", "\"-0001-03-01T20:24:09Z\"",
      "\"1709324649930\"", "\"-1709324649930\"", "\"+1709324649930\"", "\"0\"", "\"-0\"", "\"0001709324649930\"",
      "\"9223372036854775807\"", "\"-9223372036854775808\"", "\"9223372036854775808\"", "\"99999999999999999999\"",
      "\"\\u0661\\u0662\\u0663\"", "\"\"", "\" \"", "\"-\"", "\"+\"", "\" 1709324649930\"", "\"1709324649930 \"",
      "\"1709324649930.5\"", "\"1e3\"", "\"0x10\"", "\"abc\"", "\"2024-03-01T20:24:09Z trailing\"",
      "\"2024-03-01T20:24:09+45:96\"",
      "1709324649930", "-5", "0", "1709324649930.7", "1e3", "99999999999999999999", "true", "null", "{}", "[]",
      "{\"a\":1}", "[1709324649930]"
  })
  void sameResultForKnownShapes(String json) {
    assertThat(read(actual, json)).isEqualTo(read(expected, json));
  }

  @Test
  void sameResultForRandomDates() {
    var random = new Random(20);
    var formats = List.of(DateTimeFormatter.RFC_1123_DATE_TIME, DateTimeFormatter.ISO_OFFSET_DATE_TIME,
        DateTimeFormatter.ISO_ZONED_DATE_TIME, DateTimeFormatter.ISO_LOCAL_DATE_TIME, DateTimeFormatter.ISO_INSTANT,
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"), DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXX"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSZ"));
    var zones = List.of("UTC", "Europe/Paris", "America/New_York", "Asia/Kolkata", "+03:00", "Z");
    for (int i = 0; i < 20_000; i++) {
      var date = Instant.ofEpochSecond(random.nextLong(0, 4_000_000_000L), random.nextInt(1_000_000_000))
          .atZone(ZoneId.of(zones.get(random.nextInt(zones.size()))));
      var text = new StringBuilder(formats.get(random.nextInt(formats.size())).format(date));
      if (random.nextInt(4) == 0) {
        text.setCharAt(random.nextInt(text.length()), "0123456789-+:.TZ ".charAt(random.nextInt(17)));
      }
      var json = '"' + text.toString() + '"';
      assertThat(read(actual, json)).as(json).isEqualTo(read(expected, json));
    }
  }

  private static Object read(JsonMapper mapper, String json) {
    try {
      return String.valueOf(mapper.readValue(json, Instant.class));
    } catch (Exception e) {
      return e.getClass().getName() + ": " + e.getMessage();
    }
  }

  private static JsonMapper mapper(ValueDeserializer<Instant> deserializer) {
    return JsonMapper.builder().addModule(new SimpleModule().addDeserializer(Instant.class, deserializer)).build();
  }

  private static class ExceptionDrivenDeserializer extends ValueDeserializer<Instant> {

    private static final List<DateTimeFormatter> FORMATS = List.of(
        DateTimeFormatter.RFC_1123_DATE_TIME,
        DateTimeFormatter.ISO_OFFSET_DATE_TIME,
        DateTimeFormatter.ISO_DATE_TIME,
        DateTimeFormatter.ISO_LOCAL_DATE_TIME,
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("UTC")),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXX"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSZ").withZone(ZoneOffset.UTC));

    @Override
    public Instant deserialize(JsonParser parser, DeserializationContext context) {
      try {
        long longDate = parser.getLongValue();
        if (parser.getString() == null) {
          return Instant.ofEpochMilli(longDate).truncatedTo(ChronoUnit.MICROS);
        }
      } catch (Exception _) {
        // ignore
      }
      try {
        return Instant.ofEpochMilli(Long.parseLong(parser.getString())).truncatedTo(ChronoUnit.MICROS);
      } catch (Exception _) {
        // ignore
      }
      String strDate = parser.getString();
      for (DateTimeFormatter formatter : FORMATS) {
        try {
          TemporalAccessor parsed = formatter.parseBest(strDate, ZonedDateTime::from, LocalDateTime::from);
          Instant instant = parsed instanceof ZonedDateTime zoned ? zoned.toInstant()
              : ((LocalDateTime) parsed).toInstant(ZoneOffset.UTC);
          return instant.truncatedTo(ChronoUnit.MICROS);
        } catch (DateTimeParseException _) {
          // next format
        }
      }
      throw DatabindException.from(parser, "Unable to parse date: " + strDate);
    }
  }
}
