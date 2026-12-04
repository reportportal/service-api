/*
 * Copyright 2025 EPAM Systems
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

import static java.util.Optional.ofNullable;

import com.epam.reportportal.base.core.marketplace.MarketplaceArtifactFetcher;
import com.epam.reportportal.base.core.marketplace.PluginArtifacts;
import com.epam.reportportal.base.core.marketplace.PluginVersions;
import com.epam.reportportal.base.core.plugin.Pf4jPluginBox;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationTypeRepository;
import com.epam.reportportal.extension.common.IntegrationTypeProperties;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * Loads the installed plugins and installs the default plugin, on application startup.
 *
 * <p>Runs after the application context has finished refreshing and readiness probes can pass, on
 * the single plugin-startup thread rather than the one that raised the event — nothing here delays
 * readiness, however slow the download.
 *
 * <p>The default plugin is described by pinned coordinates ({@code rp.plugins.default.id},
 * {@code .version}, {@code .url}, {@code .sha256}) rather than by a mutable remote index. The jar
 * is fetched over HTTPS with the marketplace's bounded downloader and loaded only if its SHA-256 is
 * the configured one. An installed version equal to or newer than the pin (for instance one
 * installed from the marketplace) is left alone, so the pin never downgrades an instance. Nothing
 * here fails the startup, and every run ends with one log line naming the version installed, or
 * why nothing was.
 *
 * @author <a href="mailto:pavel_bortnik@epam.com">Pavel Bortnik</a>
 */
@Component
public class PluginStartUpService {

  private static final Logger LOGGER = LoggerFactory.getLogger(PluginStartUpService.class);

  private static final String PINNED_SEPARATOR = "; pinned ";

  private final Pf4jPluginBox pluginBox;
  private final IntegrationTypeRepository integrationTypeRepository;
  private final MarketplaceArtifactFetcher fetcher;
  private final boolean defaultPluginsLoad;
  private final String pluginId;
  private final String pluginVersion;
  private final String pluginUrl;
  private final String pluginSha256;
  private final String pluginsTempPath;

  /**
   * Creates the service.
   *
   * @param pluginBox                 the plugin loader
   * @param integrationTypeRepository installed integration types
   * @param fetcher                   the marketplace's bounded artifact downloader
   * @param defaultPluginsLoad        whether to install the default plugin at all
   * @param pluginId                  plugin id of the default plugin
   * @param pluginVersion             pinned version
   * @param pluginUrl                 immutable HTTPS download URL of that version
   * @param pluginSha256              expected SHA-256 of the jar, hex
   * @param pluginsTempPath           staging directory for the unverified download
   */
  public PluginStartUpService(Pf4jPluginBox pluginBox,
      IntegrationTypeRepository integrationTypeRepository, MarketplaceArtifactFetcher fetcher,
      @Value("${rp.plugins.default.load}") boolean defaultPluginsLoad,
      @Value("${rp.plugins.default.id:}") String pluginId,
      @Value("${rp.plugins.default.version:}") String pluginVersion,
      @Value("${rp.plugins.default.url:}") String pluginUrl,
      @Value("${rp.plugins.default.sha256:}") String pluginSha256,
      @Value("${rp.plugins.temp.path}") String pluginsTempPath) {
    this.pluginBox = pluginBox;
    this.integrationTypeRepository = integrationTypeRepository;
    this.fetcher = fetcher;
    this.defaultPluginsLoad = defaultPluginsLoad;
    this.pluginId = StringUtils.trimToEmpty(pluginId);
    this.pluginVersion = StringUtils.trimToEmpty(pluginVersion);
    this.pluginUrl = StringUtils.trimToEmpty(pluginUrl);
    this.pluginSha256 = StringUtils.trimToEmpty(pluginSha256);
    this.pluginsTempPath = pluginsTempPath;
  }

  /**
   * Loads every installed plugin, then installs or updates the default one. Never throws: an
   * exception here would only reach the async executor's handler, and the service is healthy
   * without the plugin.
   */
  @Async("pluginStartupExecutor")
  @EventListener(ApplicationReadyEvent.class)
  public void loadPlugins() {
    try {
      pluginBox.startUp();
    } catch (RuntimeException | LinkageError e) {
      LOGGER.error("Loading the installed plugins failed: {}", e.toString());
    }
    if (!defaultPluginsLoad) {
      return;
    }
    try {
      var outcome = installDefaultPlugin();
      LOGGER.info("Default plugin '{}': {}", pluginId, outcome);
    } catch (RuntimeException | LinkageError e) {
      LOGGER.error("Default plugin '{}': nothing installed, unexpected failure: {}", pluginId,
          e.toString());
    }
  }

