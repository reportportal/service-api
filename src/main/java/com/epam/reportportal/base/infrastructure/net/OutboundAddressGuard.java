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

import com.epam.reportportal.base.infrastructure.rules.exception.ErrorType;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Guards outbound connections that a project user can point at an arbitrary host (Jira / TMS-sync
 * and the email server) against server-side request forgery. A host is rejected when any of its
 * resolved addresses is forbidden, unless the host is explicitly allowed by configuration.
 *
 * <p>Always forbidden: any-local, multicast and link-local addresses (169.254.0.0/16 with the
 * cloud instance metadata endpoint, fe80::/10). No mail server or Jira lives there.
 *
 * <p>With {@code rp.outbound.block-private-networks=true} the guard also rejects loopback,
 * site-local (RFC1918), carrier-grade NAT (100.64.0.0/10) and unique-local IPv6 (fc00::/7)
 * addresses. It is off by default, because many installations run their SMTP relay or Jira on a
 * private network.
 *
 * <p>An operator can allow specific internal hosts (an on-premise Jira or SMTP relay) with
 * {@code rp.outbound.allowlist} (comma-separated host names or IP literals, matched
 * case-insensitively against the requested host; an IPv6 literal matches with or without
 * brackets); allowed hosts skip both checks. The guard resolves DNS and validates the
 * resolved addresses; callers that connect through Apache HttpClient should additionally use
 * {@link #dnsResolver()}, and socket-based clients {@link #socketFactory()}, so the validated
 * addresses are the ones actually connected to, which closes the DNS-rebinding window.
 */
@Component
public class OutboundAddressGuard {

  private final Set<String> allowlist;
  private final boolean blockPrivateNetworks;

  public OutboundAddressGuard(
      @Value("${rp.outbound.allowlist:}") String allowlist,
      @Value("${rp.outbound.block-private-networks:false}") boolean blockPrivateNetworks) {
    this.blockPrivateNetworks = blockPrivateNetworks;
    this.allowlist = StringUtils.hasText(allowlist)
        ? Arrays.stream(allowlist.split(","))
            .map(OutboundAddressGuard::normalize)
            .filter(StringUtils::hasText)
            .collect(Collectors.toUnmodifiableSet())
        : Set.of();
  }

  /**
   * Resolves {@code host} and rejects it when it maps to a non-public address, unless it is on the
   * configured allowlist.
   *
   * @param host the host name or IP literal taken from a user-controlled integration URL
   * @throws ReportPortalException if the host is not allowed to be contacted
   */
  public void assertAllowed(String host) {
    if (!StringUtils.hasText(host)) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "Target host is empty");
    }
    if (allowlist.contains(normalize(host))) {
      return;
    }
    InetAddress[] resolved;
    try {
      resolved = InetAddress.getAllByName(host);
    } catch (UnknownHostException e) {
      throw new ReportPortalException(ErrorType.BAD_REQUEST_ERROR,
          "Target host cannot be resolved");
    }
    for (InetAddress address : resolved) {
      if (isForbidden(address)) {
        throw new ReportPortalException(ErrorType.ACCESS_DENIED,
            "The target address is not allowed");
      }
    }
  }

  /**
   * Validates every resolved address and returns them, so an {@link org.apache.hc.client5.http.DnsResolver}
   * both guards and pins the addresses a connection uses.
   *
   * @param host the host name
   * @return the resolved, validated addresses
   * @throws UnknownHostException if the host cannot be resolved or resolves to a forbidden address
   */
  public InetAddress[] resolveAllowed(String host) throws UnknownHostException {
    if (!StringUtils.hasText(host)) {
      throw new UnknownHostException("empty host");
    }
    InetAddress[] resolved = InetAddress.getAllByName(host);
    if (!allowlist.contains(normalize(host))) {
      for (InetAddress address : resolved) {
        if (isForbidden(address)) {
          throw new UnknownHostException("blocked address for host " + host);
        }
      }
    }
    return resolved;
  }

  /**
   * An Apache HttpClient {@code DnsResolver} that applies {@link #resolveAllowed(String)}, so every
   * request through the client is guarded and connects only to validated addresses.
   *
   * @return a validating DNS resolver
   */
  public org.apache.hc.client5.http.DnsResolver dnsResolver() {
    return new org.apache.hc.client5.http.DnsResolver() {
      @Override
      public InetAddress[] resolve(String host) throws UnknownHostException {
        return resolveAllowed(host);
      }

      @Override
      public String resolveCanonicalHostname(String host) throws UnknownHostException {
        InetAddress[] resolved = resolveAllowed(host);
        if (resolved.length > 0) {
          String canonical = resolved[0].getCanonicalHostName();
          if (canonical != null && !canonical.equals(resolved[0].getHostAddress())) {
            return canonical;
          }
        }
        return host;
      }
    };
  }

  /**
   * A socket factory for clients that take a {@link javax.net.SocketFactory} (Jakarta Mail): each
   * connection resolves and validates the host itself and connects to the validated address.
   *
   * @return a validating socket factory
   */
  public javax.net.SocketFactory socketFactory() {
    return new GuardedSocketFactory(this);
  }

  /**
   * The form a host is compared in: trimmed, lower case, and without the brackets of an IPv6
   * literal. {@code URI.getHost()} returns {@code [fc00::1]} while an operator naturally writes
   * {@code fc00::1}; both have to meet on the allowlist.
   */
  static String normalize(String host) {
    String normalized = host.trim().toLowerCase(Locale.ROOT);
    if (normalized.length() > 1 && normalized.startsWith("[") && normalized.endsWith("]")) {
      normalized = normalized.substring(1, normalized.length() - 1);
    }
    return normalized;
  }

  private boolean isForbidden(InetAddress address) {
    if (address.isAnyLocalAddress()
        || address.isLinkLocalAddress()
        || address.isMulticastAddress()) {
      return true;
    }
    if (!blockPrivateNetworks) {
      return false;
    }
    if (address.isLoopbackAddress() || address.isSiteLocalAddress()) {
      return true;
    }
    byte[] bytes = address.getAddress();
    // IPv4 carrier-grade NAT 100.64.0.0/10 (RFC 6598)
    if (bytes.length == 4) {
      int first = bytes[0] & 0xFF;
      int second = bytes[1] & 0xFF;
      return first == 100 && second >= 64 && second <= 127;
    }
    // IPv6 unique local addresses fc00::/7 (RFC 4193) — isSiteLocalAddress does not cover these
    if (bytes.length == 16) {
      return (bytes[0] & 0xFE) == 0xFC;
    }
    return false;
  }

  List<String> allowlist() {
    return List.copyOf(allowlist);
  }
}
