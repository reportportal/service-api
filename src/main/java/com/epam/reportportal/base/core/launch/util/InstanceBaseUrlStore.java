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
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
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
 */
@Slf4j
@Component
public class InstanceBaseUrlStore {

  static final String BASE_URL_KEY = "instance.base-url";

  private final ServerSettingsRepository repository;
  private final TransactionTemplate transactionTemplate;
  private final AtomicReference<String> cached = new AtomicReference<>();

  public InstanceBaseUrlStore(ServerSettingsRepository repository,
      PlatformTransactionManager transactionManager) {
    this.repository = repository;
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
    if (value != null) {
      return Optional.of(value);
    }
    try {
      Optional<String> stored = repository.findByKey(BASE_URL_KEY)
          .map(ServerSettings::getValue)
          .filter(StringUtils::isNotBlank);
      stored.ifPresent(v -> cached.compareAndSet(null, v));
      return stored;
    } catch (RuntimeException e) {
      log.warn("Could not read the instance base URL: {}", e.getMessage());
      return Optional.empty();
    }
  }
}
