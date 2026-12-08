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

package com.epam.reportportal.base.info;

import java.util.Map;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.web.annotation.EndpointWebExtension;
import org.springframework.boot.actuate.info.InfoEndpoint;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Serves {@code /info} over HTTP: the full response to an authenticated caller, the {@link AnonymousInfo} subset to
 * everyone else. One endpoint and one shape, so a client that does not send credentials gets fewer keys rather than
 * an error.
 *
 * <p>This is the one place that tells the two audiences apart. The endpoint is open to everyone, but the security
 * filter chain still authenticates a bearer token (JWT or API key) sent with the request, so a signed-in caller is
 * recognised here. For anonymous callers the info is collected by a second endpoint that leaves out the
 * {@link AuthenticatedInfoOnly} contributors, so they are not run at all; contributors themselves do not check the
 * caller.
 */
@EndpointWebExtension(endpoint = InfoEndpoint.class)
public class InfoEndpointWebExtension {

  private static final AuthenticationTrustResolver TRUST_RESOLVER = new AuthenticationTrustResolverImpl();

  private final InfoEndpoint delegate;
  private final InfoEndpoint anonymousDelegate;

  /**
   * @param delegate          the info endpoint with every contributor
   * @param anonymousDelegate the info endpoint without the {@link AuthenticatedInfoOnly} contributors
   */
  public InfoEndpointWebExtension(InfoEndpoint delegate, InfoEndpoint anonymousDelegate) {
    this.delegate = delegate;
    this.anonymousDelegate = anonymousDelegate;
  }

  @ReadOperation
  public Map<String, Object> info() {
    return isAuthenticated() ? delegate.info() : AnonymousInfo.of(anonymousDelegate.info());
  }

  /**
   * @return {@code true} when the current request carries a valid, non-anonymous authentication
   */
  private static boolean isAuthenticated() {
    return TRUST_RESOLVER.isAuthenticated(SecurityContextHolder.getContext().getAuthentication());
  }
}
