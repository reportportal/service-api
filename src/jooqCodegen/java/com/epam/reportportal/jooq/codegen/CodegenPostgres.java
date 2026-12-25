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

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * A throwaway PostgreSQL server for code generation.
 */
interface CodegenPostgres extends AutoCloseable {

  /**
   * Starts a server. PostgreSQL refuses to run as root, which is what container builds usually run as, so root on Linux
   * gets a server owned by an unprivileged user.
   */
  static CodegenPostgres start() throws IOException, InterruptedException {
    return isLinuxRoot() ? UnprivilegedPostgres.launch() : new Embedded(EmbeddedPostgres.builder()
        // the Gradle daemon outlives the build: a hook per generation would pile up there
        .setRegisterShutdownHook(false)
        .start());
  }

  Connection connect() throws SQLException;

  @Override
  void close();

  private static boolean isLinuxRoot() throws IOException {
    Path self = Path.of("/proc/self");
    return Files.exists(self) && Integer.valueOf(0).equals(Files.getAttribute(self, "unix:uid"));
  }

  /**
   * Server managed by the embedded-postgres library.
   */
  record Embedded(EmbeddedPostgres server) implements CodegenPostgres {

    @Override
    public Connection connect() throws SQLException {
      return server.getPostgresDatabase().getConnection();
    }

    @Override
    public void close() {
      try {
        server.close();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }
}
