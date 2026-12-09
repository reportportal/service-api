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

package com.epam.reportportal.base.core.marketplace;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginArtifactsTest {

  @Test
  void versionMayCarryBuildMetadataButIdentifierMayNot() {
    assertTrue(PluginArtifacts.isSafeVersion("1.0.0+build.5"));
    assertTrue(PluginArtifacts.isSafeVersion("5.11.0-SNAPSHOT"));
    assertFalse(PluginArtifacts.isSafeIdentifier("1.0.0+build.5"));
  }

  @Test
  void versionRejectsSeparatorsAndDotSegments() {
    assertFalse(PluginArtifacts.isSafeVersion(null));
    assertFalse(PluginArtifacts.isSafeVersion(""));
    assertFalse(PluginArtifacts.isSafeVersion("../1.0"));
    assertFalse(PluginArtifacts.isSafeVersion("1.0/2"));
    assertFalse(PluginArtifacts.isSafeVersion("+1.0"));
    assertFalse(PluginArtifacts.isSafeVersion("1.0 2"));
  }

  @Test
  void stagingFileIsInUseFromCreationUntilDeletion(@TempDir Path dir) throws IOException {
    Path staged = PluginArtifacts.createStagingFile(dir.resolve("temp"), "rp-default-junit-1.0-");
    String name = staged.getFileName().toString();

    assertTrue(Files.isRegularFile(staged));
    assertTrue(name.startsWith("rp-default-junit-1.0-") && name.endsWith(".jar"));
    assertTrue(PluginArtifacts.isStagingFileInUse(name));
    if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
      assertTrue(Files.getPosixFilePermissions(staged)
          .equals(PosixFilePermissions.fromString("rw-------")));
    }

    PluginArtifacts.deleteStagingFile(staged);

    assertFalse(Files.exists(staged));
    assertFalse(PluginArtifacts.isStagingFileInUse(name));
  }

  @Test
  void stagingNameIsReleasedEvenWhenTheFileIsAlreadyGone(@TempDir Path dir) throws IOException {
    Path staged = PluginArtifacts.createStagingFile(dir, "rp-marketplace-x-1-");
    Files.delete(staged);

    PluginArtifacts.deleteStagingFile(staged);
    PluginArtifacts.deleteStagingFile(null);

    assertFalse(PluginArtifacts.isStagingFileInUse(staged.getFileName().toString()));
  }
}
