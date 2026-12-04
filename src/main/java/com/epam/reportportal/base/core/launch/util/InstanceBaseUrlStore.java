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

package com.epam.reportportal.base.core.launch.util;

import com.epam.reportportal.base.infrastructure.persistence.dao.ServerSettingsRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.ServerSettings;
import java.net.URI;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Remembers the instance base URL last seen in an API request, so that code running outside a request (scheduled jobs)
 * can still build absolute links, e.g. the launch link in notifications sent when a broken launch is interrupted.
 *
 * <p>The value is kept in {@code server_settings} so that it survives restarts and is shared by
 * all nodes. It is cached in memory and written only when it changes, so recording it on every request costs nothing
 * beyond a string comparison.
 *
 * <p>The request-derived URL comes from client-controlled headers ({@code Host}, {@code X-Forwarded-*}), so only a
 * URL whose origin is listed in {@code rp.environment.variable.trusted.origins} is stored or returned. With no trusted
 * origins configured nothing is stored, and links that need it are left out.
 */
@Slf4j
@Component
public class InstanceBaseUrlStore {

  static final String BASE_URL_KEY = "instance.base-url";

  private final ServerSettingsRepository repository;
  private final TransactionTemplate transactionTemplate;
  private final AtomicReference<String> cached = new AtomicReference<>();
  private final Set<String> trustedOrigins;

  /**
   * @param repository         server settings
   * @param transactionManager transaction manager for the separate write transaction
   * @param trustedOrigins     comma-separated public origins (e.g. {@code https://rp.example.com}) that may be stored
   */
  public InstanceBaseUrlStore(ServerSettingsRepository repository,
      PlatformTransactionManager transactionManager,
      @Value("${rp.environment.variable.trusted.origins:}") String trustedOrigins) {
    this.repository = repository;
    this.trustedOrigins = Arrays.stream(Objects.toString(trustedOrigins, "").split(","))
        .map(String::trim)
        .filter(StringUtils::isNotEmpty)
        .map(InstanceBaseUrlStore::origin)
        .flatMap(Optional::stream)
        .collect(Collectors.toUnmodifiableSet());
    this.transactionTemplate = new TransactionTemplate(transactionManager);
    this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  /**
   * Records the base URL of the current request. Failures are logged and swallowed: losing the value must never break
   * the request that carried it.
   *
   * @param baseUrl base URL composed of the request
   */
  public void remember(String baseUrl) {
    if (StringUtils.isBlank(baseUrl) || baseUrl.equals(cached.get())) {
      return;
    }
    if (!isTrusted(baseUrl)) {
      log.debug("Not storing base URL '{}': its origin is not in the trusted origins", baseUrl);
      return;
    }
    try {
      transactionTemplate.executeWithoutResult(_ -> {
        ServerSettings setting = repository.findByKey(BASE_URL_KEY)
            .orElseGet(() -> new ServerSettings(BASE_URL_KEY, null));
        if (!baseUrl.equals(setting.getValue())) {
          setting.setValue(baseUrl);
          repository.save(setting);
        }
      });
      cached.set(baseUrl);
    } catch (RuntimeException e) {
      log.warn("Could not store the instance base URL: {}", e.getMessage());
    }
  }

  /**
   * @return the last remembered base URL, if any
   */
  public Optional<String> find() {
    String value = cached.get();
    if (value != null && isTrusted(value)) {
      return Optional.of(value);
    }
    try {
      Optional<String> stored = repository.findByKey(BASE_URL_KEY)
          .map(ServerSettings::getValue)
          .filter(StringUtils::isNotBlank)
          .filter(this::isTrusted);
      stored.ifPresent(v -> cached.compareAndSet(null, v));
      return stored;
    } catch (RuntimeException e) {
      log.warn("Could not read the instance base URL: {}", e.getMessage());
      return Optional.empty();
    }
  }

  private boolean isTrusted(String baseUrl) {
    return origin(baseUrl).filter(trustedOrigins::contains).isPresent();
  }

  /**
   * Normalizes a URL to its origin: lower-case scheme and host, port only when it is not the scheme's default.
   */
  private static Optional<String> origin(String url) {
    try {
      URI uri = URI.create(url);
      if (uri.getScheme() == null || uri.getHost() == null) {
        return Optional.empty();
      }
      String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
      int port = uri.getPort();
      boolean defaultPort = port == -1 || ("http".equals(scheme) && port == 80)
          || ("https".equals(scheme) && port == 443);
      return Optional.of(scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + (defaultPort ? "" : ":" + port));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
