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

import static com.epam.reportportal.base.core.launch.util.InstanceBaseUrlStore.BASE_URL_KEY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.infrastructure.persistence.dao.ServerSettingsRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.ServerSettings;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

class InstanceBaseUrlStoreTest {

  private ServerSettingsRepository repository;
  private InstanceBaseUrlStore store;

  @BeforeEach
  void setUp() {
    repository = mock(ServerSettingsRepository.class);
    store = new InstanceBaseUrlStore(repository, mock(PlatformTransactionManager.class),
        "https://rp.example.com, http://RP.example.com:8080,http://new.example.com, http://old.example.com");
  }

  @Test
  void remembersNewBaseUrl() {
    when(repository.findByKey(BASE_URL_KEY)).thenReturn(Optional.empty());

    store.remember("https://rp.example.com");

    ArgumentCaptor<ServerSettings> captor = ArgumentCaptor.forClass(ServerSettings.class);
    verify(repository).save(captor.capture());
    assertEquals(BASE_URL_KEY, captor.getValue().getKey());
    assertEquals("https://rp.example.com", captor.getValue().getValue());
    assertEquals(Optional.of("https://rp.example.com"), store.find());
  }

  @Test
  void writesOnlyWhenValueChanges() {
    when(repository.findByKey(BASE_URL_KEY)).thenReturn(Optional.empty());

    store.remember("https://rp.example.com");
    store.remember("https://rp.example.com");
    store.remember("https://rp.example.com");

    verify(repository, times(1)).findByKey(BASE_URL_KEY);
    verify(repository, times(1)).save(any());
  }

  @Test
  void updatesExistingSetting() {
    ServerSettings existing = new ServerSettings(BASE_URL_KEY, "http://old.example.com");
    when(repository.findByKey(BASE_URL_KEY)).thenReturn(Optional.of(existing));

    store.remember("http://new.example.com");

    verify(repository).save(existing);
    assertEquals("http://new.example.com", existing.getValue());
  }

  @Test
  void ignoresBlankBaseUrl() {
    store.remember(" ");
    store.remember(null);

    verify(repository, never()).findByKey(any());
    verify(repository, never()).save(any());
  }

  @Test
  void swallowsStorageFailure() {
    when(repository.findByKey(BASE_URL_KEY)).thenThrow(new RuntimeException("db down"));

    store.remember("https://rp.example.com");

    verify(repository, never()).save(any());
  }

  @Test
  void findsStoredValueWhenCacheIsEmpty() {
    when(repository.findByKey(BASE_URL_KEY))
        .thenReturn(Optional.of(new ServerSettings(BASE_URL_KEY, "https://rp.example.com")));

    assertEquals(Optional.of("https://rp.example.com"), store.find());
  }

  @Test
  void doesNotStoreUntrustedOrigin() {
    store.remember("http://evil.example.com");
    store.remember("http://rp.example.com");
    store.remember("https://rp.example.com:8443");

    verify(repository, never()).findByKey(any());
    verify(repository, never()).save(any());
  }

  @Test
  void matchesOriginIgnoringCaseDefaultPortAndPath() {
    when(repository.findByKey(BASE_URL_KEY)).thenReturn(Optional.empty());

    store.remember("HTTPS://RP.example.com:443/reportportal");
    store.remember("http://rp.example.com:8080");

    verify(repository, times(2)).save(any());
  }

  @Test
  void storesNothingWhenNoTrustedOriginsConfigured() {
    InstanceBaseUrlStore unconfigured =
        new InstanceBaseUrlStore(repository, mock(PlatformTransactionManager.class), "");

    unconfigured.remember("https://rp.example.com");

    verify(repository, never()).save(any());
  }

  @Test
  void ignoresStoredValueWithUntrustedOrigin() {
    when(repository.findByKey(BASE_URL_KEY))
        .thenReturn(Optional.of(new ServerSettings(BASE_URL_KEY, "http://evil.example.com")));

    assertTrue(store.find().isEmpty());
  }

  @Test
  void findsNothingWhenNeverRemembered() {
    when(repository.findByKey(BASE_URL_KEY)).thenReturn(Optional.empty());

    assertTrue(store.find().isEmpty());
  }
}
