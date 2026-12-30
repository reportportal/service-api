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

import com.epam.reportportal.base.demodata.world.model.DemoCalendar;
import com.epam.reportportal.base.demodata.world.model.DemoDashboards;
import com.epam.reportportal.base.demodata.world.model.DemoLaunchFile;
import com.epam.reportportal.base.demodata.world.model.DemoManifest;
import com.epam.reportportal.base.demodata.world.model.DemoOrg;
import com.epam.reportportal.base.demodata.world.model.DemoPack;
import com.epam.reportportal.base.demodata.world.model.DemoPackSettings;
import com.epam.reportportal.base.demodata.world.model.DemoTicket;
import com.epam.reportportal.base.demodata.world.model.DemoTms;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a demo world export (format {@code rp-demo-export/2}, see {@code FORMAT.md} next to the files) from a root
 * location: by default the classpath folder {@code demo/world/}, or the location of the property
 * {@code rp.environment.variable.demo.world-location} (any Spring resource location, e.g. {@code file:/opt/world/}).
 *
 * <p>The manifest is the index: packs and launch files are taken from it, the location is never listed. Small files
 * are read when asked for; launch files are read one at a time. Nothing is read or checked at startup, see
 * {@link DemoWorldValidator} for the checks.
 */
@Component
public class DemoWorldReader {

  /**
   * Default root of the world.
   */
  public static final String DEFAULT_LOCATION = "classpath:demo/world/";

  /**
   * Export formats this reader understands.
   */
  public static final Set<String> SUPPORTED_FORMATS = Set.of("rp-demo-export/2");

  /**
   * Name of the index file.
   */
  public static final String MANIFEST_FILE = "manifest.json";

  private final ObjectReader reader;
  private final ResourceLoader resourceLoader;
  private final String location;
  private volatile DemoManifest cachedManifest;

  /**
   * @param objectMapper   the application mapper; unknown properties of the export are ignored
   * @param resourceLoader resolves the location and the files under it
   * @param location       root of the world; a trailing slash is added when missing
   */
  @Autowired
  public DemoWorldReader(JsonMapper objectMapper, ResourceLoader resourceLoader,
      @Value("${rp.environment.variable.demo.world-location:" + DEFAULT_LOCATION + "}") String location) {
    this.reader = objectMapper.reader().without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    this.resourceLoader = resourceLoader;
    this.location = location.endsWith("/") ? location : location + "/";
  }

  /**
   * @return root of the world, ending with a slash
   */
  public String getLocation() {
    return location;
  }

  /**
   * Reads the manifest once and checks its format.
   *
   * @return the manifest
   * @throws ReportPortalException when the manifest is missing, unreadable or of an unsupported format
   */
  public DemoManifest manifest() {
    DemoManifest result = cachedManifest;
    if (result == null) {
      result = read(MANIFEST_FILE, DemoManifest.class);
      if (result.format() == null || !SUPPORTED_FORMATS.contains(result.format())) {
        throw new ReportPortalException(
            "Unsupported demo world format '" + result.format() + "' at " + location + ", expected one of "
                + SUPPORTED_FORMATS);
      }
      cachedManifest = result;
    }
    return result;
  }

  /**
   * @return names of the packs of this export, as the manifest lists them
   */
  public List<String> packs() {
    List<String> packs = manifest().packs();
    return packs == null ? List.of() : packs;
  }

  /**
   * @return {@code org.json}
   */
  public DemoOrg org() {
    return read("org.json", DemoOrg.class);
  }

  /**
   * @return {@code calendar.json}
   */
  public DemoCalendar calendar() {
    return read("calendar.json", DemoCalendar.class);
  }

  /**
   * @return {@code tickets.json}
   */
  public List<DemoTicket> tickets() {
    return read("tickets.json", new TypeReference<>() {
    });
  }

  /**
   * Reads the settings, dashboards and TMS files of a pack and lists its launch files.
   *
   * @param name pack name, one of {@link #packs()}
   * @return the pack
   */
  public DemoPack pack(String name) {
    if (!packs().contains(name)) {
      throw new ReportPortalException("Demo world at " + location + " has no pack '" + name + "'");
    }
    String root = "packs/" + name + "/";
    List<String> launchFiles = manifest().files().keySet().stream()
        .filter(f -> f.startsWith(root + "launches/") && f.endsWith(".json"))
        .sorted()
        .toList();
    return new DemoPack(name, read(root + "settings.json", DemoPackSettings.class),
        read(root + "dashboards.json", DemoDashboards.class), read(root + "tms.json", DemoTms.class),
        launchFiles);
  }

  /**
   * Launch files of a pack in creation order. The stream is lazy: each file is read when the stream reaches it, so
   * only one launch is held in memory at a time. Launch names carry the pack's {@link DemoPack#namePrefix()}.
   *
   * @param pack the pack
   * @return launch files
   */
  public Stream<DemoLaunchFile> launches(DemoPack pack) {
    Stream<DemoLaunchFile> files = pack.launchFiles().stream().map(this::launch);
    String prefix = pack.namePrefix();
    return prefix == null || prefix.isEmpty() ? files : files.map(file -> file.withName(prefix + file.name()));
  }

  /**
   * @param path path of a launch file relative to the root
   * @return the launch file
   */
  public DemoLaunchFile launch(String path) {
    return read(path, DemoLaunchFile.class);
  }

  /**
   * Reads only the {@code endOffsetMs} of a launch file, without its items: the generator needs the newest launch end
   * of a pack before it writes anything.
   *
   * @param path path of a launch file relative to the root
   * @return end of the launch, milliseconds from T0
   */
  public long launchEndOffsetMs(String path) {
    try (InputStream input = open(path); JsonParser parser = reader.createParser(input)) {
      if (parser.nextToken() != JsonToken.START_OBJECT) {
        throw new ReportPortalException("Demo world file " + location + path + " is not a JSON object");
      }
      while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
        String name = parser.currentName();
        parser.nextToken();
        if ("endOffsetMs".equals(name)) {
          return parser.getLongValue();
        }
        parser.skipChildren();
      }
      throw new ReportPortalException("Demo world file " + location + path + " has no endOffsetMs");
    } catch (IOException | JacksonException e) {
      throw new ReportPortalException("Unable to read demo world file " + location + path + ": " + e.getMessage(),
          e);
    }
  }

  /**
   * Resolves a file of the world, e.g. an attachment {@code attachments/<sha>-<name>}.
   *
   * @param path path relative to the root
   * @return the resource; it may not exist
   */
  public Resource resource(String path) {
    return resourceLoader.getResource(location + path);
  }

  private <T> T read(String path, Class<T> type) {
    try (InputStream input = open(path)) {
      return reader.forType(type).readValue(input);
    } catch (IOException | JacksonException e) {
      throw new ReportPortalException("Unable to read demo world file " + location + path + ": " + e.getMessage(),
          e);
    }
  }

  private <T> T read(String path, TypeReference<T> type) {
    try (InputStream input = open(path)) {
      return reader.forType(type).readValue(input);
    } catch (IOException | JacksonException e) {
      throw new ReportPortalException("Unable to read demo world file " + location + path + ": " + e.getMessage(),
          e);
    }
  }

  private InputStream open(String path) throws IOException {
    return resource(path).getInputStream();
  }
}
