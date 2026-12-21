package com.epam.reportportal.base.core.tms.mapper.config;

import org.mapstruct.Condition;
import org.openapitools.jackson.nullable.JsonNullable;

public final class JsonNullableMapper {

  private JsonNullableMapper() {
  }

  public static <T> T unwrap(JsonNullable<T> nullable) {
    return nullable == null || !nullable.isPresent() ? null : nullable.get();
  }

  @Condition
  public static <T> boolean isPresent(JsonNullable<T> nullable) {
    return nullable != null && nullable.isPresent();
  }
}
