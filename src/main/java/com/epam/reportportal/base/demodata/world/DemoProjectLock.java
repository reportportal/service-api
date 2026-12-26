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

package com.epam.reportportal.base.demodata.world;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * A PostgreSQL session advisory lock per project, so that two instances never write demo data into the same project
 * at once. The lock lives on one connection of the pool, held from the job's submission to its end.
 */
@Component
@RequiredArgsConstructor
public class DemoProjectLock {

  /**
   * First key of the lock ("DEMO" in ASCII); the second key is the project id.
   */
  static final int LOCK_CLASS = 0x44454D4F;

  private static final Logger LOGGER = LoggerFactory.getLogger(DemoProjectLock.class);

  private final DataSource dataSource;

  /**
   * @param projectId the project
   * @return the held lock, or empty when another session holds it
   */
  public Optional<Held> tryLock(long projectId) {
    Connection connection = null;
    try {
      connection = dataSource.getConnection();
      connection.setAutoCommit(true);
      try (PreparedStatement statement = connection.prepareStatement("SELECT pg_try_advisory_lock(?, ?)")) {
        statement.setInt(1, LOCK_CLASS);
        statement.setInt(2, (int) projectId);
        try (ResultSet result = statement.executeQuery()) {
          if (result.next() && result.getBoolean(1)) {
            return Optional.of(new Held(connection, projectId));
          }
        }
      }
      connection.close();
      return Optional.empty();
    } catch (SQLException e) {
      closeQuietly(connection);
      throw new IllegalStateException("Unable to take the demo data lock of project " + projectId, e);
    }
  }

  private static void closeQuietly(Connection connection) {
    if (connection != null) {
      try {
        connection.close();
      } catch (SQLException e) {
        LOGGER.warn("Unable to close the demo data lock connection", e);
      }
    }
  }

  /**
   * A held lock; {@link #close()} releases it and returns the connection to the pool.
   */
  public static final class Held implements AutoCloseable {

    private final Connection connection;
    private final long projectId;

    private Held(Connection connection, long projectId) {
      this.connection = connection;
      this.projectId = projectId;
    }

    @Override
    public void close() {
      try (PreparedStatement statement = connection.prepareStatement("SELECT pg_advisory_unlock(?, ?)")) {
        statement.setInt(1, LOCK_CLASS);
        statement.setInt(2, (int) projectId);
        statement.execute();
      } catch (SQLException e) {
        LOGGER.warn("Unable to release the demo data lock of project {}", projectId, e);
      } finally {
        closeQuietly(connection);
      }
    }
  }
}
