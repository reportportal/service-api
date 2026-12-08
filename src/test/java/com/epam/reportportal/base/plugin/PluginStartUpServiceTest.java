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

package com.epam.reportportal.base.plugin;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.marketplace.MarketplaceArtifactFetcher;
import com.epam.reportportal.base.core.marketplace.PluginArtifacts;
import com.epam.reportportal.base.core.marketplace.exception.RegistryUnreachableException;
import com.epam.reportportal.base.core.plugin.Pf4jPluginBox;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationTypeRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationTypeDetails;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The startup install of the default plugin from its pinned coordinates, with the downloader and
 * the plugin loader mocked — no network.
 */
class PluginStartUpServiceTest {

  private static final byte[] PINNED_JAR = "pinned jar 6.0.0".getBytes(StandardCharsets.UTF_8);
  private static final String PINNED_URL = "https://example.test/plugin-junit-6.0.0.jar";

  @TempDir
  Path temp;

  private Pf4jPluginBox pluginBox;
  private IntegrationTypeRepository repository;
  private MarketplaceArtifactFetcher fetcher;
  private String pinnedSha;
  private byte[] uploadedBytes;
  private String uploadedName;

  @BeforeEach
  void setUp() {
    pluginBox = mock(Pf4jPluginBox.class);
    repository = mock(IntegrationTypeRepository.class);
    fetcher = mock(MarketplaceArtifactFetcher.class);
    pinnedSha = sha256(PINNED_JAR);
    uploadedBytes = null;
    uploadedName = null;

    when(repository.findByName("junit")).thenReturn(Optional.empty());
    when(pluginBox.uploadPlugin(anyString(), any(InputStream.class))).thenAnswer(inv -> {
      uploadedName = inv.getArgument(0);
      uploadedBytes = inv.getArgument(1, InputStream.class).readAllBytes();
      var type = new IntegrationType();
      type.setId(5L);
      type.setName("junit");
      var details = new IntegrationTypeDetails();
      details.setDetails(new HashMap<>());
      type.setDetails(details);
      return type;
    });
    serves(PINNED_URL, PINNED_JAR);
  }

  // ---- fixtures ------------------------------------------------------------------------------

  private void serves(String url, byte[] bytes) {
    doAnswer(invocation -> {
      Files.write(invocation.<Path>getArgument(1), bytes);
      return null;
    }).when(fetcher).fetch(eq(url), any(Path.class));
  }

  private PluginStartUpService service(boolean load, String url, String checksum) {
    return new PluginStartUpService(pluginBox, repository, fetcher, load, "junit", "6.0.0", url,
        checksum, temp.toString());
  }

  private PluginStartUpService pinned(String url, String checksum) {
    return service(true, url, checksum);
  }

