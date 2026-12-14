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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.UnknownHostException;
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

  @Test
  void allowlistMatchesAnIpv6LiteralWithOrWithoutBrackets() {
    OutboundAddressGuard bare = new OutboundAddressGuard("fc00::1", true);
    assertDoesNotThrow(() -> bare.assertAllowed("[fc00::1]")); // what URI.getHost() returns
    assertDoesNotThrow(() -> bare.assertAllowed("fc00::1"));
    assertDoesNotThrow(() -> bare.resolveAllowed("[fc00::1]"));

    OutboundAddressGuard bracketed = new OutboundAddressGuard("[FC00::1]", true);
    assertDoesNotThrow(() -> bracketed.assertAllowed("fc00::1"));
    assertDoesNotThrow(() -> bracketed.assertAllowed("[fc00::1]"));
  }

  @Test
  void bracketedIpv6LiteralIsStillCheckedWhenNotAllowlisted() {
    assertThrows(ReportPortalException.class, () -> guard.assertAllowed("[fc00::1]"));
    assertThrows(UnknownHostException.class, () -> guard.resolveAllowed("[::1]"));
  }

  @Test
  void guardedSocketRefusesAForbiddenAddressAtConnectTime() throws IOException {
    try (Socket socket = guard.socketFactory().createSocket()) {
      // A resolved endpoint pointing at loopback, as Jakarta Mail builds it from the host name.
      assertThrows(UnknownHostException.class,
          () -> socket.connect(new InetSocketAddress("127.0.0.1", 25), 1000));
      assertFalse(socket.isConnected());
    }
  }

  @Test
  void guardedSocketConnectsToTheValidatedAddress() throws IOException {
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        Socket socket = permissive.socketFactory().createSocket()) {
      socket.connect(new InetSocketAddress("localhost", server.getLocalPort()), 1000);
      assertTrue(socket.isConnected());
      assertTrue(socket.getInetAddress().isLoopbackAddress());
    }
  }
}
