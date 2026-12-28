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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.stream.Collectors;

/**
 * Marker uuids of generated objects, derived exactly like the demo kit's {@code demo_world.demo_uuid}: the sha256 of
 * the parts joined with {@code |} (UTF-8), of which the first 24 hex digits fill a version-4-shaped uuid behind the
 * prefix {@value #PREFIX}. Hex digits 4 and 8 of the digest are skipped, so the result reads
 * {@code de30da7a-<d0..3>-4<d5..7>-8<d9..11>-<d12..23>}.
 */
public final class DemoUuids {

  /**
   * First group of every demo uuid ("demo data" in hex).
   */
  public static final String PREFIX = "de30da7a";

  private DemoUuids() {
  }

  /**
   * @param parts identity of the object; strings or integral numbers. Floating-point numbers are rejected because
   *              Python and Java print them differently.
   * @return the marker uuid
   */
  public static String demoUuid(Object... parts) {
    String joined = Arrays.stream(parts).map(DemoUuids::part).collect(Collectors.joining("|"));
    String tail = HexFormat.of().formatHex(sha256(joined.getBytes(StandardCharsets.UTF_8))).substring(0, 24);
    return PREFIX + "-" + tail.substring(0, 4) + "-4" + tail.substring(5, 8) + "-8" + tail.substring(9, 12) + "-"
        + tail.substring(12, 24);
  }

  /**
   * The uuid of an automated launch, as the kit's import derives it: project, launch name and the value of the
   * launch's {@code build} attribute.
   *
   * @param projectKey key of the target project
   * @param launchName launch name
   * @param build      value of the {@code build} attribute
   * @return the marker uuid
   */
  public static String launchUuid(String projectKey, String launchName, String build) {
    return demoUuid(projectKey, launchName, build);
  }

  /**
   * @param uuid a uuid, may be {@code null}
   * @return {@code true} when the uuid carries the demo prefix
   */
  public static boolean isDemoUuid(String uuid) {
    return uuid != null && uuid.startsWith(PREFIX + "-");
  }

  private static String part(Object part) {
    if (part instanceof Double || part instanceof Float) {
      throw new IllegalArgumentException("Floating-point uuid part " + part + ": use an integral value");
    }
    return String.valueOf(part);
  }

  private static byte[] sha256(byte[] data) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(data);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is not available", e);
    }
  }
}
