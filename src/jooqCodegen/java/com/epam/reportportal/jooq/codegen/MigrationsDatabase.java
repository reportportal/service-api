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

package com.epam.reportportal.jooq.codegen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jooq.DSLContext;
import org.jooq.meta.postgres.PostgresDatabase;
import org.jooq.tools.JooqLogger;

/**
 * jOOQ meta database that reverse engineers the schema produced by the SQL migration scripts. It starts a throwaway
 * embedded PostgreSQL, applies every {@code N_name.up.sql} in numeric order and drops the server after generation, so
 * code generation needs neither Docker nor a running database.
 *
 * <p>The scripts directory is set by the {@code migrations} property, relative to the project directory.
 */
public class MigrationsDatabase extends PostgresDatabase {

  private static final JooqLogger log = JooqLogger.getLogger(MigrationsDatabase.class);
  private static final Pattern UP_SCRIPT = Pattern.compile("(\\d+)_.+\\.up\\.sql");

  private CodegenPostgres postgres;

  @Override
  protected DSLContext create0() {
    if (getConnection() == null) {
      start();
    }
    return super.create0();
  }

  @Override
  public void close() {
    try {
      super.close();
    } finally {
      stop();
    }
  }

  private void start() {
    try {
      List<Path> scripts = findScripts(Path.of(getBasedir()).resolve(getProperties().getProperty("migrations")));
      postgres = CodegenPostgres.start();
      Connection connection = postgres.connect();
      for (Path script : scripts) {
        apply(connection, script);
      }
      log.info("Applied " + scripts.size() + " migration scripts");
      setConnection(connection);
    } catch (Exception e) {
      stop();
      throw new IllegalStateException("Could not prepare the database for jOOQ code generation: " + e.getMessage(), e);
    }
  }

  private void stop() {
    if (postgres != null) {
      // stopping the server also ends the connection
      postgres.close();
      postgres = null;
    }
  }

  private static List<Path> findScripts(Path directory) throws IOException {
    if (Files.isDirectory(directory)) {
      try (var files = Files.list(directory)) {
        List<Path> scripts = files
            .filter(file -> UP_SCRIPT.matcher(file.getFileName().toString()).matches())
            .sorted(Comparator.comparingInt(MigrationsDatabase::version))
            .toList();
        if (!scripts.isEmpty()) {
          return scripts;
        }
      }
    }
    throw new IllegalStateException("no migration scripts in " + directory.normalize()
        + ". Check out the submodule: git submodule update --init migrations");
  }

  private static int version(Path script) {
    Matcher matcher = UP_SCRIPT.matcher(script.getFileName().toString());
    if (!matcher.matches()) {
      throw new IllegalArgumentException("Not a migration script: " + script);
    }
    return Integer.parseInt(matcher.group(1));
  }

  private static void apply(Connection connection, Path script) throws IOException {
    try (Statement statement = connection.createStatement()) {
      statement.setEscapeProcessing(false);
      statement.execute(Files.readString(script));
    } catch (SQLException e) {
      throw new IllegalStateException("migration " + script.getFileName() + " failed: " + e.getMessage(), e);
    }
  }
}
