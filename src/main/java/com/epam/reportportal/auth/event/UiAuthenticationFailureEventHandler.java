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

package com.epam.reportportal.auth.event;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import jakarta.inject.Inject;
import jakarta.inject.Provider;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.ApplicationListener;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.stereotype.Component;

/**
 * Counts failed logins per (client address, username) pair and per client address, and blocks further attempts for a
 * short window once a count exceeds its limit: more than {@value #MAX_ATTEMPTS} failures for one username from one
 * address block that username from that address only, more than {@value #MAX_ADDRESS_ATTEMPTS} failures from one
 * address (any usernames) block the address. Failures from other addresses never block a username, so nobody can
 * lock another user out by guessing their password from elsewhere. The client address is
 * {@link HttpServletRequest#getRemoteAddr()}, i.e. whatever the servlet container / forwarded-header handling
 * resolved, never a raw request header. The counters are in memory, i.e. per replica.
 *
 * @author Andrei_Ramanchuk
 */
@Component
public class UiAuthenticationFailureEventHandler implements
    ApplicationListener<AuthenticationFailureBadCredentialsEvent> {

  private static final long MAXIMUM_SIZE = 5000;
  private static final long EXPIRATION_SECONDS = 30;
  /** Failures allowed for one username from one address within the window. */
  private static final int MAX_ATTEMPTS = 3;
  /**
   * Failures allowed from one address within the window, over all usernames (as on develop). It is not higher than
   * {@link #MAX_ATTEMPTS}, so in practice the address count blocks first; the pair count is what keeps failures from
   * other addresses from blocking a username.
   */
  private static final int MAX_ADDRESS_ATTEMPTS = 3;

  @Inject
  private Provider<HttpServletRequest> request;

  private final LoadingCache<String, AtomicInteger> failures;

  private final LoadingCache<String, AtomicInteger> pairFailures;

  public UiAuthenticationFailureEventHandler() {
    super();
    failures = newFailureCache();
    pairFailures = newFailureCache();
  }

  private static LoadingCache<String, AtomicInteger> newFailureCache() {
    return CacheBuilder.newBuilder().maximumSize(MAXIMUM_SIZE)
        .expireAfterWrite(Duration.ofSeconds(EXPIRATION_SECONDS))
        .build(new CacheLoader<>() {
          @Override
          public AtomicInteger load(String key) {
            return new AtomicInteger(0);
          }
        });
  }

  /**
   * @param request  the login request
   * @param username the login being authenticated, may be {@code null}
   * @return {@code true} if the client address, or the username from this address, has too many recent failures
   */
  public boolean isBlocked(HttpServletRequest request, String username) {
    String address = getClientIP(request);
    return exceeded(failures.getIfPresent(address), MAX_ADDRESS_ATTEMPTS)
        || (username != null && exceeded(pairFailures.getIfPresent(pairKey(address, username)), MAX_ATTEMPTS));
  }

  private static boolean exceeded(AtomicInteger attempts, int limit) {
    return null != attempts && attempts.get() > limit;
  }

  /**
   * Records a failed password check made outside the login endpoint (e.g. invitation activation for an existing
   * account), so it counts towards the same limits as a failed login.
   *
   * @param request  the request carrying the attempt
   * @param username the login of the account whose password was checked, may be {@code null}
   */
  public void recordFailure(HttpServletRequest request, String username) {
    onAjaxFailure(request, username);
  }

  private void onAjaxFailure(HttpServletRequest request, String username) {
    String address = getClientIP(request);
    failures.getUnchecked(address).incrementAndGet();
    if (username != null) {
      pairFailures.getUnchecked(pairKey(address, username)).incrementAndGet();
    }
  }

  /** The address cannot contain a line feed, so the key is unambiguous. */
  private static String pairKey(String address, String username) {
    return address + "\n" + normalize(username);
  }

  private static String getClientIP(HttpServletRequest request) {
    return request.getRemoteAddr();
  }

  private static String normalize(String username) {
    return username.trim().toLowerCase(Locale.ROOT);
  }

  @Override
  public void onApplicationEvent(AuthenticationFailureBadCredentialsEvent event) {
    onAjaxFailure(request.get(), event.getAuthentication().getName());
  }
}