  /**
   * The decision. Returns the one-line account that is logged.
   */
  private String installDefaultPlugin() {
    if (!PluginArtifacts.isSafeIdentifier(pluginId)) {
      return "nothing installed: rp.plugins.default.id '" + pluginId
          + "' must be set to a plain identifier";
    }
    var installed = installed();
    if (installed.present() && installed.version() == null) {
      return "installed without a readable version, left alone";
    }
    return fromPin(installed);
  }

  /**
   * The pinned step. Installs when nothing is installed, upgrades an older install to the pin,
   * leaves an equal or newer one alone.
   */
  private String fromPin(Installed installed) {
    if (!PluginArtifacts.isSafeVersion(pluginVersion)) {
      return describe(installed) + "; pinned source not usable: rp.plugins.default.version '"
          + pluginVersion + "' must be set to a plain identifier";
    }
    if (installed.present() && PluginVersions.compare(installed.version(), pluginVersion) >= 0) {
      return installed.version() + " kept, pinned " + pluginVersion + " is not newer";
    }
    if (!isHttps(pluginUrl)) {
      return describe(installed) + PINNED_SEPARATOR + pluginVersion + " not installed:"
          + " rp.plugins.default.url must be an absolute https URL";
    }
    var expected = pluginSha256.toLowerCase(Locale.ROOT);
    if (expected.isEmpty()) {
      return describe(installed) + PINNED_SEPARATOR + pluginVersion + " not installed:"
          + " rp.plugins.default.sha256 is not set, so the download cannot be verified";
    }

    Path downloaded = null;
    try {
      downloaded = PluginArtifacts.createOwnerOnlyTempFile(Path.of(pluginsTempPath),
          "rp-default-" + pluginId + "-" + pluginVersion + "-");
      fetcher.fetch(pluginUrl, downloaded);
      var actual = PluginArtifacts.sha256(downloaded);
      if (!expected.equals(actual)) {
        return describe(installed) + PINNED_SEPARATOR + pluginVersion + " not installed: the download"
            + " from '" + host(pluginUrl) + "' has sha256 " + actual + " but " + expected
            + " was configured";
      }
      try (InputStream jar = Files.newInputStream(downloaded)) {
        pluginBox.uploadPlugin(pluginId + "-" + pluginVersion + ".jar", jar);
      }
      return "installed pinned " + pluginVersion + " from '" + host(pluginUrl) + "'"
          + (installed.present() ? ", was " + installed.version() : "");
    } catch (IOException | RuntimeException e) {
      // No outbound access, a CDN refusal, an oversize body, a jar the loader rejects, a record
      // another node wrote first: the service is healthy without the plugin and it is retried at
      // the next start.
      return describe(installed) + PINNED_SEPARATOR + pluginVersion + " from '" + host(pluginUrl)
          + "' not installed: " + e.getMessage();
    } catch (LinkageError e) {
      return describe(installed) + PINNED_SEPARATOR + pluginVersion + " cannot run on this"
          + " ReportPortal: " + e;
    } finally {
      deleteQuietly(downloaded);
    }
  }

  private static String describe(Installed installed) {
    return installed.present() ? installed.version() + " kept" : "nothing installed";
  }

  /**
   * What is installed: the integration type named by the plugin id.
   */
  private Installed installed() {
    var existing = integrationTypeRepository.findByName(pluginId);
    if (existing.isEmpty()) {
      return new Installed(false, null);
    }
    Optional<String> version = existing.flatMap(it -> ofNullable(it.getDetails()))
        .flatMap(details -> ofNullable(details.getDetails()))
        .flatMap(IntegrationTypeProperties.VERSION::getValue)
        .map(String::valueOf)
        .map(StringUtils::trimToNull);
    return new Installed(true, version.orElse(null));
  }

  private static boolean isHttps(String url) {
    try {
      var uri = URI.create(url);
      return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
    } catch (IllegalArgumentException _) {
      return false;
    }
  }

  private static String host(String url) {
    try {
      return ofNullable(URI.create(url).getHost()).orElse("<none>");
    } catch (IllegalArgumentException _) {
      return "<invalid url>";
    }
  }

  private static void deleteQuietly(Path file) {
    if (file != null) {
      try {
        Files.deleteIfExists(file);
      } catch (IOException e) {
        LOGGER.warn("Could not delete the staged plugin artifact '{}': {}", file, e.getMessage());
      }
    }
  }

  /** Whether the plugin is installed, and its version when that can be read. */
  private record Installed(boolean present, String version) {

  }
}
