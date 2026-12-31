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

import java.sql.SQLException;
import lombok.experimental.UtilityClass;
import org.apache.commons.lang3.exception.ExceptionUtils;

/**
 * Classifies database errors by SQLState.
 */
@UtilityClass
public class SqlStates {

  private static final String DATA_EXCEPTION = "22";
  private static final String INTEGRITY_CONSTRAINT_VIOLATION = "23";

  /**
   * Checks whether the database refused the values of the statement. Such a statement has certainly changed nothing, so
   * it is safe to run it again for a part of the rows. For any other error (a lost connection first of all) the outcome
   * of the transaction can be unknown.
   *
   * @param error error of a database call, wrapped or not
   * @return {@code true} for a data exception or a constraint violation
   */
  public boolean isDataError(Throwable error) {
    return ExceptionUtils.getThrowableList(error).stream()
        .filter(SQLException.class::isInstance)
        .map(e -> ((SQLException) e).getSQLState())
        .anyMatch(state -> state != null && (state.startsWith(DATA_EXCEPTION)
            || state.startsWith(INTEGRITY_CONSTRAINT_VIOLATION)));
  }
}
