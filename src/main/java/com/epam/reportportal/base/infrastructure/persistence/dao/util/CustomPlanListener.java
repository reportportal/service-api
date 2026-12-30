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

import java.sql.PreparedStatement;
import java.sql.SQLException;
import org.jooq.Condition;
import org.jooq.ExecuteContext;
import org.jooq.ExecuteListener;
import org.jooq.exception.DataAccessException;
import org.jooq.impl.DSL;
import org.postgresql.PGStatement;

/**
 * Lets the database plan a statement for its values each time.
 *
 * <p>After several executions on one connection the driver keeps a statement prepared on the server, and the database may
 * then use one generic plan for all values. Such a plan is bad when the number of rows depends much on the values, e.g.
 * on the attribute, the project and the page size. A statement that contains a condition marked with
 * {@link #planForValues(Condition)} is never kept prepared. The values stay bind parameters.
 */
public class CustomPlanListener implements ExecuteListener {

  private static final String MARKER = "/* plan for values */";

  /**
   * Marks a condition: the statement that it becomes a part of is planned for its values.
   *
   * @param condition condition
   * @return the same condition with the mark
   */
  public static Condition planForValues(Condition condition) {
    return DSL.condition(MARKER + " {0}", condition);
  }

  @Override
  public void prepareEnd(ExecuteContext ctx) {
    PreparedStatement statement = ctx.statement();
    if (statement == null || ctx.sql() == null || !ctx.sql().contains(MARKER)) {
      return;
    }
    try {
      if (statement.isWrapperFor(PGStatement.class)) {
        statement.unwrap(PGStatement.class).setPrepareThreshold(0);
      }
    } catch (SQLException e) {
      throw new DataAccessException("Cannot change the prepare threshold of the statement", e);
    }
  }
}