  private void installed(String version) {
    var type = new IntegrationType();
    type.setName("junit");
    var details = new IntegrationTypeDetails();
    var map = new HashMap<String, Object>();
    map.put("version", version);
    details.setDetails(map);
    type.setDetails(details);
    when(repository.findByName("junit")).thenReturn(Optional.of(type));
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private void assertNoLeftovers() throws IOException {
    try (Stream<Path> files = Files.list(temp)) {
      assertEquals(0, files.count(), "staged downloads must be deleted");
    }
  }

  private void assertNothingInstalled() {
    verify(pluginBox, never()).uploadPlugin(anyString(), any());
  }

  // ---- switches -----------------------------------------------------------------------------

  @Test
  void loadOffDoesNothingAtAll() {
    service(false, PINNED_URL, pinnedSha).loadPlugins();

    verify(pluginBox).startUp();
    verifyNoInteractions(fetcher, repository);
    assertNothingInstalled();
  }

  // ---- nothing escapes ----------------------------------------------------------------------

  @Test
  void exceptionsNeverLeaveTheListener() {
    doThrow(new IllegalStateException("loader exploded")).when(pluginBox).startUp();
    when(repository.findByName("junit")).thenThrow(new IllegalStateException("db down"));

    assertDoesNotThrow(() -> pinned(PINNED_URL, pinnedSha).loadPlugins());
  }

  @Test
  void loaderFailureOnThePinnedJarDoesNotEscape() throws IOException {
    doThrow(new NoClassDefFoundError("com/epam/ta/reportportal/Old"))
        .when(pluginBox).uploadPlugin(eq("junit-6.0.0.jar"), any(InputStream.class));

    assertDoesNotThrow(() -> pinned(PINNED_URL, pinnedSha).loadPlugins());

    assertNoLeftovers();
  }

  // ---- the pinned source --------------------------------------------------------------------

  @Test
  void pinnedMatchingChecksumInstalls() throws IOException {
    pinned(PINNED_URL, pinnedSha).loadPlugins();

    verify(fetcher).fetch(eq(PINNED_URL), any(Path.class));
    assertEquals("junit-6.0.0.jar", uploadedName);
    assertArrayEquals(PINNED_JAR, uploadedBytes);
    assertNoLeftovers();
  }

  @Test
  void pinnedUpperCaseChecksumIsAccepted() {
    pinned(PINNED_URL, pinnedSha.toUpperCase()).loadPlugins();

    assertEquals("junit-6.0.0.jar", uploadedName);
  }

  @Test
  void pinnedMismatchDoesNotInstall() throws IOException {
    serves(PINNED_URL, "tampered".getBytes(StandardCharsets.UTF_8));

    assertDoesNotThrow(() -> pinned(PINNED_URL, pinnedSha).loadPlugins());

    assertNothingInstalled();
    assertNoLeftovers();
  }

  @Test
  void pinnedNonHttpsUrlIsRefusedBeforeAnyDownload() {
    for (var url : new String[] {"http://example.test/p.jar", "file:///etc/passwd",
        "ftp://example.test/p.jar", "", "not a url"}) {
      assertDoesNotThrow(() -> pinned(url, pinnedSha).loadPlugins());
    }

    verifyNoInteractions(fetcher);
    assertNothingInstalled();
  }

  @Test
  void pinnedMissingChecksumIsRefusedBeforeAnyDownload() {
    pinned(PINNED_URL, "").loadPlugins();

    verifyNoInteractions(fetcher);
    assertNothingInstalled();
  }

  @Test
  void pinnedSameOrNewerInstalledIsLeftAlone() {
    installed("6.0.0");
    pinned(PINNED_URL, pinnedSha).loadPlugins();
    installed("6.1.0");
    pinned(PINNED_URL, pinnedSha).loadPlugins();

    verifyNoInteractions(fetcher);
    assertNothingInstalled();
  }

  @Test
  void pinnedUpgradesAnOlderInstall() {
    installed("1.1.2");

    pinned(PINNED_URL, pinnedSha).loadPlugins();

    assertEquals("junit-6.0.0.jar", uploadedName);
  }

  @Test
  void pinnedDownloadFailureDoesNotFailStartup() throws IOException {
    doThrow(new RegistryUnreachableException("example.test", new IOException("offline")))
        .when(fetcher).fetch(eq(PINNED_URL), any(Path.class));

    assertDoesNotThrow(() -> pinned(PINNED_URL, pinnedSha).loadPlugins());

    assertNothingInstalled();
    assertNoLeftovers();
  }

  // ---- the staged download is protected from the temp-directory sweep -----------------------

  @Test
  void stagedDownloadIsMarkedInUseUntilItIsDeleted() throws IOException {
    var staged = new Path[1];
    var inUseDuringFetch = new boolean[1];
    doAnswer(invocation -> {
      staged[0] = invocation.getArgument(1);
      inUseDuringFetch[0] = PluginArtifacts.isStagingFileInUse(staged[0].getFileName().toString());
      Files.write(staged[0], PINNED_JAR);
      return null;
    }).when(fetcher).fetch(eq(PINNED_URL), any(Path.class));
    var inUseDuringUpload = new boolean[1];
    when(pluginBox.uploadPlugin(anyString(), any(InputStream.class))).thenAnswer(inv -> {
      inUseDuringUpload[0] = PluginArtifacts.isStagingFileInUse(
          staged[0].getFileName().toString());
      inv.getArgument(1, InputStream.class).readAllBytes();
      return new IntegrationType();
    });

    pinned(PINNED_URL, pinnedSha).loadPlugins();

    assertTrue(inUseDuringFetch[0]);
    assertTrue(inUseDuringUpload[0]);
    assertFalse(PluginArtifacts.isStagingFileInUse(staged[0].getFileName().toString()));
    assertNoLeftovers();
  }

  @Test
  void stagedDownloadIsReleasedWhenTheChecksumFails() throws IOException {
    var staged = new Path[1];
    doAnswer(invocation -> {
      staged[0] = invocation.getArgument(1);
      Files.write(staged[0], "tampered".getBytes(StandardCharsets.UTF_8));
      return null;
    }).when(fetcher).fetch(eq(PINNED_URL), any(Path.class));

    pinned(PINNED_URL, pinnedSha).loadPlugins();

    assertNothingInstalled();
    assertFalse(PluginArtifacts.isStagingFileInUse(staged[0].getFileName().toString()));
    assertNoLeftovers();
  }
}
