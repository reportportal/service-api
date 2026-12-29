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

import io.zonky.test.db.postgres.embedded.DefaultPostgresBinaryResolver;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.UserPrincipal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Comparator;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.jooq.tools.JooqLogger;
import org.postgresql.ds.PGSimpleDataSource;
import org.tukaani.xz.XZInputStream;

/**
 * PostgreSQL started by root on behalf of the {@code nobody} user. The embedded-postgres library relies on
 * {@code unshare -U} for that, which the default Docker seccomp profile forbids; {@code su} works there.
 */
final class UnprivilegedPostgres implements CodegenPostgres {

  private static final JooqLogger log = JooqLogger.getLogger(UnprivilegedPostgres.class);
  private static final String USER = "nobody";
  private static final String SUPERUSER = "postgres";

  private final Path home;
  private final int port;

  private UnprivilegedPostgres(Path home, int port) {
    this.home = home;
    this.port = port;
  }

  static UnprivilegedPostgres launch() throws IOException, InterruptedException {
    UnprivilegedPostgres postgres = new UnprivilegedPostgres(Files.createTempDirectory("jooq-codegen-pg"), freePort());
    try {
      postgres.unpack();
      postgres.run("bin/initdb -A trust -E UTF-8 --no-locale --no-sync -U " + SUPERUSER + " -D data");
      postgres.run("bin/pg_ctl -D data -l server.log -w -o '-p " + postgres.port
          + " -c listen_addresses=127.0.0.1 -c unix_socket_directories= -c fsync=off' start");
      return postgres;
    } catch (IOException | InterruptedException | RuntimeException e) {
      postgres.close();
      throw e;
    }
  }

  @Override
  public Connection connect() throws SQLException {
    PGSimpleDataSource dataSource = new PGSimpleDataSource();
    dataSource.setServerNames(new String[]{"127.0.0.1"});
    dataSource.setPortNumbers(new int[]{port});
    dataSource.setDatabaseName("postgres");
    dataSource.setUser(SUPERUSER);
    return dataSource.getConnection();
  }

  @Override
  public void close() {
    try {
      if (Files.exists(home.resolve("data/postmaster.pid"))) {
        run("bin/pg_ctl -D data -w -m immediate stop");
      }
      try (var files = Files.walk(home)) {
        files.sorted(Comparator.reverseOrder()).map(Path::toFile).forEach(File::delete);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (IOException | RuntimeException e) {
      log.warn("Could not clean up " + home, e);
    }
  }

  private void unpack() throws IOException {
    String osArch = System.getProperty("os.arch");
    String arch = "amd64".equals(osArch) ? "x86_64" : osArch;
    try (InputStream binaries = DefaultPostgresBinaryResolver.INSTANCE.getPgBinary("Linux", arch);
        TarArchiveInputStream tar = new TarArchiveInputStream(new XZInputStream(binaries))) {
      for (TarArchiveEntry entry = tar.getNextEntry(); entry != null; entry = tar.getNextEntry()) {
        Path target = home.resolve(entry.getName()).normalize();
        if (entry.isDirectory()) {
          Files.createDirectories(target);
          continue;
        }
        Files.createDirectories(target.getParent());
        if (entry.isSymbolicLink()) {
          Files.createSymbolicLink(target, Path.of(entry.getLinkName()));
        } else {
          Files.copy(tar, target);
          target.toFile().setExecutable((entry.getMode() & 0100) != 0, false);
        }
      }
    }
    // the server creates its data directory and log here; the binaries only have to be readable
    UserPrincipal owner = home.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(USER);
    Files.setOwner(home, owner);
  }

  private void run(String command) throws IOException, InterruptedException {
    // Output goes to a file: the server inherits the stream, so reading a pipe to its end would never return.
    Path output = Files.createTempFile("jooq-codegen-pg", ".log");
    try {
      int exitCode = new ProcessBuilder("su", USER, "-s", "/bin/sh", "-c", "cd '" + home + "' && " + command)
          .redirectErrorStream(true)
          .redirectOutput(output.toFile())
          .start()
          .waitFor();
      if (exitCode != 0) {
        Path serverLog = home.resolve("server.log");
        throw new IOException("'" + command + "' exited with code " + exitCode + ":\n" + Files.readString(output)
            + (Files.exists(serverLog) ? Files.readString(serverLog) : ""));
      }
    } finally {
      Files.delete(output);
    }
  }

  private static int freePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      return socket.getLocalPort();
    }
  }
}
