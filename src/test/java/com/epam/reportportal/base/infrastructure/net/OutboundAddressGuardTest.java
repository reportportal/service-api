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

package com.epam.reportportal.base.infrastructure.net;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OutboundAddressGuardTest {

  private final OutboundAddressGuard guard = new OutboundAddressGuard("", true);
  private final OutboundAddressGuard permissive = new OutboundAddressGuard("", false);

  @ParameterizedTest
  @ValueSource(strings = {
      "0.0.0.0",          // any-local
      "169.254.169.254",  // link-local / cloud metadata
      "fe80::1",          // IPv6 link-local
      "224.0.0.1",        // multicast
      "ff02::1"           // IPv6 multicast
  })
  void alwaysRejectsMetadataAnyLocalAndMulticast(String host) {
    assertThrows(ReportPortalException.class, () -> permissive.assertAllowed(host));
  }

  @ParameterizedTest
  @ValueSource(strings = {"127.0.0.1", "10.0.0.5", "192.168.1.10", "172.16.0.1", "100.64.0.1",
      "::1", "fd12:3456::1", "8.8.8.8"})
  void privateNetworksAllowedByDefault(String host) {
    assertDoesNotThrow(() -> permissive.assertAllowed(host));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "127.0.0.1",        // loopback
      "0.0.0.0",          // any-local
      "10.0.0.5",         // RFC1918
      "192.168.1.10",     // RFC1918
      "172.16.0.1",       // RFC1918
      "169.254.169.254",  // link-local / cloud metadata
      "100.64.0.1",       // CGNAT RFC6598
      "100.127.255.254",  // CGNAT upper bound
      "::1",              // IPv6 loopback
      "fc00::1",          // IPv6 unique-local
      "fd12:3456::1",     // IPv6 unique-local
      "ff02::1"           // IPv6 multicast
  })
  void rejectsNonPublicAddresses(String host) {
    assertThrows(ReportPortalException.class, () -> guard.assertAllowed(host));
  }

  @ParameterizedTest
  @ValueSource(strings = {"8.8.8.8", "1.1.1.1", "203.0.113.10"})
  void allowsPublicAddresses(String host) {
    assertDoesNotThrow(() -> guard.assertAllowed(host));
  }

  @Test
  void rejectsEmptyHost() {
    assertThrows(ReportPortalException.class, () -> guard.assertAllowed(""));
    assertThrows(ReportPortalException.class, () -> guard.assertAllowed(null));
  }

  @Test
  void rejectsUnresolvableHost() {
    assertThrows(ReportPortalException.class,
        () -> guard.assertAllowed("no-such-host.invalid"));
  }

  @Test
  void allowlistPermitsAnInternalHost() {
    OutboundAddressGuard allowing = new OutboundAddressGuard("127.0.0.1, internal-jira.local", true);
    assertDoesNotThrow(() -> allowing.assertAllowed("127.0.0.1"));
    assertDoesNotThrow(() -> allowing.assertAllowed("INTERNAL-JIRA.LOCAL")); // case-insensitive
  }

  @Test
  void allowlistOverridesTheAlwaysForbiddenRanges() {
    OutboundAddressGuard allowing = new OutboundAddressGuard("169.254.10.10", false);
    assertDoesNotThrow(() -> allowing.assertAllowed("169.254.10.10"));
  }

  @Test
  void allowlistDoesNotLeakToOtherHosts() {
    OutboundAddressGuard allowing = new OutboundAddressGuard("127.0.0.1", true);
    assertThrows(ReportPortalException.class, () -> allowing.assertAllowed("10.0.0.1"));
  }
}
